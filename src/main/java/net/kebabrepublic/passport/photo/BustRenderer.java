package net.kebabrepublic.passport.photo;

import java.awt.image.BufferedImage;

/**
 * Renders a 16x16 head-and-shoulders portrait from a Minecraft skin, one skin pixel per output
 * pixel. Layout: head front (8x8) centred on top with the hat layer, below it the top 8 rows of
 * the torso front, flanked by the front of both arms, each with their overlay layers.
 *
 * <p>Supports 64x64 skins (classic 4px or slim 3px arms) and legacy 64x32 skins, whose left arm
 * mirrors the right arm and which have no body or arm overlays. Output is ARGB; fully
 * transparent pixels are background.
 */
public final class BustRenderer {

    public static final int SIZE = 16;

    private BustRenderer() {
    }

    public static int[][] render(BufferedImage skin, boolean slim) {
        int w = skin.getWidth();
        int h = skin.getHeight();
        if (w < 64 || (h != w && h * 2 != w)) {
            throw new IllegalArgumentException("Unsupported skin size " + w + "x" + h);
        }
        // HD skins: sample at the base 64-pixel grid.
        int scale = w / 64;
        boolean legacy = h * 2 == w;
        Sampler s = new Sampler(skin, scale);
        int[][] out = new int[SIZE][SIZE];
        int armW = slim ? 3 : 4;

        // Head front + hat. Legacy skins with a fully opaque hat area have no real hat layer.
        boolean useHat = !legacy || hasTransparency(s, 40, 8, 8, 8);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int base = opaque(s.get(8 + x, 8 + y));
                int px = base;
                if (useHat) {
                    px = over(s.get(40 + x, 8 + y), base);
                }
                out[y][4 + x] = px;
            }
        }

        // Torso front (top 8 rows) + jacket.
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int px = opaque(s.get(20 + x, 20 + y));
                if (!legacy) {
                    px = over(s.get(20 + x, 36 + y), px);
                }
                out[8 + y][4 + x] = px;
            }
        }

        // Right arm (viewer's left). Front face starts at x=44 for both models.
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < armW; x++) {
                int px = opaque(s.get(44 + x, 20 + y));
                if (!legacy) {
                    px = over(s.get(44 + x, 36 + y), px);
                }
                out[8 + y][4 - armW + x] = px;
            }
        }

        // Left arm (viewer's right).
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < armW; x++) {
                int px;
                if (legacy) {
                    // Mirror of the right arm's front face.
                    px = opaque(s.get(44 + (armW - 1 - x), 20 + y));
                } else {
                    px = opaque(s.get(36 + x, 52 + y));
                    px = over(s.get(52 + x, 52 + y), px);
                }
                out[8 + y][12 + x] = px;
            }
        }
        return out;
    }

    /** Detects slim arms when the profile does not say: the 4th column of the arm front is empty. */
    public static boolean detectSlim(BufferedImage skin) {
        int scale = skin.getWidth() / 64;
        if (skin.getHeight() * 2 == skin.getWidth()) {
            return false;
        }
        Sampler s = new Sampler(skin, scale);
        for (int y = 20; y < 32; y++) {
            if ((s.get(47, y) >>> 24) != 0) {
                return false;
            }
        }
        return true;
    }

    /** A neutral grey silhouette used when the skin is unavailable. */
    public static int[][] placeholder() {
        int[][] out = new int[SIZE][SIZE];
        int head = 0xFF9A9A9A;
        int body = 0xFF7D7D7D;
        int edge = 0xFF6A6A6A;
        for (int y = 0; y < 8; y++) {
            for (int x = 4; x < 12; x++) {
                boolean corner = (y == 0 || y == 7) && (x == 4 || x == 11);
                out[y][x] = corner ? 0 : head;
            }
        }
        for (int y = 8; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                boolean shoulderCut = y == 8 && (x == 0 || x == 15);
                out[y][x] = shoulderCut ? 0 : (x == 3 || x == 12 ? edge : body);
            }
        }
        return out;
    }

    private static boolean hasTransparency(Sampler s, int x0, int y0, int w, int h) {
        for (int y = y0; y < y0 + h; y++) {
            for (int x = x0; x < x0 + w; x++) {
                if ((s.get(x, y) >>> 24) < 128) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Base layers are rendered without transparency by the client. */
    private static int opaque(int argb) {
        return 0xFF000000 | (argb & 0xFFFFFF);
    }

    /** Overlay layers are either shown or not (the client uses an alpha cutout). */
    private static int over(int top, int bottom) {
        return (top >>> 24) >= 26 ? opaque(top) : bottom;
    }

    private record Sampler(BufferedImage img, int scale) {
        int get(int x, int y) {
            return img.getRGB(x * scale, y * scale);
        }
    }
}
