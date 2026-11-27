package net.kebabrepublic.passport.photo;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a pixel grid into text runs for the resource pack font {@code kebab:passport}.
 *
 * <p>Glyph map (must match {@code resourcepack/assets/kebab/font/passport.json}):
 * <ul>
 *   <li>{@code U+E000..U+E01F}: a 2x2 solid square, one glyph per row, each with an ascent 2px
 *       lower than the previous so row {@code r} is drawn {@code 2r} pixels below the line top.
 *       Bitmap glyphs advance by their width + 1, so each square is followed by a -1 space to
 *       get a 2px grid.</li>
 *   <li>{@code U+E101..U+E107}: spaces of -1, -2, -4 ... -64 px.</li>
 *   <li>{@code U+E111..U+E117}: spaces of +1, +2, +4 ... +64 px.</li>
 * </ul>
 * Same-coloured neighbours in a row are merged into one run, so one text component is emitted
 * per colour run instead of per pixel.
 */
public final class PixelGlyphs {

    public static final int PIXEL = 2;
    public static final int MAX_ROWS = 32;
    public static final char ROW_BASE = '';
    public static final char NEG_BASE = '';
    public static final char POS_BASE = '';

    private PixelGlyphs() {
    }

    /** A run of text; {@code rgb} is -1 for uncoloured spacing. */
    public record Run(String text, int rgb) {
    }

    /** Text that moves the pen by {@code px} pixels (positive or negative) using binary spaces. */
    public static String space(int px) {
        if (px == 0) {
            return "";
        }
        char base = px < 0 ? NEG_BASE : POS_BASE;
        int left = Math.abs(px);
        StringBuilder sb = new StringBuilder();
        for (int bit = 6; bit >= 0; bit--) {
            int v = 1 << bit;
            while (left >= v) {
                sb.append((char) (base + bit + 1));
                left -= v;
            }
        }
        return sb.toString();
    }

    /**
     * Encodes the grid. The pen starts at the left edge of the image on the first text line and
     * ends at its right edge, so text can continue on the same line after a gap.
     */
    public static List<Run> encode(int[][] grid) {
        int rows = Math.min(grid.length, MAX_ROWS);
        int width = grid.length == 0 ? 0 : grid[0].length;
        int rowAdvance = width * PIXEL;
        List<Run> runs = new ArrayList<>();
        StringBuilder pendingSpace = new StringBuilder();
        for (int r = 0; r < rows; r++) {
            char glyph = (char) (ROW_BASE + r);
            int x = 0;
            while (x < width) {
                int argb = grid[r][x];
                int end = x + 1;
                if ((argb >>> 24) < 128) {
                    while (end < width && (grid[r][end] >>> 24) < 128) {
                        end++;
                    }
                    pendingSpace.append(space((end - x) * PIXEL));
                } else {
                    int rgb = argb & 0xFFFFFF;
                    while (end < width && (grid[r][end] >>> 24) >= 128 && (grid[r][end] & 0xFFFFFF) == rgb) {
                        end++;
                    }
                    if (!pendingSpace.isEmpty()) {
                        runs.add(new Run(pendingSpace.toString(), -1));
                        pendingSpace.setLength(0);
                    }
                    StringBuilder sb = new StringBuilder((end - x) * 2);
                    for (int i = x; i < end; i++) {
                        sb.append(glyph).append(space(-1));
                    }
                    runs.add(new Run(sb.toString(), rgb));
                }
                x = end;
            }
            if (r < rows - 1) {
                pendingSpace.append(space(-rowAdvance));
            }
        }
        if (!pendingSpace.isEmpty()) {
            runs.add(new Run(pendingSpace.toString(), -1));
        }
        return merge(runs);
    }

    /** Coalesces adjacent spacing runs, and spacing runs into nothing when they cancel out. */
    private static List<Run> merge(List<Run> in) {
        List<Run> out = new ArrayList<>();
        for (Run r : in) {
            if (!out.isEmpty() && r.rgb() == -1 && out.getLast().rgb() == -1) {
                Run last = out.removeLast();
                out.add(new Run(last.text() + r.text(), -1));
            } else {
                out.add(r);
            }
        }
        return out;
    }

    /** Net horizontal advance of a run string in pixels (for layout and tests). */
    public static int advance(String text) {
        int total = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= ROW_BASE && c < ROW_BASE + MAX_ROWS) {
                total += PIXEL + 1;
            } else if (c > NEG_BASE && c <= NEG_BASE + 7) {
                total -= 1 << (c - NEG_BASE - 1);
            } else if (c > POS_BASE && c <= POS_BASE + 7) {
                total += 1 << (c - POS_BASE - 1);
            }
        }
        return total;
    }
}
