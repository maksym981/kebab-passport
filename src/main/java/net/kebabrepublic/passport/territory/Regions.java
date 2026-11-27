package net.kebabrepublic.passport.territory;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import net.kebabrepublic.passport.geo.RegionShape;
import net.kebabrepublic.passport.geo.Vec2;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** WorldGuard region lookups used by offices and territories. */
public final class Regions {

    /** A region linked to a territory. */
    public record TerritoryRegion(ProtectedRegion region, String territoryId, boolean closed) {
    }

    private Regions() {
    }

    public static RegionManager manager(World world) {
        if (world == null) {
            return null;
        }
        return WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
    }

    private static ApplicableRegionSet at(Location loc) {
        RegionManager rm = manager(loc.getWorld());
        if (rm == null) {
            return null;
        }
        return rm.getApplicableRegions(BlockVector3.at(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
    }

    /** Id of the passport office region at this location (highest priority wins). */
    public static Optional<String> officeAt(Location loc) {
        if (!WgFlags.ready()) {
            return Optional.empty();
        }
        ApplicableRegionSet set = at(loc);
        if (set == null) {
            return Optional.empty();
        }
        ProtectedRegion best = null;
        for (ProtectedRegion r : set) {
            if (r.getFlag(WgFlags.PASSPORT_OFFICE) == StateFlag.State.ALLOW
                    && (best == null || r.getPriority() > best.getPriority())) {
                best = r;
            }
        }
        return Optional.ofNullable(best).map(ProtectedRegion::getId);
    }

    /** Every territory-linked region containing this location (nested regions included). */
    public static List<TerritoryRegion> territoriesAt(Location loc) {
        List<TerritoryRegion> out = new ArrayList<>();
        if (!WgFlags.ready()) {
            return out;
        }
        ApplicableRegionSet set = at(loc);
        if (set == null) {
            return out;
        }
        for (ProtectedRegion r : set) {
            TerritoryRegion tr = describe(r);
            if (tr != null) {
                out.add(tr);
            }
        }
        return out;
    }

    /** Territory regions intersecting a box around the location (for border visuals). */
    public static List<TerritoryRegion> territoriesNear(Location loc, int radius) {
        List<TerritoryRegion> out = new ArrayList<>();
        if (!WgFlags.ready()) {
            return out;
        }
        RegionManager rm = manager(loc.getWorld());
        if (rm == null) {
            return out;
        }
        BlockVector3 min = BlockVector3.at(loc.getBlockX() - radius, loc.getBlockY() - radius, loc.getBlockZ() - radius);
        BlockVector3 max = BlockVector3.at(loc.getBlockX() + radius, loc.getBlockY() + radius, loc.getBlockZ() + radius);
        ProtectedCuboidRegion probe = new ProtectedCuboidRegion("kebabpassport_probe", true, min, max);
        for (ProtectedRegion r : rm.getApplicableRegions(probe)) {
            TerritoryRegion tr = describe(r);
            if (tr != null) {
                out.add(tr);
            }
        }
        return out;
    }

    private static TerritoryRegion describe(ProtectedRegion r) {
        if (r.getType() == com.sk89q.worldguard.protection.regions.RegionType.GLOBAL) {
            return null;
        }
        String territory = r.getFlag(WgFlags.TERRITORY);
        if (territory == null || territory.isBlank()) {
            return null;
        }
        boolean closed = r.getFlag(WgFlags.PERMIT_REQUIRED) == StateFlag.State.ALLOW;
        return new TerritoryRegion(r, territory.trim().toLowerCase(Locale.ROOT), closed);
    }

    /** Horizontal outline of a cuboid or polygon region; null for unsupported types. */
    public static RegionShape shape(ProtectedRegion r) {
        if (r instanceof ProtectedCuboidRegion) {
            BlockVector3 min = r.getMinimumPoint();
            BlockVector3 max = r.getMaximumPoint();
            return RegionShape.cuboid(min.x(), min.z(), max.x(), max.z());
        }
        if (r instanceof ProtectedPolygonalRegion) {
            List<Vec2> pts = new ArrayList<>();
            for (BlockVector2 p : r.getPoints()) {
                pts.add(new Vec2(p.x(), p.z()));
            }
            if (pts.size() < 3) {
                return null;
            }
            return new RegionShape(pts, (x, z) -> r.contains(x, r.getMinimumPoint().y(), z));
        }
        return null;
    }
}
