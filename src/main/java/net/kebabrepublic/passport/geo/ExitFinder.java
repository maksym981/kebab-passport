package net.kebabrepublic.passport.geo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the nearest block column just outside a region, measured horizontally from a player
 * standing inside it. Candidates are ordered nearest first so the caller can skip ones that are
 * unsafe or inside another forbidden region.
 */
public final class ExitFinder {

    /** How far beyond the outline to search for the first outside block. */
    private static final double MAX_PUSH = 24.0;
    private static final double STEP = 0.5;

    private ExitFinder() {
    }

    /** A block column outside the region, with the horizontal distance from the player. */
    public record Exit(int blockX, int blockZ, double distance) {
    }

    /**
     * @param shape  region outline
     * @param px     player x (continuous)
     * @param pz     player z (continuous)
     * @param margin extra whole blocks to step beyond the first outside block
     */
    public static List<Exit> candidates(RegionShape shape, double px, double pz, int margin) {
        Vec2 p = new Vec2(px, pz);
        List<Exit> out = new ArrayList<>();
        for (Vec2[] edge : shape.edges()) {
            // Work with block centres so the outline runs through the middle of boundary blocks.
            Vec2 a = edge[0].add(new Vec2(0.5, 0.5));
            Vec2 b = edge[1].add(new Vec2(0.5, 0.5));
            Vec2 closest = Vec2.closestOnSegment(a, b, p);
            Vec2 dir = closest.sub(p).normalized();
            if (dir.length() == 0) {
                // Standing exactly on the outline: try both edge normals.
                Vec2 along = b.sub(a).normalized();
                addPush(shape, closest, new Vec2(-along.z(), along.x()), p, margin, out);
                addPush(shape, closest, new Vec2(along.z(), -along.x()), p, margin, out);
            } else {
                addPush(shape, closest, dir, p, margin, out);
            }
        }
        out.sort(Comparator.comparingDouble(Exit::distance));
        return dedupe(out);
    }

    /** The single nearest exit, or null if none could be found. */
    public static Exit nearest(RegionShape shape, double px, double pz, int margin) {
        List<Exit> c = candidates(shape, px, pz, margin);
        return c.isEmpty() ? null : c.getFirst();
    }

    private static void addPush(RegionShape shape, Vec2 start, Vec2 dir, Vec2 player, int margin, List<Exit> out) {
        for (double d = 0; d <= MAX_PUSH; d += STEP) {
            Vec2 q = start.add(dir.scale(d));
            int bx = (int) Math.floor(q.x());
            int bz = (int) Math.floor(q.z());
            if (!shape.contains(bx, bz)) {
                Vec2 extra = q.add(dir.scale(margin));
                int ex = (int) Math.floor(extra.x());
                int ez = (int) Math.floor(extra.z());
                if (shape.contains(ex, ez)) {
                    ex = bx;
                    ez = bz;
                }
                out.add(new Exit(ex, ez, player.distance(new Vec2(ex + 0.5, ez + 0.5))));
                return;
            }
        }
    }

    private static List<Exit> dedupe(List<Exit> sorted) {
        List<Exit> out = new ArrayList<>();
        for (Exit e : sorted) {
            boolean dup = false;
            for (Exit o : out) {
                if (o.blockX() == e.blockX() && o.blockZ() == e.blockZ()) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                out.add(e);
            }
        }
        return out;
    }

    /** Horizontal distance from a point to the nearest outline edge (block-centre outline). */
    public static double distanceToOutline(RegionShape shape, double px, double pz) {
        Vec2 p = new Vec2(px, pz);
        double best = Double.MAX_VALUE;
        for (Vec2[] edge : shape.edges()) {
            Vec2 a = edge[0].add(new Vec2(0.5, 0.5));
            Vec2 b = edge[1].add(new Vec2(0.5, 0.5));
            best = Math.min(best, Vec2.closestOnSegment(a, b, p).distance(p));
        }
        return best;
    }

    /**
     * Block columns on the outline within {@code radius} of the point, used to draw the
     * per-player border wall. Boundary blocks belong to the region, so the wall sits on them.
     */
    public static List<int[]> outlineBlocksNear(RegionShape shape, double px, double pz, double radius, int limit) {
        List<int[]> out = new ArrayList<>();
        Vec2 p = new Vec2(px, pz);
        for (Vec2[] edge : shape.edges()) {
            Vec2 a = edge[0];
            Vec2 b = edge[1];
            // Skip edges entirely out of range.
            Vec2 c = Vec2.closestOnSegment(a.add(new Vec2(0.5, 0.5)), b.add(new Vec2(0.5, 0.5)), p);
            if (c.distance(p) > radius) {
                continue;
            }
            int steps = (int) Math.ceil(Math.max(Math.abs(b.x() - a.x()), Math.abs(b.z() - a.z())));
            for (int i = 0; i <= steps; i++) {
                double t = steps == 0 ? 0 : (double) i / steps;
                int bx = (int) Math.round(a.x() + (b.x() - a.x()) * t);
                int bz = (int) Math.round(a.z() + (b.z() - a.z()) * t);
                if (new Vec2(bx + 0.5, bz + 0.5).distance(p) > radius) {
                    continue;
                }
                boolean dup = false;
                for (int[] o : out) {
                    if (o[0] == bx && o[1] == bz) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) {
                    out.add(new int[]{bx, bz});
                    if (out.size() >= limit) {
                        return out;
                    }
                }
            }
        }
        return out;
    }
}
