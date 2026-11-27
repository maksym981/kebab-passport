package net.kebabrepublic.passport.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kebabrepublic.passport.KebabPassport;
import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.dialog.ApplicationDialog;
import net.kebabrepublic.passport.model.Application;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.service.Actor;
import net.kebabrepublic.passport.service.AuditAction;
import net.kebabrepublic.passport.service.PassportException;
import net.kebabrepublic.passport.service.PassportService;
import net.kebabrepublic.passport.territory.Regions;
import net.kebabrepublic.passport.util.Dates;
import net.kebabrepublic.passport.util.Durations;
import net.kebabrepublic.passport.util.PassportNumbers;
import net.kebabrepublic.passport.view.ViewRequests;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** The /pass command tree (Brigadier), with tab completion for every argument. */
public final class PassCommand {

    private static final int OK = Command.SINGLE_SUCCESS;

    private final KebabPassport plugin;

    public PassCommand(KebabPassport plugin) {
        this.plugin = plugin;
    }

    private PluginConfig cfg() {
        return plugin.cfg();
    }

    private void msg(CommandSender to, String key, Object... args) {
        plugin.msg().send(to, key, args);
    }

    private static boolean perm(CommandSourceStack s, String node) {
        return s.getSender().hasPermission(node);
    }

    private static boolean isMayorOfAny(CommandSender s, PluginConfig cfg) {
        for (String id : cfg.territoryIds()) {
            if (s.hasPermission("passport.mayor." + id)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ tree

    public LiteralCommandNode<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("pass")
                .requires(s -> perm(s, "passport.use"))
                .executes(ctx -> self(ctx.getSource().getSender()));

        root.then(Commands.literal("help").executes(ctx -> help(ctx.getSource().getSender())));

        root.then(Commands.literal("apply")
                .requires(s -> perm(s, "passport.apply"))
                .executes(ctx -> apply(ctx.getSource().getSender()))
                .then(Commands.literal("edit").executes(ctx -> apply(ctx.getSource().getSender())))
                .then(Commands.literal("cancel").executes(ctx -> applyCancel(ctx.getSource().getSender()))));

        root.then(Commands.literal("applications")
                .requires(s -> perm(s, "passport.issue"))
                .executes(ctx -> applications(ctx.getSource().getSender())));

        root.then(Commands.literal("issue")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .executes(ctx -> issue(ctx.getSource().getSender(), str(ctx, "player")))));

        root.then(Commands.literal("reject")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .executes(ctx -> reject(ctx.getSource().getSender(), str(ctx, "player"), "—"))
                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                .executes(ctx -> reject(ctx.getSource().getSender(), str(ctx, "player"), str(ctx, "reason"))))));

        root.then(Commands.literal("edit")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .then(Commands.argument("field", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    for (String f : List.of("birthdate", "gender", "firstday", "city")) {
                                        if (f.startsWith(b.getRemainingLowerCase())) {
                                            b.suggest(f);
                                        }
                                    }
                                    return b.buildFuture();
                                })
                                .then(Commands.argument("value", StringArgumentType.greedyString())
                                        .suggests((c, b) -> {
                                            String field = c.getArgument("field", String.class).toLowerCase(Locale.ROOT);
                                            List<String> opts = switch (field) {
                                                case "gender" -> List.copyOf(cfg().genders.keySet());
                                                case "city" -> cfg().cities().stream().map(PluginConfig.Territory::id).toList();
                                                default -> List.of(Dates.format(LocalDate.now(cfg().zone)));
                                            };
                                            opts.stream().filter(o -> o.startsWith(b.getRemainingLowerCase())).forEach(b::suggest);
                                            return b.buildFuture();
                                        })
                                        .executes(ctx -> edit(ctx.getSource().getSender(), str(ctx, "player"),
                                                str(ctx, "field"), str(ctx, "value")))))));

        root.then(Commands.literal("renew")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .executes(ctx -> renew(ctx.getSource().getSender(), str(ctx, "player")))));

        root.then(Commands.literal("revoke")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                .executes(ctx -> revoke(ctx.getSource().getSender(), str(ctx, "player"), str(ctx, "reason"))))));

        root.then(Commands.literal("reissue")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .executes(ctx -> reissue(ctx.getSource().getSender(), str(ctx, "player")))));

        root.then(Commands.literal("residence")
                .requires(s -> perm(s, "passport.issue"))
                .then(player("player", this::suggestOnline)
                        .then(Commands.argument("city", StringArgumentType.word())
                                .suggests(this::suggestCities)
                                .executes(ctx -> residence(ctx.getSource().getSender(), str(ctx, "player"), str(ctx, "city"))))));

        root.then(Commands.literal("view")
                .requires(s -> perm(s, "passport.view"))
                .then(Commands.literal("accept").executes(ctx -> viewAnswer(ctx.getSource().getSender(), true)))
                .then(Commands.literal("decline").executes(ctx -> viewAnswer(ctx.getSource().getSender(), false)))
                .then(player("player", this::suggestOnlineOthers)
                        .executes(ctx -> viewRequest(ctx.getSource().getSender(), str(ctx, "player")))));

        root.then(Commands.literal("show")
                .requires(s -> perm(s, "passport.view"))
                .then(player("player", this::suggestNearby)
                        .executes(ctx -> show(ctx.getSource().getSender(), str(ctx, "player")))));

        root.then(Commands.literal("inspect")
                .requires(s -> perm(s, "passport.inspect"))
                .then(player("player", this::suggestOnlineOthers)
                        .executes(ctx -> inspect(ctx.getSource().getSender(), str(ctx, "player")))));

        root.then(Commands.literal("mark")
                .requires(s -> canUseMarks(s.getSender()))
                .then(Commands.literal("add")
                        .then(player("player", this::suggestOnline)
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(this::suggestMarkTypes)
                                        .then(Commands.argument("args", StringArgumentType.greedyString())
                                                .suggests(this::suggestMarkArgs)
                                                .executes(ctx -> markAdd(ctx.getSource().getSender(), str(ctx, "player"),
                                                        str(ctx, "type"), str(ctx, "args")))))))
                .then(Commands.literal("remove")
                        .then(player("player", this::suggestOnline)
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                                .executes(ctx -> markRemove(ctx.getSource().getSender(), str(ctx, "player"),
                                                        LongArgumentType.getLong(ctx, "id"), str(ctx, "reason")))))))
                .then(Commands.literal("list")
                        .then(player("player", this::suggestOnline)
                                .executes(ctx -> markList(ctx.getSource().getSender(), str(ctx, "player"))))));

        root.then(Commands.literal("permits")
                .requires(s -> s.getSender().hasPermission("passport.issue") || s.getSender().hasPermission("passport.staff")
                        || isMayorOfAny(s.getSender(), cfg()))
                .then(Commands.argument("territory", StringArgumentType.word())
                        .suggests(this::suggestMayorTerritories)
                        .executes(ctx -> permits(ctx.getSource().getSender(), str(ctx, "territory")))));

        root.then(Commands.literal("log")
                .requires(s -> perm(s, "passport.log"))
                .executes(ctx -> log(ctx.getSource().getSender(), null, 1))
                .then(Commands.literal("verify").executes(ctx -> logVerify(ctx.getSource().getSender())))
                .then(Commands.literal("export").executes(ctx -> logExport(ctx.getSource().getSender())))
                .then(Commands.argument("query", StringArgumentType.string())
                        .suggests(this::suggestOnline)
                        .executes(ctx -> log(ctx.getSource().getSender(), str(ctx, "query"), 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(ctx -> log(ctx.getSource().getSender(), str(ctx, "query"),
                                        IntegerArgumentType.getInteger(ctx, "page"))))));

        root.then(Commands.literal("reload")
                .requires(s -> perm(s, "passport.admin"))
                .executes(ctx -> {
                    plugin.reload();
                    msg(ctx.getSource().getSender(), "admin.reloaded");
                    return OK;
                }));

        return root.build();
    }

    private static String str(CommandContext<CommandSourceStack> ctx, String name) {
        return StringArgumentType.getString(ctx, name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> player(String name,
                                                                              SuggestionProvider<CommandSourceStack> s) {
        return Commands.argument(name, StringArgumentType.word()).suggests(s);
    }

    // ------------------------------------------------------------------ suggestions

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestOnline(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        String rem = b.getRemainingLowerCase();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(rem)) {
                b.suggest(p.getName());
            }
        }
        return b.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestOnlineOthers(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        String rem = b.getRemainingLowerCase();
        CommandSender sender = c.getSource().getSender();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.equals(sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(rem)) {
                b.suggest(p.getName());
            }
        }
        return b.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestNearby(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        if (!(c.getSource().getSender() instanceof Player me)) {
            return b.buildFuture();
        }
        String rem = b.getRemainingLowerCase();
        double max = cfg().showDistance;
        for (Player p : me.getWorld().getPlayers()) {
            if (!p.equals(me) && p.getLocation().distanceSquared(me.getLocation()) <= max * max
                    && p.getName().toLowerCase(Locale.ROOT).startsWith(rem)) {
                b.suggest(p.getName());
            }
        }
        return b.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestCities(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        for (PluginConfig.Territory t : cfg().cities()) {
            if (t.id().startsWith(b.getRemainingLowerCase())) {
                b.suggest(t.id(), new com.mojang.brigadier.LiteralMessage(t.label()));
            }
        }
        return b.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestMayorTerritories(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        CommandSender s = c.getSource().getSender();
        boolean all = s.hasPermission("passport.issue") || s.hasPermission("passport.staff");
        for (PluginConfig.Territory t : cfg().territories.values()) {
            if ((all || s.hasPermission("passport.mayor." + t.id())) && t.id().startsWith(b.getRemainingLowerCase())) {
                b.suggest(t.id(), new com.mojang.brigadier.LiteralMessage(t.label()));
            }
        }
        return b.buildFuture();
    }

    private List<MarkType> allowedMarkTypes(CommandSender s) {
        return Arrays.stream(MarkType.values()).filter(t -> switch (t) {
            case RESIDENCE -> s.hasPermission("passport.issue");
            case POSITION -> s.hasPermission("passport.mark.position");
            case LICENSE -> s.hasPermission("passport.mark.license");
            case BAN -> s.hasPermission("passport.mark.ban");
            case PERMIT -> s.hasPermission("passport.issue") || isMayorOfAny(s, cfg());
        }).toList();
    }

    private boolean canUseMarks(CommandSender s) {
        return !allowedMarkTypes(s).isEmpty() || s.hasPermission("passport.staff");
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestMarkTypes(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        for (MarkType t : allowedMarkTypes(c.getSource().getSender())) {
            if (t.key().startsWith(b.getRemainingLowerCase())) {
                b.suggest(t.key());
            }
        }
        return b.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestMarkArgs(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        Optional<MarkType> type = MarkType.byKey(c.getArgument("type", String.class));
        String rem = b.getRemaining();
        if (type.isEmpty()) {
            return b.buildFuture();
        }
        CommandSender s = c.getSource().getSender();
        if (type.get().targetsTerritory() && !rem.contains(" ")) {
            for (PluginConfig.Territory t : type.get() == MarkType.RESIDENCE ? cfg().cities() : List.copyOf(cfg().territories.values())) {
                boolean ok = type.get() != MarkType.PERMIT || s.hasPermission("passport.issue")
                        || s.hasPermission("passport.mayor." + t.id());
                if (ok && t.id().startsWith(rem.toLowerCase(Locale.ROOT))) {
                    b.suggest(t.id(), new com.mojang.brigadier.LiteralMessage(t.label()));
                }
            }
        } else if (rem.endsWith(" ") || rem.isEmpty()) {
            com.mojang.brigadier.suggestion.SuggestionsBuilder sub = b.createOffset(b.getStart() + rem.length());
            for (String d : List.of("7d", "30d", "3mo", "1y")) {
                sub.suggest(d);
            }
            return sub.buildFuture();
        }
        return b.buildFuture();
    }

    // ------------------------------------------------------------------ helpers

    private Player requirePlayer(CommandSender s) {
        if (s instanceof Player p) {
            return p;
        }
        msg(s, "error.players-only");
        return null;
    }

    /** The office region the clerk stands in, or null after telling them. */
    private String requireOffice(Player clerk) {
        Optional<String> office = Regions.officeAt(clerk.getLocation());
        if (office.isEmpty()) {
            msg(clerk, "office.not-in-office");
            return null;
        }
        return office.get();
    }

    private void fail(CommandSender s, Throwable t) {
        Throwable e = PassportException.unwrap(t);
        if (e instanceof PassportException pe) {
            msg(s, pe.key(), pe.args());
        } else {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Command failed", e);
            msg(s, "error.internal");
        }
    }

    /** Resolves a target then continues on the server thread. */
    private void withTarget(CommandSender s, String name, Consumer<Targets.Target> then) {
        Targets.resolve(plugin.passports(), name).whenCompleteAsync((t, err) -> {
            if (err != null) {
                fail(s, err);
            } else if (t.isEmpty()) {
                msg(s, "error.player-not-found", "player", name);
            } else {
                then.accept(t.get());
            }
        }, plugin.sync());
    }

    private <T> void after(CommandSender s, CompletableFuture<T> f, Consumer<T> then) {
        f.whenCompleteAsync((v, err) -> {
            if (err != null) {
                fail(s, err);
            } else {
                then.accept(v);
            }
        }, plugin.sync());
    }

    private static Component button(Component label, Component hover, ClickEvent<?> click) {
        return label.hoverEvent(HoverEvent.showText(hover)).clickEvent(click);
    }

    private static ClickEvent<?> callback(Consumer<CommandSender> action) {
        return ClickEvent.callback(audience -> {
            if (audience instanceof CommandSender s) {
                action.accept(s);
            }
        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build());
    }

    // ------------------------------------------------------------------ citizen commands

    private int help(CommandSender s) {
        for (String line : plugin.msg().rawList("help")) {
            s.sendMessage(plugin.msg().parse(line));
        }
        return OK;
    }

    private int self(CommandSender s) {
        Player p = requirePlayer(s);
        if (p == null) {
            return OK;
        }
        Optional<PassportRecord> rec = plugin.passports().cached(p.getUniqueId());
        if (rec.isPresent()) {
            plugin.openPassport(p, rec.get(), p.hasPermission("passport.staff"));
            return OK;
        }
        after(p, plugin.passports().application(p.getUniqueId()), app -> {
            if (app.isPresent()) {
                msg(p, "apply.pending", "date", Dates.format(app.get().createdAt()));
            } else {
                msg(p, "error.no-own-passport");
            }
        });
        return OK;
    }

    private int apply(CommandSender s) {
        Player p = requirePlayer(s);
        if (p == null) {
            return OK;
        }
        Optional<PassportRecord> rec = plugin.passports().cached(p.getUniqueId());
        if (rec.isPresent() && !rec.get().passport().revoked()) {
            msg(p, "apply.already-has-passport");
            return OK;
        }
        if (cfg().cities().isEmpty()) {
            msg(p, "apply.no-cities");
            return OK;
        }
        after(p, plugin.passports().application(p.getUniqueId()), app -> {
            if (!p.isOnline()) {
                return;
            }
            ApplicationDialog.open(p, cfg(), plugin.msg(), app.orElse(null), this::onApplicationSubmitted);
        });
        return OK;
    }

    private void onApplicationSubmitted(Player p, ApplicationDialog.Submission sub) {
        plugin.sync().execute(() -> {
            if (!p.isOnline()) {
                return;
            }
            LocalDate today = LocalDate.now(cfg().zone);
            Optional<LocalDate> birth = Dates.parseBirthDate(sub.birthDate(), today);
            if (birth.isEmpty()) {
                msg(p, "apply.invalid-birthdate", "value", sub.birthDate());
                plugin.msg().send(p, "apply.retry");
                return;
            }
            if (cfg().gender(sub.gender()).isEmpty()) {
                msg(p, "apply.invalid-gender");
                return;
            }
            if (cfg().city(sub.city()).isEmpty()) {
                msg(p, "apply.invalid-city");
                return;
            }
            after(p, plugin.passports().submitApplication(p.getUniqueId(), p.getName(), birth.get(),
                    sub.gender().toLowerCase(Locale.ROOT), sub.city().toLowerCase(Locale.ROOT)), updated -> {
                msg(p, updated ? "apply.updated" : "apply.submitted",
                        "birth", Dates.format(birth.get()),
                        "gender", cfg().genderLabel(sub.gender()),
                        "city", cfg().territoryLabel(sub.city()));
            });
        });
    }

    private int applyCancel(CommandSender s) {
        Player p = requirePlayer(s);
        if (p == null) {
            return OK;
        }
        after(p, plugin.passports().cancelApplication(p.getUniqueId(), p.getName()),
                removed -> msg(p, removed ? "apply.cancelled" : "apply.none"));
        return OK;
    }

    // ------------------------------------------------------------------ clerk commands

    private int applications(CommandSender s) {
        after(s, plugin.passports().applications(), list -> {
            if (list.isEmpty()) {
                msg(s, "applications.none");
                return;
            }
            msg(s, "applications.header", "count", list.size());
            for (Application a : list) {
                Player online = Bukkit.getPlayer(a.owner());
                Component line = plugin.msg().get("applications.entry",
                        "player", a.ownerName(),
                        "date", Dates.formatTime(a.updatedAt()),
                        "city", cfg().territoryLabel(a.city()),
                        "status", plugin.msg().get(online != null ? "applications.online" : "applications.offline"));
                line = line.append(Component.space()).append(button(plugin.msg().get("applications.review-button"),
                        Component.text("/pass issue " + a.ownerName()),
                        ClickEvent.runCommand("/pass issue " + a.ownerName())));
                s.sendMessage(line);
            }
        });
        return OK;
    }

    /** Checks that clerk and citizen are both in the same office. Returns the office id or null. */
    private String sameOffice(Player clerk, Player citizen) {
        String office = requireOffice(clerk);
        if (office == null) {
            return null;
        }
        if (citizen == null || !citizen.isOnline()) {
            msg(clerk, "issue.citizen-offline");
            return null;
        }
        Optional<String> theirs = Regions.officeAt(citizen.getLocation());
        if (theirs.isEmpty() || !theirs.get().equals(office)) {
            msg(clerk, "issue.citizen-not-in-office", "player", citizen.getName());
            return null;
        }
        return office;
    }

    private int issue(CommandSender s, String name) {
        Player clerk = requirePlayer(s);
        if (clerk == null || requireOffice(clerk) == null) {
            return OK;
        }
        Player citizen = Bukkit.getPlayerExact(name);
        if (citizen == null) {
            msg(clerk, "issue.citizen-offline");
            return OK;
        }
        if (sameOffice(clerk, citizen) == null) {
            return OK;
        }
        after(clerk, plugin.passports().application(citizen.getUniqueId()), app -> {
            if (app.isEmpty()) {
                msg(clerk, "issue.no-application");
                return;
            }
            Application a = app.get();
            msg(clerk, "issue.review",
                    "player", a.ownerName(),
                    "birth", Dates.format(a.birthDate()),
                    "gender", cfg().genderLabel(a.gender()),
                    "city", cfg().territoryLabel(a.city()),
                    "firstday", Dates.format(firstDay(citizen)),
                    "date", Dates.formatTime(a.updatedAt()));
            Component approve = button(plugin.msg().get("issue.approve-button"), plugin.msg().get("issue.approve-hover"),
                    callback(sender -> approve(clerk, citizen, a)));
            Component reject = button(plugin.msg().get("issue.reject-button"), plugin.msg().get("issue.reject-hover"),
                    ClickEvent.suggestCommand("/pass reject " + a.ownerName() + " "));
            clerk.sendMessage(approve.append(Component.space()).append(reject));
        });
        return OK;
    }

    private LocalDate firstDay(Player p) {
        long first = p.getFirstPlayed();
        if (first <= 0) {
            return LocalDate.now(cfg().zone);
        }
        return Dates.toLocalDate(Instant.ofEpochMilli(first));
    }

    private void approve(Player clerk, Player citizen, Application reviewed) {
        if (!clerk.isOnline() || !clerk.hasPermission("passport.issue")) {
            return;
        }
        String office = sameOffice(clerk, citizen);
        if (office == null) {
            return;
        }
        after(clerk, plugin.passports().issue(Actor.of(clerk), citizen.getUniqueId(), citizen.getName(),
                firstDay(citizen), reviewed.updatedAt(), office), rec -> {
            String number = PassportNumbers.format(rec.passport().number());
            msg(clerk, "issue.issued", "player", citizen.getName(), "number", number);
            if (citizen.isOnline()) {
                msg(citizen, "issue.issued-citizen", "number", number, "clerk", clerk.getName());
                plugin.openPassport(citizen, rec, citizen.hasPermission("passport.staff"));
            }
        });
    }

    private int reject(CommandSender s, String name, String reason) {
        Player clerk = requirePlayer(s);
        if (clerk == null) {
            return OK;
        }
        String office = requireOffice(clerk);
        if (office == null) {
            return OK;
        }
        withTarget(clerk, name, t -> after(clerk,
                plugin.passports().rejectApplication(Actor.of(clerk), t.uuid(), t.name(), reason, office), v -> {
                    msg(clerk, "issue.rejected", "player", t.name());
                    Player online = Bukkit.getPlayer(t.uuid());
                    if (online != null) {
                        msg(online, "issue.rejected-citizen", "reason", reason, "clerk", clerk.getName());
                    }
                }));
        return OK;
    }

    private int edit(CommandSender s, String name, String fieldName, String value) {
        Player clerk = requirePlayer(s);
        if (clerk == null) {
            return OK;
        }
        String office = requireOffice(clerk);
        if (office == null) {
            return OK;
        }
        String field = fieldName.toLowerCase(Locale.ROOT);
        if (field.equals("city") || field.equals("residence")) {
            return residence(s, name, value);
        }
        PassportService.Field f;
        Object parsed;
        switch (field) {
            case "birthdate", "birth" -> {
                f = PassportService.Field.BIRTHDATE;
                Optional<LocalDate> d = Dates.parseBirthDate(value, LocalDate.now(cfg().zone));
                if (d.isEmpty()) {
                    msg(clerk, "apply.invalid-birthdate", "value", value);
                    return OK;
                }
                parsed = d.get();
            }
            case "firstday" -> {
                f = PassportService.Field.FIRSTDAY;
                Optional<LocalDate> d = Dates.parse(value).filter(x -> !x.isAfter(LocalDate.now(cfg().zone)));
                if (d.isEmpty()) {
                    msg(clerk, "edit.invalid-date", "value", value);
                    return OK;
                }
                parsed = d.get();
            }
            case "gender" -> {
                f = PassportService.Field.GENDER;
                if (cfg().gender(value).isEmpty()) {
                    msg(clerk, "apply.invalid-gender");
                    return OK;
                }
                parsed = value.toLowerCase(Locale.ROOT);
            }
            default -> {
                msg(clerk, "edit.unknown-field", "field", fieldName);
                return OK;
            }
        }
        withTarget(clerk, name, t -> after(clerk, plugin.passports().edit(Actor.of(clerk), t.uuid(), f, parsed, office),
                rec -> msg(clerk, "edit.done", "player", t.name(), "field", field, "value", value)));
        return OK;
    }

    private int renew(CommandSender s, String name) {
        Player clerk = requirePlayer(s);
        String office = clerk == null ? null : requireOffice(clerk);
        if (office == null) {
            return OK;
        }
        withTarget(clerk, name, t -> after(clerk, plugin.passports().renew(Actor.of(clerk), t.uuid(), office), rec -> {
            msg(clerk, "renew.done", "player", t.name(), "date", Dates.format(rec.passport().expiresAt()));
            Player online = Bukkit.getPlayer(t.uuid());
            if (online != null && !online.equals(clerk)) {
                msg(online, "renew.done-citizen", "date", Dates.format(rec.passport().expiresAt()));
            }
        }));
        return OK;
    }

    private int revoke(CommandSender s, String name, String reason) {
        Player clerk = requirePlayer(s);
        String office = clerk == null ? null : requireOffice(clerk);
        if (office == null) {
            return OK;
        }
        withTarget(clerk, name, t -> after(clerk, plugin.passports().revoke(Actor.of(clerk), t.uuid(), reason, office), rec -> {
            msg(clerk, "revoke.done", "player", t.name(), "number", PassportNumbers.format(rec.passport().number()));
            Player online = Bukkit.getPlayer(t.uuid());
            if (online != null) {
                msg(online, "revoke.done-citizen", "reason", reason);
            }
        }));
        return OK;
    }

    private int reissue(CommandSender s, String name) {
        Player clerk = requirePlayer(s);
        String office = clerk == null ? null : requireOffice(clerk);
        if (office == null) {
            return OK;
        }
        withTarget(clerk, name, t -> after(clerk, plugin.passports().reissue(Actor.of(clerk), t.uuid(), office), rec -> {
            String number = PassportNumbers.format(rec.passport().number());
            msg(clerk, "reissue.done", "player", t.name(), "number", number);
            Player online = Bukkit.getPlayer(t.uuid());
            if (online != null) {
                msg(online, "reissue.done-citizen", "number", number);
            }
        }));
        return OK;
    }

    private int residence(CommandSender s, String name, String city) {
        Player clerk = requirePlayer(s);
        String office = clerk == null ? null : requireOffice(clerk);
        if (office == null) {
            return OK;
        }
        Optional<PluginConfig.Territory> c = cfg().city(city);
        if (c.isEmpty()) {
            msg(clerk, "error.unknown-city", "city", city);
            return OK;
        }
        withTarget(clerk, name, t -> after(clerk, plugin.passports().setResidence(Actor.of(clerk), t.uuid(), c.get().id(), office),
                rec -> {
                    msg(clerk, "residence.done", "player", t.name(), "city", c.get().label());
                    Player online = Bukkit.getPlayer(t.uuid());
                    if (online != null && !online.equals(clerk)) {
                        msg(online, "residence.done-citizen", "city", c.get().label());
                    }
                }));
        return OK;
    }

    // ------------------------------------------------------------------ viewing

    private int viewRequest(CommandSender s, String name) {
        Player me = requirePlayer(s);
        if (me == null) {
            return OK;
        }
        Player owner = Bukkit.getPlayerExact(name);
        if (owner == null) {
            msg(me, "view.target-offline", "player", name);
            return OK;
        }
        if (owner.equals(me)) {
            return self(me);
        }
        if (plugin.passports().cached(owner.getUniqueId()).isEmpty()) {
            msg(me, "view.target-no-passport", "player", owner.getName());
            return OK;
        }
        long cooldown = plugin.views().create(me.getUniqueId(), me.getName(), owner.getUniqueId(),
                cfg().viewTimeoutSeconds, cfg().viewCooldownSeconds);
        if (cooldown > 0) {
            msg(me, "view.cooldown", "seconds", cooldown);
            return OK;
        }
        msg(me, "view.sent", "player", owner.getName(), "seconds", cfg().viewTimeoutSeconds);
        java.util.UUID requester = me.getUniqueId();
        Component accept = button(plugin.msg().get("view.accept-button"), Component.text("/pass view accept"),
                callback(sender -> answer(owner, requester, true)));
        Component decline = button(plugin.msg().get("view.decline-button"), Component.text("/pass view decline"),
                callback(sender -> answer(owner, requester, false)));
        owner.sendMessage(plugin.msg().get("view.request", "player", me.getName(), "seconds", cfg().viewTimeoutSeconds)
                .append(Component.space()).append(accept).append(Component.space()).append(decline));
        return OK;
    }

    private int viewAnswer(CommandSender s, boolean accept) {
        Player owner = requirePlayer(s);
        if (owner == null) {
            return OK;
        }
        Optional<ViewRequests.Request> r = plugin.views().take(owner.getUniqueId());
        if (r.isEmpty()) {
            msg(owner, "view.no-request");
            return OK;
        }
        finish(owner, r.get(), accept);
        return OK;
    }

    private void answer(Player owner, java.util.UUID requester, boolean accept) {
        if (!owner.isOnline()) {
            return;
        }
        Optional<ViewRequests.Request> r = plugin.views().take(owner.getUniqueId(), requester);
        if (r.isEmpty()) {
            msg(owner, "view.no-request");
            return;
        }
        finish(owner, r.get(), accept);
    }

    private void finish(Player owner, ViewRequests.Request r, boolean accept) {
        Player requester = Bukkit.getPlayer(r.requester());
        if (requester == null) {
            msg(owner, "view.requester-left", "player", r.requesterName());
            return;
        }
        if (!accept) {
            msg(owner, "view.declined-owner", "player", requester.getName());
            msg(requester, "view.declined", "player", owner.getName());
            return;
        }
        Optional<PassportRecord> rec = plugin.passports().cached(owner.getUniqueId());
        if (rec.isEmpty()) {
            msg(owner, "error.no-own-passport");
            return;
        }
        msg(owner, "view.accepted-owner", "player", requester.getName());
        msg(requester, "view.accepted", "player", owner.getName());
        plugin.openPassport(requester, rec.get(), requester.hasPermission("passport.staff"));
    }

    private int show(CommandSender s, String name) {
        Player me = requirePlayer(s);
        if (me == null) {
            return OK;
        }
        Optional<PassportRecord> rec = plugin.passports().cached(me.getUniqueId());
        if (rec.isEmpty()) {
            msg(me, "error.no-own-passport");
            return OK;
        }
        Player target = Bukkit.getPlayerExact(name);
        if (target == null || target.equals(me)) {
            msg(me, "view.target-offline", "player", name);
            return OK;
        }
        double max = cfg().showDistance;
        if (!target.getWorld().equals(me.getWorld()) || target.getLocation().distanceSquared(me.getLocation()) > max * max) {
            msg(me, "show.too-far", "player", target.getName(), "distance", (int) max);
            return OK;
        }
        msg(me, "show.shown", "player", target.getName());
        msg(target, "show.received", "player", me.getName());
        plugin.openPassport(target, rec.get(), target.hasPermission("passport.staff"));
        return OK;
    }

    private int inspect(CommandSender s, String name) {
        Player inspector = requirePlayer(s);
        if (inspector == null) {
            return OK;
        }
        withTarget(inspector, name, t -> after(inspector, plugin.passports().get(t.uuid()), rec -> {
            if (rec.isEmpty()) {
                msg(inspector, "view.target-no-passport", "player", t.name());
                return;
            }
            PassportRecord r = rec.get();
            plugin.passports().log(Actor.of(inspector), t.uuid(), t.name(), AuditAction.INSPECT, "", "",
                    "number=" + PassportNumbers.format(r.passport().number()));
            plugin.notifier().inspection(t.uuid(), t.name(), r.passport().number(), inspector.getName());
            plugin.openPassport(inspector, r, inspector.hasPermission("passport.staff"));
            msg(inspector, "inspect.done", "player", t.name());
            Player owner = Bukkit.getPlayer(t.uuid());
            if (owner != null && !owner.equals(inspector)) {
                msg(owner, "inspect.notify-owner", "player", inspector.getName());
            }
        }));
        return OK;
    }

    // ------------------------------------------------------------------ marks

    private boolean mayManage(CommandSender s, MarkType type, String target, boolean inOffice) {
        return switch (type) {
            case POSITION -> s.hasPermission("passport.mark.position");
            case LICENSE -> s.hasPermission("passport.mark.license");
            case BAN -> s.hasPermission("passport.mark.ban");
            case PERMIT -> s.hasPermission("passport.mayor." + target) || (s.hasPermission("passport.issue") && inOffice);
            case RESIDENCE -> false;
        };
    }

    private boolean inOffice(CommandSender s) {
        return s instanceof Player p && Regions.officeAt(p.getLocation()).isPresent();
    }

    private int markAdd(CommandSender s, String name, String typeKey, String args) {
        Optional<MarkType> type = MarkType.byKey(typeKey);
        if (type.isEmpty()) {
            msg(s, "mark.unknown-type", "type", typeKey);
            return OK;
        }
        if (type.get() == MarkType.RESIDENCE) {
            return residence(s, name, args.trim().split(" ")[0]);
        }
        String[] tokens = args.trim().split("\\s+");
        String target = null;
        String text;
        Instant expires = null;
        Instant now = Instant.now();
        int from = 0;
        if (type.get().targetsTerritory()) {
            target = tokens[0].toLowerCase(Locale.ROOT);
            if (cfg().territory(target).isEmpty()) {
                msg(s, "error.unknown-territory", "territory", tokens[0]);
                return OK;
            }
            from = 1;
            if (tokens.length > 1 && Durations.looksLikeExpiry(tokens[1])) {
                Optional<Instant> e = Durations.resolveExpiry(tokens[1], now);
                if (e.isEmpty()) {
                    msg(s, "mark.invalid-duration", "value", tokens[1]);
                    return OK;
                }
                expires = e.get();
                from = 2;
            }
            text = String.join(" ", Arrays.copyOfRange(tokens, Math.min(from, tokens.length), tokens.length));
        } else {
            int end = tokens.length;
            if (tokens.length > 1 && Durations.looksLikeExpiry(tokens[tokens.length - 1])) {
                Optional<Instant> e = Durations.resolveExpiry(tokens[tokens.length - 1], now);
                if (e.isEmpty()) {
                    msg(s, "mark.invalid-duration", "value", tokens[tokens.length - 1]);
                    return OK;
                }
                expires = e.get();
                end--;
            }
            text = String.join(" ", Arrays.copyOfRange(tokens, 0, end));
            if (text.isBlank()) {
                msg(s, "mark.text-required");
                return OK;
            }
        }
        if (text.length() > 120) {
            msg(s, "mark.text-too-long", "max", 120);
            return OK;
        }
        if (!mayManage(s, type.get(), target, inOffice(s))) {
            msg(s, type.get() == MarkType.PERMIT ? "mark.permit-denied" : "error.no-permission");
            return OK;
        }
        String finalTarget = target;
        Instant finalExpires = expires;
        String finalText = text.isBlank() ? null : text;
        withTarget(s, name, t -> after(s, plugin.passports().addMark(Actor.of(s), t.uuid(), type.get(), finalTarget,
                finalText, finalExpires), res -> {
            msg(s, "mark.added", "id", res.mark().id(), "player", t.name(), "type", type.get().key(),
                    "until", finalExpires == null ? plugin.msg().raw("mark.forever") : Dates.formatTime(finalExpires));
            Player online = Bukkit.getPlayer(t.uuid());
            if (online != null && !online.equals(s)) {
                msg(online, "mark.added-citizen", "type", type.get().key(),
                        "target", finalTarget == null ? (finalText == null ? "" : finalText) : cfg().territoryLabel(finalTarget));
            }
        }));
        return OK;
    }

    private int markRemove(CommandSender s, String name, long id, String reason) {
        boolean office = inOffice(s);
        withTarget(s, name, t -> after(s, plugin.passports().removeMark(Actor.of(s), t.uuid(), id, reason,
                (Mark m) -> mayManage(s, m.type(), m.target(), office)), res -> {
            msg(s, "mark.removed", "id", id, "player", t.name());
            Player online = Bukkit.getPlayer(t.uuid());
            if (online != null && !online.equals(s)) {
                msg(online, "mark.removed-citizen", "type", res.mark().type().key(), "reason", reason);
            }
        }));
        return OK;
    }

    private int markList(CommandSender s, String name) {
        withTarget(s, name, t -> after(s, plugin.passports().get(t.uuid()), rec -> {
            if (rec.isEmpty()) {
                msg(s, "view.target-no-passport", "player", t.name());
                return;
            }
            Instant now = Instant.now();
            msg(s, "mark.list-header", "player", t.name(), "number", PassportNumbers.format(rec.get().passport().number()));
            if (rec.get().marks().isEmpty()) {
                msg(s, "mark.list-empty");
            }
            for (Mark m : rec.get().marks()) {
                String state = m.isActive(now) ? "active" : m.isExpired(now) && m.status() == net.kebabrepublic.passport.model.MarkStatus.ACTIVE
                        ? "expired" : m.status().name().toLowerCase(Locale.ROOT);
                msg(s, "mark.list-entry", "id", m.id(), "type", m.type().key(),
                        "target", m.target() == null ? "" : cfg().territoryLabel(m.target()),
                        "text", m.text() == null ? "" : m.text(),
                        "issuer", m.issuerName(), "date", Dates.format(m.issuedAt()),
                        "until", m.expiresAt() == null ? plugin.msg().raw("mark.forever") : Dates.formatTime(m.expiresAt()),
                        "state", plugin.msg().get("mark.state-" + state));
            }
        }));
        return OK;
    }

    private int permits(CommandSender s, String territory) {
        String id = territory.toLowerCase(Locale.ROOT);
        if (cfg().territory(id).isEmpty()) {
            msg(s, "error.unknown-territory", "territory", territory);
            return OK;
        }
        if (!(s.hasPermission("passport.mayor." + id) || s.hasPermission("passport.issue") || s.hasPermission("passport.staff"))) {
            msg(s, "error.no-permission");
            return OK;
        }
        after(s, plugin.passports().holders(MarkType.PERMIT, id), rows -> {
            msg(s, "permits.header", "territory", cfg().territoryLabel(id), "count", rows.size());
            for (String[] r : rows) {
                String until = r[2].isEmpty() ? plugin.msg().raw("mark.forever")
                        : Dates.formatTime(Instant.ofEpochMilli(Long.parseLong(r[2])));
                Component line = plugin.msg().get("permits.entry", "player", r[0], "id", r[1], "until", until,
                        "passport", plugin.msg().get(Boolean.parseBoolean(r[3]) ? "permits.passport-ok" : "permits.passport-invalid"));
                line = line.append(Component.space()).append(button(plugin.msg().get("permits.revoke-button"),
                        Component.text("/pass mark remove " + r[0] + " " + r[1] + " ..."),
                        ClickEvent.suggestCommand("/pass mark remove " + r[0] + " " + r[1] + " ")));
                s.sendMessage(line);
            }
        });
        return OK;
    }

    // ------------------------------------------------------------------ log

    private int log(CommandSender s, String query, int page) {
        int size = cfg().logPageSize;
        if (query == null || query.equalsIgnoreCase("all")) {
            after(s, plugin.audit().page(null, null, page, size), list -> printLog(s, list, "all", page));
            return OK;
        }
        if (PassportNumbers.looksLikeNumber(query) && PassportNumbers.parse(query).isPresent()) {
            long number = PassportNumbers.parse(query).getAsLong();
            after(s, plugin.passports().byNumber(number), rec -> {
                if (rec.isEmpty()) {
                    msg(s, "log.passport-not-found", "number", PassportNumbers.format(number));
                    return;
                }
                after(s, plugin.audit().page(rec.get().passport().owner().toString(),
                        "%" + PassportNumbers.format(number) + "%", page, size),
                        list -> printLog(s, list, PassportNumbers.format(number), page));
            });
            return OK;
        }
        withTarget(s, query, t -> after(s, plugin.audit().page(t.uuid().toString(), null, page, size),
                list -> printLog(s, list, t.name(), page)));
        return OK;
    }

    private void printLog(CommandSender s, List<AuditEntry> list, String query, int page) {
        msg(s, "log.header", "query", query, "page", page);
        if (list.isEmpty()) {
            msg(s, "log.empty");
            return;
        }
        for (AuditEntry e : list) {
            Component hover = plugin.msg().get("log.hover",
                    "before", e.before().isEmpty() ? "—" : e.before(),
                    "after", e.after().isEmpty() ? "—" : e.after(),
                    "details", e.details().isEmpty() ? "—" : e.details(),
                    "hash", e.hash().substring(0, 16));
            s.sendMessage(plugin.msg().get("log.entry",
                    "id", e.id(),
                    "time", Dates.formatTime(Instant.ofEpochMilli(e.time())),
                    "action", e.action(),
                    "actor", e.actorName(),
                    "subject", e.subjectName().isEmpty() ? "—" : e.subjectName()).hoverEvent(HoverEvent.showText(hover)));
        }
        String next = "/pass log " + ("all".equals(query) ? "all" : "\"" + query + "\"") + " " + (page + 1);
        s.sendMessage(button(plugin.msg().get("log.next-button"), Component.text(next), ClickEvent.runCommand(next)));
    }

    private int logVerify(CommandSender s) {
        msg(s, "log.verify-started");
        after(s, plugin.audit().verify(), v -> {
            if (v.ok()) {
                msg(s, "log.verify-ok", "count", v.checked());
            } else {
                msg(s, "log.verify-broken", "id", v.brokenId(), "count", v.checked(), "reason", v.reason());
            }
        });
        return OK;
    }

    private int logExport(CommandSender s) {
        after(s, plugin.audit().export(), res -> {
            plugin.passports().log(Actor.of(s), null, "", AuditAction.LOG_EXPORT, "", res[0], "rows=" + res[1]);
            msg(s, "log.exported", "file", res[0], "count", res[1]);
        });
        return OK;
    }
}
