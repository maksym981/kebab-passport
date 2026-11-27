package net.kebabrepublic.passport.book;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kebabrepublic.passport.photo.PixelGlyphs;

import java.util.ArrayList;
import java.util.List;

/**
 * Lays out book pages line by line. We wrap everything ourselves using known glyph widths, so
 * the client never re-wraps and no page ever has more than {@link FontWidths#PAGE_LINES} lines.
 * Blocks that must stay together use {@link #keep(int)}.
 */
public final class PageBuilder {

    public static final Key FONT = Key.key("kebab", "passport");
    /** Safety margin under the real page width. */
    public static final int WIDTH = FontWidths.PAGE_WIDTH - 2;

    private final List<Component> pages = new ArrayList<>();
    private List<Component> lines = new ArrayList<>();
    /** Lines (from the top of the current page) that start with an indent, e.g. beside a photo. */
    private int indentLines;
    private int indentPx;

    public int remaining() {
        return FontWidths.PAGE_LINES - lines.size();
    }

    public boolean pageEmpty() {
        return lines.isEmpty();
    }

    /** Starts a new page if fewer than {@code n} lines are left. */
    public void keep(int n) {
        if (remaining() < Math.min(n, FontWidths.PAGE_LINES)) {
            newPage();
        }
    }

    public void newPage() {
        if (!lines.isEmpty()) {
            pages.add(Component.join(JoinConfiguration.newlines(), lines));
        }
        lines = new ArrayList<>();
        indentLines = 0;
        indentPx = 0;
    }

    /** Indents the next {@code count} lines of this page by {@code px} (text beside an image). */
    public void indent(int count, int px) {
        indentLines = lines.size() + count;
        indentPx = px;
    }

    private int currentIndent() {
        return lines.size() < indentLines ? indentPx : 0;
    }

    /** Adds a raw line; the caller guarantees it fits. */
    public void raw(Component line) {
        if (remaining() <= 0) {
            newPage();
        }
        int ind = currentIndent();
        lines.add(ind > 0 ? Component.text().append(space(ind)).append(line).build() : line);
    }

    public void blank() {
        raw(Component.empty());
    }

    /** Adds wrapped text; each produced line respects the indent of the line it lands on. */
    public void text(String text, Style style) {
        boolean bold = style.hasDecoration(TextDecoration.BOLD);
        for (String paragraph : text.split("\n", -1)) {
            String rest = paragraph.replaceAll("\\s+", " ").strip();
            do {
                if (remaining() <= 0) {
                    newPage();
                }
                int avail = WIDTH - currentIndent();
                List<String> wrapped = TextWrap.wrap(rest, avail, bold);
                String first = wrapped.getFirst();
                raw(Component.text(first, style));
                rest = rest.substring(Math.min(rest.length(), first.length())).stripLeading();
            } while (!rest.isEmpty());
        }
    }

    /** Lines {@code text} would take at full width. */
    public static int measure(String text, boolean bold) {
        return TextWrap.wrap(text, WIDTH, bold).size();
    }

    /** Centred single line (falls back to wrapping if too wide). */
    public void centered(String text, Style style) {
        boolean bold = style.hasDecoration(TextDecoration.BOLD);
        int w = FontWidths.width(text, bold);
        if (w > WIDTH) {
            text(text, style);
            return;
        }
        int pad = (FontWidths.PAGE_WIDTH - w) / 2;
        raw(Component.text().append(space(pad)).append(Component.text(text, style)).build());
    }

    /** Centred resource-pack glyph of a known width. */
    public void centeredGlyph(char glyph, int width, int color) {
        int pad = Math.max(0, (FontWidths.PAGE_WIDTH - width) / 2);
        raw(Component.text().append(space(pad)).append(glyph(glyph, color)).build());
    }

    public static Component glyph(char glyph, int color) {
        return Component.text(String.valueOf(glyph),
                Style.style().font(FONT).color(net.kyori.adventure.text.format.TextColor.color(color)).build());
    }

    /** Exact horizontal spacing using the pack's space glyphs. */
    public static Component space(int px) {
        return Component.text(PixelGlyphs.space(px), Style.style().font(FONT).build());
    }

    public List<Component> build() {
        newPage();
        return List.copyOf(pages);
    }

    public int pageCount() {
        return pages.size() + (lines.isEmpty() ? 0 : 1);
    }
}
