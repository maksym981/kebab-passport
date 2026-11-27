package net.kebabrepublic.passport.photo;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BustRendererTest {

    static final int HEAD = 0xFFC08040;
    static final int HAT = 0xFF202080;
    static final int BODY = 0xFF30A030;
    static final int JACKET = 0xFFA03030;
    static final int RARM = 0xFF808000;
    static final int LARM = 0xFF008080;
    static final int SLEEVE = 0xFFFFFFFF;

    private static void fill(BufferedImage img, int x, int y, int w, int h, int argb) {
        for (int yy = y; yy < y + h; yy++) {
            for (int xx = x; xx < x + w; xx++) {
                img.setRGB(xx, yy, argb);
            }
        }
    }

    /** A synthetic modern skin with distinct colours per part. */
    static BufferedImage modernSkin(boolean slim) {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        int armW = slim ? 3 : 4;
        fill(img, 8, 8, 8, 8, HEAD);
        fill(img, 20, 20, 8, 12, BODY);
        fill(img, 44, 20, armW, 12, RARM);
        fill(img, 36, 52, armW, 12, LARM);
        // Hat: only the top two rows (a brim).
        fill(img, 40, 8, 8, 2, HAT);
        // Jacket: a single vertical stripe in the middle of the torso.
        fill(img, 23, 36, 2, 12, JACKET);
        // Left sleeve overlay on the first row only.
        fill(img, 52, 52, armW, 1, SLEEVE);
        return img;
    }

    @Test
    void classicSkinLayout() {
        int[][] px = BustRenderer.render(modernSkin(false), false);
        assertEquals(16, px.length);
        assertEquals(16, px[0].length);
        assertEquals(HAT, px[0][4]);
        assertEquals(HAT, px[1][11]);
        assertEquals(HEAD, px[2][4]);
        assertEquals(HEAD, px[7][11]);
        assertEquals(0, px[0][0] >>> 24, "background must stay transparent");
        assertEquals(0, px[7][15] >>> 24);
        assertEquals(BODY, px[8][4]);
        assertEquals(JACKET, px[8][7]);
        assertEquals(JACKET, px[15][8]);
        assertEquals(RARM, px[8][0]);
        assertEquals(RARM, px[15][3]);
        assertEquals(SLEEVE, px[8][12]);
        assertEquals(LARM, px[9][15]);
    }

    @Test
    void slimSkinLeavesOuterColumnsEmpty() {
        int[][] px = BustRenderer.render(modernSkin(true), true);
        assertEquals(0, px[10][0] >>> 24);
        assertEquals(RARM, px[10][1]);
        assertEquals(RARM, px[10][3]);
        assertEquals(LARM, px[10][12]);
        assertEquals(LARM, px[10][14]);
        assertEquals(0, px[10][15] >>> 24);
    }

    @Test
    void slimDetection() {
        assertTrue(BustRenderer.detectSlim(modernSkin(true)));
        assertFalse(BustRenderer.detectSlim(modernSkin(false)));
    }

    @Test
    void legacySkinMirrorsRightArmAndIgnoresOpaqueHat() {
        BufferedImage img = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fill(img, 8, 8, 8, 8, HEAD);
        fill(img, 20, 20, 8, 12, BODY);
        fill(img, 44, 20, 4, 12, RARM);
        img.setRGB(44, 20, 0xFFFF0000); // marker on the arm's outer column
        // Old skins often have a fully opaque black hat area, which the client ignores.
        fill(img, 40, 8, 8, 8, 0xFF000000);
        int[][] px = BustRenderer.render(img, false);
        assertEquals(HEAD, px[0][4]);
        assertEquals(0xFFFF0000, px[8][0]);
        assertEquals(0xFFFF0000, px[8][15], "left arm mirrors the right arm");
        assertEquals(RARM, px[8][12]);
        assertEquals(BODY, px[8][4]);
    }

    @Test
    void legacySkinWithRealHatUsesIt() {
        BufferedImage img = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fill(img, 8, 8, 8, 8, HEAD);
        fill(img, 40, 8, 8, 1, HAT);
        int[][] px = BustRenderer.render(img, false);
        assertEquals(HAT, px[0][5]);
        assertEquals(HEAD, px[1][5]);
    }

    @Test
    void hdSkinIsSampledOnTheBaseGrid() {
        BufferedImage base = modernSkin(false);
        BufferedImage hd = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                hd.setRGB(x, y, base.getRGB(x / 2, y / 2));
            }
        }
        int[][] a = BustRenderer.render(base, false);
        int[][] b = BustRenderer.render(hd, false);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                assertEquals(a[y][x], b[y][x]);
            }
        }
    }

    @Test
    void rejectsOddSizes() {
        assertThrows(IllegalArgumentException.class,
                () -> BustRenderer.render(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB), false));
    }

    @Test
    void placeholderIsHeadAndShoulders() {
        int[][] px = BustRenderer.placeholder();
        assertTrue((px[3][8] >>> 24) > 0);
        assertEquals(0, px[3][0] >>> 24);
        assertTrue((px[12][0] >>> 24) > 0);
    }

    @Test
    void glyphEncodingKeepsRowsAlignedAndMergesRuns() {
        int[][] px = BustRenderer.render(modernSkin(false), false);
        List<PixelGlyphs.Run> runs = PixelGlyphs.encode(px);
        int total = 0;
        int coloured = 0;
        for (PixelGlyphs.Run r : runs) {
            total += PixelGlyphs.advance(r.text());
            if (r.rgb() >= 0) {
                coloured++;
            }
        }
        // Pen ends at the right edge of the 32px wide image.
        assertEquals(32, total);
        // Far fewer components than pixels thanks to run merging.
        assertTrue(coloured < 100, "coloured runs: " + coloured);
    }

    @Test
    void spaceEncodingIsExact() {
        for (int px = -200; px <= 200; px++) {
            assertEquals(px, PixelGlyphs.advance(PixelGlyphs.space(px)));
        }
    }
}
