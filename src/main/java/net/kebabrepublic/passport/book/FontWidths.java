package net.kebabrepublic.passport.book;

/**
 * Advance widths of the vanilla default font, in GUI pixels, including the 1px gap. Used to wrap
 * book text ourselves so every line and page is known in advance. Values for Cyrillic are
 * slightly conservative so our wrapping always happens before the client's.
 */
public final class FontWidths {

    /** Width of a written book page's text area. */
    public static final int PAGE_WIDTH = 114;
    /** Lines visible on a written book page. */
    public static final int PAGE_LINES = 14;

    private static final int[] ASCII = new int[128];

    static {
        java.util.Arrays.fill(ASCII, 6);
        ASCII[' '] = 4;
        ASCII['!'] = 2;
        ASCII['"'] = 4;
        ASCII['\''] = 2;
        ASCII['('] = 4;
        ASCII[')'] = 4;
        ASCII['*'] = 4;
        ASCII[','] = 2;
        ASCII['.'] = 2;
        ASCII[':'] = 2;
        ASCII[';'] = 2;
        ASCII['<'] = 5;
        ASCII['>'] = 5;
        ASCII['@'] = 7;
        ASCII['I'] = 4;
        ASCII['['] = 4;
        ASCII[']'] = 4;
        ASCII['`'] = 3;
        ASCII['f'] = 5;
        ASCII['i'] = 2;
        ASCII['k'] = 5;
        ASCII['l'] = 3;
        ASCII['t'] = 4;
        ASCII['{'] = 4;
        ASCII['|'] = 2;
        ASCII['}'] = 4;
        ASCII['~'] = 7;
    }

    private FontWidths() {
    }

    public static int width(char c, boolean bold) {
        int w;
        if (c < 128) {
            w = ASCII[c];
        } else if (c >= 'Ѐ' && c <= 'ӿ') {
            w = switch (c) {
                case 'Ж', 'Ш', 'Щ', 'Ы', 'Ю', 'Ф', 'ж', 'ш', 'щ', 'ы', 'ю', 'ф', 'М', 'м' -> 7;
                default -> 6;
            };
        } else if (c == '—' || c == '№') {
            w = 9;
        } else if (c == '·' || c == '•') {
            w = 3;
        } else if (c >= '' && c <= '') {
            w = 0; // private-use glyphs are measured by their own layout code
        } else {
            w = 8;
        }
        return w == 0 ? 0 : w + (bold ? 1 : 0);
    }

    public static int width(String s, boolean bold) {
        int total = 0;
        for (int i = 0; i < s.length(); i++) {
            total += width(s.charAt(i), bold);
        }
        return total;
    }
}
