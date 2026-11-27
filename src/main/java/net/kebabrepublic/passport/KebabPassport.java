package net.kebabrepublic.passport;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.book.PassportBook;
import net.kebabrepublic.passport.command.PassCommand;
import net.kebabrepublic.passport.config.Messages;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.discord.DiscordNotifier;
import net.kebabrepublic.passport.discord.WebhookSender;
import net.kebabrepublic.passport.listener.PlayerListener;
import net.kebabrepublic.passport.listener.ResourcePacks;
import net.kebabrepublic.passport.lp.ResidencyGroups;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.Passport;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.photo.SkinService;
import net.kebabrepublic.passport.service.Actor;
import net.kebabrepublic.passport.service.AuditAction;
import net.kebabrepublic.passport.service.AuditService;
import net.kebabrepublic.passport.service.PassportService;
import net.kebabrepublic.passport.service.Sync;
import net.kebabrepublic.passport.storage.Database;
import net.kebabrepublic.passport.territory.BorderVisualizer;
import net.kebabrepublic.passport.territory.TerritoryService;
import net.kebabrepublic.passport.territory.ViolationTracker;
import net.kebabrepublic.passport.territory.WgFlags;
import net.kebabrepublic.passport.util.Dates;
import net.kebabrepublic.passport.util.PassportNumbers;
import net.kebabrepublic.passport.view.ViewRequests;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/** Plugin entry point: wires the services together and owns their lifecycle. */
public final class KebabPassport extends JavaPlugin implements PassportService.Hooks {

    private volatile PluginConfig config;
    private final Messages messages = new Messages();
    private Sync sync;
    private Database db;
    private PassportService passports;
    private AuditService audit;
    private ViolationTracker violations;
    private TerritoryService territories;
    private BorderVisualizer border;
    private SkinService skins;
    private WebhookSender webhooks;
    private DiscordNotifier notifier;
    private ResidencyGroups groups;
    private ResourcePacks packs;
    private final ViewRequests views = new ViewRequests();
    private final List<BukkitTask> tasks = new ArrayList<>();

    @Override
    public void onLoad() {
        // Custom flags must exist before WorldGuard loads region files.
        WgFlags.register(getLogger());
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfig();
        messages.load(this);
        sync = new Sync(this);
        try {
            getDataFolder().mkdirs();
            // One-off at startup, before the server starts ticking.
            db = Database.open(getDataFolder().toPath().resolve("passports.db"), getLogger());
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not open the database; disabling KebabPassport", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (!WgFlags.ready()) {
            getLogger().severe("WorldGuard flags could not be registered; offices and territories will not work");
        }
        passports = new PassportService(db, sync, this::cfg);
        passports.setHooks(this);
        audit = new AuditService(db, getDataFolder().toPath());
        violations = new ViolationTracker(() -> cfg().violationWindowSeconds);
        territories = new TerritoryService(passports, this::cfg, messages, violations, getLogger());
        border = new BorderVisualizer(passports, territories, this::cfg);
        skins = new SkinService(db, sync, this::cfg, getDataFolder().toPath(), getLogger());
        webhooks = new WebhookSender(getLogger());
        notifier = new DiscordNotifier(webhooks, this::cfg);
        groups = new ResidencyGroups(this::cfg, getLogger());
        groups.ensureGroups();
        packs = new ResourcePacks(this::cfg, messages, getLogger());

        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        PassCommand command = new PassCommand(this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(command.build(), "Паспорт Кебабской Республики", List.of("passport")));

        // Players already online (plugin reload): load their data.
        for (Player p : Bukkit.getOnlinePlayers()) {
            passports.refresh(p.getUniqueId()).thenRunAsync(() -> territories.enforce(p), sync);
            skins.refresh(p);
        }
        startTasks();
        skins.pruneCache();
        if (Bukkit.getPluginManager().getPlugin("DiscordSRV") != null) {
            getLogger().info("DiscordSRV found: city roles follow the LuckPerms city groups via its GroupRoleSynchronization");
        }
    }

    private void loadConfig() {
        reloadConfig();
        PluginConfig c = new PluginConfig(getConfig(), getLogger());
        Dates.setZone(c.zone);
        PassportNumbers.configure(c.numberPrefix, c.numberDigits);
        config = c;
    }

    /** /pass reload */
    public void reload() {
        loadConfig();
        messages.load(this);
        packs.resetWarning();
        groups.ensureGroups();
        border.clearAll(Bukkit.getOnlinePlayers());
        startTasks();
    }

    private void startTasks() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        PluginConfig c = cfg();
        // Periodic re-check of everyone online, e.g. permits expiring while inside.
        tasks.add(Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                territories.enforce(p);
                border.markDirty(p);
            }
            views.purgeExpired();
        }, c.sweepIntervalTicks, c.sweepIntervalTicks));
        // Border visuals for players who moved.
        long[] frame = {0};
        tasks.add(Bukkit.getScheduler().runTaskTimer(this, () -> {
            frame[0]++;
            border.tick(Bukkit.getOnlinePlayers(), frame[0] % 2 == 0);
        }, 5L, 5L));
        // Expired permits/bans: announce once, refresh affected players.
        long markTicks = c.markExpiryCheckSeconds * 20L;
        tasks.add(Bukkit.getScheduler().runTaskTimer(this, this::announceExpiredMarks, markTicks, markTicks));
        // Close finished violation windows.
        tasks.add(Bukkit.getScheduler().runTaskTimer(this, () -> flushViolations(false), 600L, 600L));
    }

    private void announceExpiredMarks() {
        passports.claimExpiredMarks().whenCompleteAsync((list, err) -> {
            if (err != null) {
                getLogger().log(Level.WARNING, "Expired mark sweep failed", err);
                return;
            }
            for (PassportService.ExpiredMark e : list) {
                Player owner = Bukkit.getPlayer(e.owner());
                if (e.type() == MarkType.PERMIT) {
                    Mark m = new Mark(e.id(), 0, e.type(), e.target(), e.text(), null, "", null, null,
                            net.kebabrepublic.passport.model.MarkStatus.ACTIVE, null, null, null);
                    notifier.permit(e.owner(), e.ownerName(), m, null, "expired", null);
                    if (owner != null) {
                        messages.send(owner, "mark.permit-expired", "territory", cfg().territoryLabel(e.target()));
                    }
                } else if (e.type() == MarkType.BAN && owner != null) {
                    messages.send(owner, "mark.ban-expired", "territory", cfg().territoryLabel(e.target()));
                }
            }
        }, sync);
    }

    private void flushViolations(boolean all) {
        for (ViolationTracker.Group g : violations.drain(all)) {
            boolean ban = g.type() == ViolationTracker.Type.BAN;
            passports.log(Actor.SYSTEM, g.player(), g.playerName(),
                    ban ? AuditAction.BAN_VIOLATION : AuditAction.BORDER_VIOLATION, "", "",
                    "territory=" + g.territoryId() + "; count=" + g.count()
                            + "; from=" + Dates.formatTime(java.time.Instant.ofEpochMilli(g.firstAt()))
                            + "; to=" + Dates.formatTime(java.time.Instant.ofEpochMilli(g.lastAt())));
            notifier.violation(g.player(), g.playerName(), g.territoryId(), ban, g.count(), g.firstAt(), g.lastAt());
        }
    }

    @Override
    public void onDisable() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        views.clear();
        if (border != null) {
            border.clearAll(Bukkit.getOnlinePlayers());
        }
        if (violations != null && db != null) {
            flushViolations(true);
        }
        if (skins != null) {
            skins.close();
        }
        if (db != null) {
            db.close(); // drains queued writes first
        }
        if (webhooks != null) {
            webhooks.close(8000);
        }
    }

    // ------------------------------------------------------------------ viewing

    /** Opens a passport book on the viewer's screen. Photo and staff data load asynchronously. */
    public void openPassport(Player viewer, PassportRecord rec, boolean staffView) {
        UUID owner = rec.passport().owner();
        CompletableFuture<int[][]> photo = skins.photo(owner);
        CompletableFuture<List<AuditEntry>> recent = staffView
                ? audit.page(owner.toString(), null, 1, 3)
                : CompletableFuture.completedFuture(List.of());
        photo.thenCombine(recent, (px, changes) -> new Object[]{px, changes}).whenCompleteAsync((res, err) -> {
            if (!viewer.isOnline()) {
                return;
            }
            int[][] px = err == null ? (int[][]) res[0] : net.kebabrepublic.passport.photo.BustRenderer.placeholder();
            @SuppressWarnings("unchecked")
            List<AuditEntry> changes = err == null ? (List<AuditEntry>) res[1] : List.of();
            viewer.openBook(PassportBook.render(rec, px, cfg(),
                    staffView ? new PassportBook.StaffInfo(changes) : null));
        }, sync);
    }

    // ------------------------------------------------------------------ hooks

    @Override
    public void residenceChanged(UUID owner, String ownerName, String oldCity, String newCity) {
        // Never announced on Discord; the role follows through DiscordSRV group sync.
        groups.apply(owner, newCity);
    }

    @Override
    public void passportIssued(PassportRecord record, Actor clerk, boolean reissue, Passport replaced) {
        if (reissue && replaced != null) {
            notifier.passportReissued(replaced, record.passport(), clerk.name());
        } else {
            notifier.passportIssued(record.passport(), clerk.name());
        }
    }

    @Override
    public void passportRevoked(Passport passport, Actor clerk, String reason) {
        notifier.passportRevoked(passport, clerk.name(), reason);
        groups.apply(passport.owner(), null);
    }

    @Override
    public void markAdded(PassportRecord record, Mark mark, Actor actor) {
        Passport p = record.passport();
        if (mark.type() == MarkType.BAN) {
            notifier.ban(p, mark, actor.name(), true, null);
        } else if (mark.type() == MarkType.PERMIT) {
            notifier.permit(p.owner(), p.ownerName(), mark, actor.name(), "granted", null);
        }
    }

    @Override
    public void markRemoved(PassportRecord record, Mark mark, Actor actor, String reason) {
        Passport p = record.passport();
        if (mark.type() == MarkType.BAN) {
            notifier.ban(p, mark, actor.name(), false, reason);
        } else if (mark.type() == MarkType.PERMIT) {
            notifier.permit(p.owner(), p.ownerName(), mark, actor.name(), "revoked", reason);
        }
    }

    @Override
    public void recordChanged(UUID owner) {
        Player p = Bukkit.getPlayer(owner);
        if (p != null) {
            // A new ban or a lost permit takes effect immediately.
            Bukkit.getScheduler().runTask(this, () -> {
                territories.enforce(p);
                border.markDirty(p);
            });
        }
    }

    // ------------------------------------------------------------------ accessors

    public PluginConfig cfg() {
        return config;
    }

    public Messages msg() {
        return messages;
    }

    public Sync sync() {
        return sync;
    }

    public PassportService passports() {
        return passports;
    }

    public AuditService audit() {
        return audit;
    }

    public TerritoryService territories() {
        return territories;
    }

    public BorderVisualizer border() {
        return border;
    }

    public SkinService skins() {
        return skins;
    }

    public DiscordNotifier notifier() {
        return notifier;
    }

    public ResourcePacks packs() {
        return packs;
    }

    public ViewRequests views() {
        return views;
    }
}
