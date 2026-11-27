package net.kebabrepublic.passport.geo;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExitFinderTest {

    @Test
    void cuboidExitsThroughNearestFace() {
        RegionShape box = RegionShape.cuboid(0, 0, 99, 49);
        // Player near the west face (x = 0).
        ExitFinder.Exit e = ExitFinder.nearest(box, 3.5, 20.5, 1);
        assertNotNull(e);
        assertFalse(box.contains(e.blockX(), e.blockZ()));
        assertEquals(-2, e.blockX());
        assertEquals(20, e.blockZ());
    }

    @Test
    void cuboidExitsThroughNorthFace() {
        RegionShape box = RegionShape.cuboid(0, 0, 99, 49);
        ExitFinder.Exit e = ExitFinder.nearest(box, 50.5, 47.5, 1);
        assertNotNull(e);
        assertEquals(50, e.blockX());
        assertEquals(51, e.blockZ());
        assertFalse(box.contains(e.blockX(), e.blockZ()));
    }

    @Test
    void cuboidCornerHandledWithNegativeCoordinates() {
        RegionShape box = RegionShape.cuboid(-10, -10, 10, 10);
        ExitFinder.Exit e = ExitFinder.nearest(box, -9.5, 0.5, 0);
        assertNotNull(e);
        assertEquals(-11, e.blockX());
        assertFalse(box.contains(e.blockX(), e.blockZ()));
    }

    @Test
    void candidatesAreSortedAndAllOutside() {
        RegionShape box = RegionShape.cuboid(0, 0, 20, 20);
        List<ExitFinder.Exit> c = ExitFinder.candidates(box, 5.5, 8.5, 1);
        assertEquals(4, c.size());
        for (int i = 1; i < c.size(); i++) {
            assertTrue(c.get(i - 1).distance() <= c.get(i).distance());
        }
        for (ExitFinder.Exit e : c) {
            assertFalse(box.contains(e.blockX(), e.blockZ()));
        }
    }

    @Test
    void triangleExitsThroughHypotenuse() {
        // Right triangle with legs on the axes; hypotenuse from (100,0) to (0,100).
        RegionShape tri = RegionShape.polygon(List.of(new Vec2(0, 0), new Vec2(100, 0), new Vec2(0, 100)));
        assertTrue(tri.contains(10, 10));
        assertFalse(tri.contains(60, 60));
        ExitFinder.Exit e = ExitFinder.nearest(tri, 47.5, 47.5, 1);
        assertNotNull(e);
        assertFalse(tri.contains(e.blockX(), e.blockZ()));
        // Exit should be just beyond the diagonal, close to the player.
        assertTrue(e.blockX() + e.blockZ() > 100);
        assertTrue(e.distance() < 6, "distance " + e.distance());
    }

    @Test
    void concavePolygonPicksTheNotchEdge() {
        // U shape opening north: notch between x=40..60 for z>=40.
        RegionShape u = RegionShape.polygon(List.of(
                new Vec2(0, 0), new Vec2(100, 0), new Vec2(100, 100), new Vec2(60, 100),
                new Vec2(60, 40), new Vec2(40, 40), new Vec2(40, 100), new Vec2(0, 100)));
        assertTrue(u.contains(37, 70));
        assertFalse(u.contains(50, 70));
        ExitFinder.Exit e = ExitFinder.nearest(u, 37.5, 70.5, 1);
        assertNotNull(e);
        assertFalse(u.contains(e.blockX(), e.blockZ()));
        assertTrue(e.blockX() > 40 && e.blockX() < 60, "x=" + e.blockX());
    }

    @Test
    void polygonContainsMatchesBoundaryRules() {
        RegionShape sq = RegionShape.polygon(List.of(new Vec2(0, 0), new Vec2(10, 0), new Vec2(10, 10), new Vec2(0, 10)));
        assertTrue(sq.contains(0, 0));
        assertTrue(sq.contains(10, 10));
        assertTrue(sq.contains(10, 5));
        assertTrue(sq.contains(5, 5));
        assertFalse(sq.contains(11, 5));
        assertFalse(sq.contains(-1, 5));
    }

    @Test
    void outlineBlocksOnlyNearPlayer() {
        RegionShape box = RegionShape.cuboid(0, 0, 100, 100);
        List<int[]> blocks = ExitFinder.outlineBlocksNear(box, -5.5, 50.5, 10, 500);
        assertFalse(blocks.isEmpty());
        for (int[] b : blocks) {
            assertEquals(0, b[0]);
            assertTrue(Math.abs(b[1] - 50) <= 10);
        }
        assertTrue(ExitFinder.distanceToOutline(box, -5.5, 50.5) < 7);
    }
}
