package net.kebabrepublic.passport.territory;

import net.kebabrepublic.passport.config.Messages;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.geo.ExitFinder;
import net.kebabrepublic.passport.geo.RegionShape;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.service.PassportService;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Logger;

/** Decides who may be where, and moves players who may not. */
public final class TerritoryService {

    public static final String BYPASS = "passport.bypass";

    public enum Kind { ALLOW, DENY, BAN }

    public record Verdict(Kind kind, Regions.TerritoryRegion region) {
        static final Verdict ALLOW = new Verdict(Kind.ALLOW, null);
    }

    private final PassportService passports;
    private final Supplier<PluginConfig> config;
    private final Messages messages;
    private final ViolationTracker violations;
    private final Logger log;
    private final Map<UUID, Long> lastMessage = new ConcurrentHashMap<>();
    private final Set<String> warnedUnknown = ConcurrentHashMap.newKeySet();

    public TerritoryService(PassportService passports, Supplier<PluginConfig> config, Messages messages,
                            ViolationTracker violations, Logger log) {
        this.passports = passports;
        this.config = config;
        this.messages = messages;
        this.violations = violations;
        this.log = log;
    }

    // ------------------------------------------------------------------ rules

    /** Residents of the territory's city with a non-revoked passport (expired is fine). */
    public boolean isResident(PassportRecord rec, String territoryId) {
        if (rec == null || rec.passport().revoked()) {
            return false;
        }
        Optional<PluginConfig.Territory> t = config.get().territory(territoryId);
        if (t.isEmpty()) {
            if (warnedUnknown.add(territoryId)) {
                log.warning("Region uses passport-territory '" + territoryId + "', which is not in config.yml");
            }
            return false;
        }
        String city = t.get().residentsOf();
        return city != null && city.equalsIgnoreCase(rec.passport().city());
    }

    /** Active permit for the territory, and a currently valid passport. */
    public boolean hasPermit(PassportRecord rec, String territoryId, Instant now) {
        return rec != null && rec.passport().isValid(now) && rec.hasActive(MarkType.PERMIT, territoryId, now);
    }

    public boolean isBanned(PassportRecord rec, String territoryId, Instant now) {
        return rec != null && rec.hasActive(MarkType.BAN, territoryId, now);
    }

    public boolean mayEnter(PassportRecord rec, String territoryId, Instant now) {
        return isResident(rec, territoryId) || hasPermit(rec, territoryId, now);
    }

    public Verdict verdict(Player player, Location loc) {
        if (player.hasPermission(BYPASS)) {
            return Verdict.ALLOW;
        }
        List<Regions.TerritoryRegion> regions = Regions.territoriesAt(loc);
        if (regions.isEmpty()) {
            return Verdict.ALLOW;
        }
        PassportRecord rec = passports.cached(player.getUniqueId()).orElse(null);
        Instant now = Instant.now();
        // A ban overrides residency and permits.
        for (Regions.TerritoryRegion r : regions) {
            if (isBanned(rec, r.territoryId(), now)) {
                return new Verdict(Kind.BAN, r);
            }
        }
        // Every closed region the player stands in must be satisfied.
        for (Regions.TerritoryRegion r : regions) {
            if (r.closed() && !mayEnter(rec, r.territoryId(), now)) {
                return new Verdict(Kind.DENY, r);
            }
        }
        return Verdict.ALLOW;
    }

    /** Whether this player is kept out of the given region (used for border visuals). */
    public Kind blockedBy(Player player, Regions.TerritoryRegion r, PassportRecord rec, Instant now) {
        if (isBanned(rec, r.territoryId(), now)) {
            return Kind.BAN;
        }
        if (r.closed() && !mayEnter(rec, r.territoryId(), now)) {
            return Kind.DENY;
        }
        return Kind.ALLOW;
    }

    // ------------------------------------------------------------------ enforcement

    /**
     * Handles a block-changing move. Returns the location the player should be moved to instead,
     * or null to let the move happen.
     */
    public Location onMove(Player player, Location from, Location to) {
        Verdict v = verdict(player, to);
        if (v.kind() == Kind.ALLOW) {
            return null;
        }
        if (v.kind() == Kind.BAN) {
            return banDestination(player, v);
        }
        Verdict fromVerdict = verdict(player, from);
        if (fromVerdict.kind() == Kind.ALLOW) {
            notify(player, "territory.no-access", v);
            violations.record(player, v.region().territoryId(), ViolationTracker.Type.BORDER);
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            Vector away = from.toVector().subtract(to.toVector());
            away.setY(0);
            if (away.lengthSquared() < 1e-6) {
                away = player.getLocation().getDirection().multiply(-1).setY(0);
            }
            if (away.lengthSquared() > 1e-6) {
                away.normalize().multiply(config.get().pushBackStrength).setY(0.25);
                player.setVelocity(away);
            }
            return back;
        }
        // Already inside (e.g. after a permit expired): move out.
        return exitLocation(player, v);
    }

    /** Re-checks the player's current position and moves them if needed. */
    public void enforce(Player player) {
        if (!player.isOnline() || player.isDead()) {
            return;
        }
        Verdict v = verdict(player, player.getLocation());
        if (v.kind() == Kind.ALLOW) {
            return;
        }
        Location target = v.kind() == Kind.BAN ? banDestination(player, v) : exitLocation(player, v);
        if (target != null) {
            if (player.isInsideVehicle()) {
                player.leaveVehicle();
            }
            player.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
    }

    private Location banDestination(Player player, Verdict v) {
        notify(player, "territory.banned", v);
        violations.record(player, v.region().territoryId(), ViolationTracker.Type.BAN);
        Location spawn = player.getWorld().getSpawnLocation().add(0.5, 0, 0.5);
        if (verdict(player, spawn).kind() == Kind.ALLOW) {
            return spawn;
        }
        // The spawn itself lies in the banned territory; fall back to the nearest edge.
        return exitLocation(player, v);
    }

    private Location exitLocation(Player player, Verdict v) {
        if (v.kind() == Kind.DENY) {
            notify(player, "territory.moved-out", v);
            violations.record(player, v.region().territoryId(), ViolationTracker.Type.BORDER);
        }
        Location loc = player.getLocation();
        RegionShape shape = Regions.shape(v.region().region());
        if (shape == null) {
            return null;
        }
        World world = loc.getWorld();
        List<ExitFinder.Exit> exits = ExitFinder.candidates(shape, loc.getX(), loc.getZ(), config.get().exitMargin);
        for (ExitFinder.Exit e : exits) {
            Location safe = safeSpot(world, e.blockX(), e.blockZ(), loc.getBlockY());
            if (safe == null) {
                continue;
            }
            safe.setYaw(loc.getYaw());
            safe.setPitch(loc.getPitch());
            if (verdict(player, safe).kind() == Kind.ALLOW) {
                return safe;
            }
        }
        // Nested forbidden regions all around: walk outward from the first candidate.
        if (!exits.isEmpty()) {
            ExitFinder.Exit e = exits.getFirst();
            int top = world.getHighestBlockYAt(e.blockX(), e.blockZ()) + 1;
            Location l = new Location(world, e.blockX() + 0.5, top, e.blockZ() + 0.5, loc.getYaw(), loc.getPitch());
            if (verdict(player, l).kind() == Kind.ALLOW) {
                return l;
            }
        }
        log.warning("Could not find a safe spot outside region " + v.region().region().getId() + " for "
                + player.getName() + "; check that the region is not surrounded by other closed regions");
        return null;
    }

    /** Two passable blocks with something to stand on (or a creative player who can fly). */
    private static Location safeSpot(World world, int x, int z, int nearY) {
        int min = world.getMinHeight() + 1;
        int max = world.getMaxHeight() - 2;
        for (int dy = 0; dy <= 24; dy++) {
            for (int sign : new int[]{1, -1}) {
                int y = nearY + dy * sign;
                if (y < min || y > max) {
                    continue;
                }
                Block feet = world.getBlockAt(x, y, z);
                Block head = feet.getRelative(0, 1, 0);
                Block ground = feet.getRelative(0, -1, 0);
                if (feet.isPassable() && head.isPassable() && !feet.isLiquid() && !head.isLiquid()
                        && ground.getType().isSolid() && ground.getType() != Material.MAGMA_BLOCK) {
                    return new Location(world, x + 0.5, y, z + 0.5);
                }
                if (dy == 0) {
                    break;
                }
            }
        }
        int top = world.getHighestBlockYAt(x, z) + 1;
        if (top >= min && top <= max) {
            return new Location(world, x + 0.5, top, z + 0.5);
        }
        return null;
    }

    private void notify(Player player, String key, Verdict v) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(player.getUniqueId());
        if (last != null && now - last < 3000) {
            return;
        }
        lastMessage.put(player.getUniqueId(), now);
        messages.send(player, key, "territory", config.get().territoryLabel(v.region().territoryId()));
    }

    public void forget(UUID player) {
        lastMessage.remove(player);
    }

    /** Players currently standing in any closed region they may not be in (debug/status use). */
    public Set<UUID> violatorsOnline(Iterable<? extends Player> players) {
        Set<UUID> out = new HashSet<>();
        for (Player p : players) {
            if (verdict(p, p.getLocation()).kind() != Kind.ALLOW) {
                out.add(p.getUniqueId());
            }
        }
        return out;
    }
}
