package net.kebabrepublic.passport.geo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * Horizontal outline of a region in block coordinates, as WorldGuard defines it: the vertices
 * are block positions and boundary blocks belong to the region. Works for cuboids (4 vertices)
 * and arbitrary polygons.
 */
public final class RegionShape {

    private final List<Vec2> vertices;
    private final BiPredicate<Integer, Integer> containsBlock;

    public RegionShape(List<Vec2> vertices, BiPredicate<Integer, Integer> containsBlock) {
        if (vertices.size() < 3) {
            throw new IllegalArgumentException("A region outline needs at least 3 vertices");
        }
        this.vertices = List.copyOf(vertices);
        this.containsBlock = containsBlock;
    }

    /** Axis-aligned cuboid between two inclusive block corners. */
    public static RegionShape cuboid(int minX, int minZ, int maxX, int maxZ) {
        int x0 = Math.min(minX, maxX), x1 = Math.max(minX, maxX);
        int z0 = Math.min(minZ, maxZ), z1 = Math.max(minZ, maxZ);
        List<Vec2> v = List.of(new Vec2(x0, z0), new Vec2(x1, z0), new Vec2(x1, z1), new Vec2(x0, z1));
        return new RegionShape(v, (x, z) -> x >= x0 && x <= x1 && z >= z0 && z <= z1);
    }

    /** Polygon with WorldGuard semantics: block inside the polygon or on its outline. */
    public static RegionShape polygon(List<Vec2> points) {
        List<Vec2> copy = new ArrayList<>(points);
        return new RegionShape(copy, (x, z) -> polygonContains(copy, x, z));
    }

    public List<Vec2> vertices() {
        return vertices;
    }

    public boolean contains(int blockX, int blockZ) {
        return containsBlock.test(blockX, blockZ);
    }

    /** Edges as consecutive vertex pairs, closing the loop. */
    public List<Vec2[]> edges() {
        List<Vec2[]> out = new ArrayList<>(vertices.size());
        for (int i = 0; i < vertices.size(); i++) {
            out.add(new Vec2[]{vertices.get(i), vertices.get((i + 1) % vertices.size())});
        }
        return out;
    }

    /**
     * Point-in-polygon matching WorldGuard's ProtectedPolygonalRegion#contains: points on an
     * edge or vertex count as inside, otherwise even-odd crossing test.
     */
    static boolean polygonContains(List<Vec2> pts, int targetX, int targetZ) {
        int n = pts.size();
        boolean inside = false;
        int xOld = (int) pts.get(n - 1).x();
        int zOld = (int) pts.get(n - 1).z();
        for (Vec2 p : pts) {
            int xNew = (int) p.x();
            int zNew = (int) p.z();
            if (xNew == targetX && zNew == targetZ) {
                return true;
            }
            int x1, z1, x2, z2;
            if (xNew > xOld) {
                x1 = xOld; x2 = xNew; z1 = zOld; z2 = zNew;
            } else {
                x1 = xNew; x2 = xOld; z1 = zNew; z2 = zOld;
            }
            if (x1 <= targetX && targetX <= x2) {
                long crossProduct = ((long) targetZ - z1) * (x2 - x1) - ((long) z2 - z1) * (targetX - x1);
                if (crossProduct == 0) {
                    if ((z1 <= targetZ) == (targetZ <= z2)) {
                        return true;
                    }
                } else if (crossProduct < 0 && (x1 != targetX)) {
                    inside = !inside;
                }
            }
            xOld = xNew;
            zOld = zNew;
        }
        return inside;
    }
}
