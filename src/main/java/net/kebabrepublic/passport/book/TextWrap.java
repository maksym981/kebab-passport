package net.kebabrepublic.passport.book;

import java.util.ArrayList;
import java.util.List;

/** Word wrapping by pixel width, splitting overlong words. */
public final class TextWrap {

    private TextWrap() {
    }

    public static List<String> wrap(String text, int maxWidth, boolean bold) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            wrapParagraph(paragraph, maxWidth, bold, lines);
        }
        return lines;
    }

    private static void wrapParagraph(String text, int maxWidth, boolean bold, List<String> out) {
        String[] words = text.split(" ");
        StringBuilder line = new StringBuilder();
        int lineWidth = 0;
        int spaceW = FontWidths.width(' ', bold);
        for (String word : words) {
            int w = FontWidths.width(word, bold);
            if (w > maxWidth) {
                // Hard-split a word that can never fit.
                if (!line.isEmpty()) {
                    out.add(line.toString());
                    line.setLength(0);
                    lineWidth = 0;
                }
                StringBuilder part = new StringBuilder();
                int pw = 0;
                for (int i = 0; i < word.length(); i++) {
                    int cw = FontWidths.width(word.charAt(i), bold);
                    if (pw + cw > maxWidth && !part.isEmpty()) {
                        out.add(part.toString());
                        part.setLength(0);
                        pw = 0;
                    }
                    part.append(word.charAt(i));
                    pw += cw;
                }
                line.append(part);
                lineWidth = pw;
                continue;
            }
            int needed = line.isEmpty() ? w : lineWidth + spaceW + w;
            if (needed > maxWidth) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
                lineWidth = w;
            } else {
                if (!line.isEmpty()) {
                    line.append(' ');
                }
                line.append(word);
                lineWidth = needed;
            }
        }
        out.add(line.toString());
    }
}
