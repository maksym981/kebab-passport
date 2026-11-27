package net.kebabrepublic.passport.territory;

import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.geo.ExitFinder;
import net.kebabrepublic.passport.geo.RegionShape;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.service.PassportService;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Per-player border wall shown near territories the player may not enter. Uses client-side block
 * changes (only replacing air) or particles; real blocks are never touched.
 */
public final class BorderVisualizer {

    private static final Particle.DustOptions DUST = new Particle.DustOptions(Color.fromRGB(0xE02020), 1.2f);

    private final PassportService passports;
    private final TerritoryService territories;
    private final Supplier<PluginConfig> config;
    /** Fake blocks currently shown, per player. */
    private final Map<UUID, Shown> shown = new HashMap<>();
    private final Set<UUID> dirty = new HashSet<>();

    private record Shown(UUID world, Set<Long> blocks) {
    }

    public BorderVisualizer(PassportService passports, TerritoryService territories, Supplier<PluginConfig> config) {
        this.passports = passports;
        this.territories = territories;
        this.config = config;
    }

    public void markDirty(Player p) {
        dirty.add(p.getUniqueId());
    }

    /** Called every few ticks: refresh players who moved, redraw particles for everyone near a border. */
    public void tick(Iterable<? extends Player> online, boolean particleFrame) {
        PluginConfig cfg = config.get();
        for (Player p : online) {
            boolean isDirty = dirty.remove(p.getUniqueId());
            if (cfg.borderStyle == PluginConfig.BorderStyle.GLASS && isDirty) {
                updateGlass(p, cfg);
            } else if (cfg.borderStyle == PluginConfig.BorderStyle.PARTICLES && particleFrame) {
                drawParticles(p, cfg);
            } else if (cfg.borderStyle != PluginConfig.BorderStyle.GLASS && shown.containsKey(p.getUniqueId())) {
                clear(p);
            }
        }
    }

    private List<Location> wallPoints(Player p, PluginConfig cfg) {
        List<Location> out = new ArrayList<>();
        if (p.hasPermission(TerritoryService.BYPASS)) {
            return out;
        }
        Location loc = p.getLocation();
        World world = loc.getWorld();
        PassportRecord rec = passports.cached(p.getUniqueId()).orElse(null);
        Instant now = Instant.now();
        int radius = cfg.borderDistance;
        for (Regions.TerritoryRegion r : Regions.territoriesNear(loc, radius + 1)) {
            if (territories.blockedBy(p, r, rec, now) == TerritoryService.Kind.ALLOW) {
                continue;
            }
            if (r.region().contains(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())) {
                continue; // inside: they are being moved out, a wall would only get in the way
            }
            RegionShape shape = Regions.shape(r.region());
            if (shape == null || ExitFinder.distanceToOutline(shape, loc.getX(), loc.getZ()) > radius) {
                continue;
            }
            int minY = Math.max(r.region().getMinimumPoint().y(), loc.getBlockY() - cfg.borderBelow);
            int maxY = Math.min(r.region().getMaximumPoint().y(), loc.getBlockY() + cfg.borderAbove);
            minY = Math.max(minY, world.getMinHeight());
            maxY = Math.min(maxY, world.getMaxHeight() - 1);
            for (int[] col : ExitFinder.outlineBlocksNear(shape, loc.getX(), loc.getZ(), radius, cfg.borderMaxBlocks)) {
                if (!world.isChunkLoaded(col[0] >> 4, col[1] >> 4)) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    out.add(new Location(world, col[0], y, col[1]));
                    if (out.size() >= cfg.borderMaxBlocks) {
                        return out;
                    }
                }
            }
        }
        return out;
    }

    private void updateGlass(Player p, PluginConfig cfg) {
        World world = p.getWorld();
        Set<Long> want = new HashSet<>();
        List<BlockState> send = new ArrayList<>();
        Shown prev = shown.get(p.getUniqueId());
        boolean sameWorld = prev != null && prev.world().equals(world.getUID());
        for (Location l : wallPoints(p, cfg)) {
            Block b = l.getBlock();
            if (!b.getType().isAir()) {
                continue;
            }
            long key = pack(b.getX(), b.getY(), b.getZ());
            want.add(key);
            if (!sameWorld || !prev.blocks().contains(key)) {
                BlockState fake = b.getState();
                fake.setType(Material.RED_STAINED_GLASS);
                send.add(fake);
            }
        }
        if (sameWorld) {
            for (long key : prev.blocks()) {
                if (!want.contains(key)) {
                    int[] xyz = unpack(key);
                    if (world.isChunkLoaded(xyz[0] >> 4, xyz[2] >> 4)) {
                        send.add(world.getBlockAt(xyz[0], xyz[1], xyz[2]).getState());
                    }
                }
            }
        }
        if (!send.isEmpty()) {
            p.sendBlockChanges(send);
        }
        if (want.isEmpty()) {
            shown.remove(p.getUniqueId());
        } else {
            shown.put(p.getUniqueId(), new Shown(world.getUID(), want));
        }
    }

    private void drawParticles(Player p, PluginConfig cfg) {
        for (Location l : wallPoints(p, cfg)) {
            if (l.getBlock().getType().isAir()) {
                p.spawnParticle(Particle.DUST, l.add(0.5, 0.5, 0.5), 1, 0.2, 0.3, 0.2, 0, DUST);
            }
        }
    }

    /** Restores every fake block the player sees. */
    public void clear(Player p) {
        Shown prev = shown.remove(p.getUniqueId());
        if (prev == null || !prev.world().equals(p.getWorld().getUID())) {
            return;
        }
        World world = p.getWorld();
        List<BlockState> restore = new ArrayList<>();
        for (long key : prev.blocks()) {
            int[] xyz = unpack(key);
            if (world.isChunkLoaded(xyz[0] >> 4, xyz[2] >> 4)) {
                restore.add(world.getBlockAt(xyz[0], xyz[1], xyz[2]).getState());
            }
        }
        if (!restore.isEmpty()) {
            p.sendBlockChanges(restore);
        }
    }

    /** Forget state without sending anything (player quit or changed world). */
    public void forget(UUID player) {
        shown.remove(player);
        dirty.remove(player);
    }

    public void clearAll(Iterable<? extends Player> online) {
        for (Player p : online) {
            clear(p);
        }
        shown.clear();
        dirty.clear();
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private static int[] unpack(long v) {
        int x = (int) (v >> 38);
        int y = (int) (v << 52 >> 52);
        int z = (int) (v << 26 >> 38);
        return new int[]{x, y, z};
    }
}
