package net.kebabrepublic.passport.book;

import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkStatus;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.Passport;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.model.PassportState;
import net.kebabrepublic.passport.photo.PixelGlyphs;
import net.kebabrepublic.passport.util.Dates;
import net.kebabrepublic.passport.util.PassportNumbers;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Renders a passport as a written book shown with {@code openBook}; no item is ever given.
 * Every label is bilingual. Glyphs for the photo, coat of arms, stamp and frame come from the
 * resource pack font {@code kebab:passport} (see resourcepack/assets/kebab/font/passport.json).
 */
public final class PassportBook {

    // Resource pack glyphs.
    public static final char COAT_OF_ARMS = '';
    public static final char STAMP = '';
    public static final char DIVIDER = '';
    public static final char FRAME_TOP = '';
    public static final char FRAME_BOTTOM = '';
    public static final int COAT_SIZE = 32;
    public static final int STAMP_SIZE = 32;
    public static final int DIVIDER_WIDTH = 100;
    public static final int FRAME_WIDTH = 104;

    private static final int WHITE = 0xFFFFFF;
    private static final Style LABEL = Style.style(TextColor.color(0x6B5B4B));
    private static final Style VALUE = Style.style(TextColor.color(0x1E1E1E));
    private static final Style VALUE_BOLD = VALUE.decoration(TextDecoration.BOLD, true);
    private static final Style TITLE = Style.style(TextColor.color(0x7A1F1F), TextDecoration.BOLD);
    private static final Style SUBTITLE = Style.style(TextColor.color(0x7A1F1F));
    private static final Style MUTED = Style.style(TextColor.color(0x8A8A8A));

    /** Optional staff-only information for the last page. */
    public record StaffInfo(List<AuditEntry> recentChanges) {
    }

    private PassportBook() {
    }

    public static Book render(PassportRecord rec, int[][] photo, PluginConfig cfg, StaffInfo staff) {
        Passport p = rec.passport();
        Instant now = Instant.now();
        PassportState state = p.state(now);
        PageBuilder b = new PageBuilder();

        cover(b, p, cfg);
        b.newPage();
        mainData(b, p, photo, cfg);
        b.newPage();
        issuance(b, p, state);
        b.newPage();
        marks(b, rec, cfg, now);
        if (staff != null) {
            b.newPage();
            staffPage(b, p, staff);
        }
        return Book.book(Component.text("Паспорт / Passport"), Component.text(cfg.republicRu), b.build());
    }

    // ------------------------------------------------------------------ page 1

    private static void cover(PageBuilder b, Passport p, PluginConfig cfg) {
        b.centeredGlyph(FRAME_TOP, FRAME_WIDTH, WHITE);
        b.centeredGlyph(COAT_OF_ARMS, COAT_SIZE, WHITE);
        b.blank();
        b.blank();
        b.blank();
        for (String part : cfg.republicRu.toUpperCase().split(" ")) {
            b.centered(part, TITLE);
        }
        b.centered(cfg.republicEn.toUpperCase(), SUBTITLE);
        b.blank();
        b.centered("ПАСПОРТ", TITLE);
        b.centered("PASSPORT", SUBTITLE);
        b.blank();
        b.centered("№ " + PassportNumbers.format(p.number()), VALUE_BOLD);
        if (b.remaining() >= 1) {
            b.centeredGlyph(FRAME_BOTTOM, FRAME_WIDTH, WHITE);
        }
    }

    // ------------------------------------------------------------------ page 2

    /** Photo size in book pixels and how many text lines it spans. */
    private static final int PHOTO_GAP = 4;

    private static void mainData(PageBuilder b, Passport p, int[][] photo, PluginConfig cfg) {
        int photoWidth = photo[0].length * PixelGlyphs.PIXEL;
        int photoHeight = photo.length * PixelGlyphs.PIXEL;
        int besideLines = (int) Math.ceil(photoHeight / 9.0);
        int indent = photoWidth + PHOTO_GAP;

        // First line carries the photo; the pen ends at its right edge.
        TextComponent.Builder first = Component.text();
        for (PixelGlyphs.Run run : PixelGlyphs.encode(photo)) {
            Style s = run.rgb() < 0 ? Style.style().font(PageBuilder.FONT).build()
                    : Style.style().font(PageBuilder.FONT).color(TextColor.color(run.rgb())).build();
            first.append(Component.text(run.text(), s));
        }
        first.append(PageBuilder.space(PHOTO_GAP));
        first.append(Component.text("Имя / Name", LABEL));
        b.raw(first.build());
        b.indent(besideLines - 1, indent);
        b.text(p.ownerName(), VALUE_BOLD);
        label(b, "Пол / Sex");
        b.text(cfg.genderLabel(p.gender()), VALUE);
        // Keep the area beside the photo free of full-width text.
        while (b.remaining() > FontWidths.PAGE_LINES - besideLines) {
            b.blank();
        }

        field(b, "Дата рождения / Date of birth", Dates.format(p.birthDate()));
        String city = cfg.territoryLabel(p.city());
        if (cfg.city(p.city()).map(PluginConfig.Territory::capital).orElse(false)) {
            city += " (столица / capital)";
        }
        field(b, "Место жительства / Residence", city);
        field(b, "На сервере с / On server since", Dates.format(p.firstDay()));
    }

    // ------------------------------------------------------------------ page 3

    private static void issuance(PageBuilder b, Passport p, PassportState state) {
        field(b, "Дата выдачи / Date of issue", Dates.format(p.issuedAt()));
        field(b, "Действителен до / Valid until", Dates.format(p.expiresAt()));
        field(b, "Кем выдан / Issued by", p.issuedByName());
        String status;
        int color;
        int stampColor;
        switch (state) {
            case VALID -> {
                status = "ДЕЙСТВИТЕЛЕН / VALID";
                color = 0x1E7A2E;
                stampColor = WHITE;
            }
            case EXPIRED -> {
                status = "ПРОСРОЧЕН / EXPIRED";
                color = 0xB36B00;
                stampColor = 0x9A9A9A;
            }
            default -> {
                status = "АННУЛИРОВАН / REVOKED";
                color = 0xA01010;
                stampColor = 0xFF6060;
            }
        }
        Style statusStyle = Style.style(TextColor.color(color), TextDecoration.BOLD);
        b.keep(1 + PageBuilder.measure(status, true));
        label(b, "Статус / Status");
        b.text(status, statusStyle);
        if (state == PassportState.REVOKED) {
            if (p.revokedReason() != null && !p.revokedReason().isBlank()) {
                field(b, "Причина / Reason", p.revokedReason());
            }
            if (p.revokedAt() != null) {
                field(b, "Дата / Date", Dates.format(p.revokedAt()));
            }
        }
        // Stamp in the lower right corner, 4 lines tall.
        b.keep(4);
        b.raw(Component.text().append(PageBuilder.space(FontWidths.PAGE_WIDTH - STAMP_SIZE - 4))
                .append(PageBuilder.glyph(STAMP, stampColor)).build());
    }

    // ------------------------------------------------------------------ pages 4+

    private static String typeLabel(MarkType t) {
        return switch (t) {
            case RESIDENCE -> "Прописка / Residence";
            case POSITION -> "Должность / Position";
            case PERMIT -> "Пропуск / Permit";
            case LICENSE -> "Лицензия / License";
            case BAN -> "Запрет въезда / Entry ban";
        };
    }

    private static void marks(PageBuilder b, PassportRecord rec, PluginConfig cfg, Instant now) {
        b.centered("ОТМЕТКИ", TITLE);
        b.centered("MARKS", SUBTITLE);
        List<Mark> sorted = new ArrayList<>(rec.marks());
        // Active first, then history, newest first within each group.
        sorted.sort(Comparator.comparing((Mark m) -> !m.isActive(now)).thenComparing(Mark::id, Comparator.reverseOrder()));
        if (sorted.isEmpty()) {
            b.text("Нет отметок / No marks", MUTED);
            return;
        }
        boolean first = true;
        for (Mark m : sorted) {
            List<Object[]> block = markLines(m, cfg, now);
            int height = 0;
            for (Object[] line : block) {
                height += PageBuilder.measure((String) line[0], ((Style) line[1]).hasDecoration(TextDecoration.BOLD));
            }
            if (!first) {
                height += 1;
            }
            if (height > b.remaining()) {
                b.newPage();
                first = true;
            }
            if (!first) {
                b.centeredGlyph(DIVIDER, DIVIDER_WIDTH, WHITE);
            }
            for (Object[] line : block) {
                b.text((String) line[0], (Style) line[1]);
            }
            first = false;
        }
    }

    private static List<Object[]> markLines(Mark m, PluginConfig cfg, Instant now) {
        boolean active = m.isActive(now);
        Style head = active ? VALUE_BOLD : MUTED.decoration(TextDecoration.BOLD, true);
        Style body = active ? VALUE : MUTED;
        List<Object[]> out = new ArrayList<>();
        out.add(new Object[]{"#" + m.id() + " " + typeLabel(m.type()), head});
        if (m.type().targetsTerritory()) {
            out.add(new Object[]{cfg.territoryLabel(m.target()), body});
        }
        if (m.text() != null && !m.text().isBlank()) {
            out.add(new Object[]{m.text(), body});
        }
        out.add(new Object[]{Dates.format(m.issuedAt()) + ", " + m.issuerName(), body});
        if (m.expiresAt() != null) {
            out.add(new Object[]{"До / Until: " + Dates.format(m.expiresAt()), body});
        }
        if (!active) {
            String status;
            if (m.status() == MarkStatus.REMOVED) {
                status = "Снята / Removed";
            } else if (m.status() == MarkStatus.REPLACED) {
                status = "Заменена / Replaced";
            } else {
                status = "Истекла / Expired";
            }
            out.add(new Object[]{status, Style.style(TextColor.color(0xA01010))});
        }
        return out;
    }

    // ------------------------------------------------------------------ staff page

    private static void staffPage(PageBuilder b, Passport p, StaffInfo staff) {
        b.centered("СЛУЖЕБНОЕ", TITLE);
        b.centered("STAFF ONLY", SUBTITLE);
        b.text("ID: " + p.id() + "  " + PassportNumbers.format(p.number()), VALUE);
        b.text(p.owner().toString(), MUTED);
        label(b, "Последние изменения / Recent changes");
        if (staff.recentChanges().isEmpty()) {
            b.text("—", MUTED);
        }
        for (AuditEntry e : staff.recentChanges()) {
            if (b.remaining() < 3) {
                break;
            }
            b.text(Dates.format(Instant.ofEpochMilli(e.time())) + " " + e.action().toLowerCase().replace('_', ' ')
                    + " (" + e.actorName() + ")", VALUE);
        }
        b.keep(1);
        Component link = Component.text("[Журнал / Log]", Style.style(TextColor.color(0x1F4FA0), TextDecoration.UNDERLINED))
                .clickEvent(ClickEvent.runCommand("/pass log " + p.ownerName()))
                .hoverEvent(HoverEvent.showText(Component.text("/pass log " + p.ownerName())));
        b.raw(link);
    }

    // ------------------------------------------------------------------ helpers

    private static void label(PageBuilder b, String text) {
        b.text(text, LABEL);
    }

    /** A label + value block kept on one page. */
    private static void field(PageBuilder b, String label, String value) {
        b.keep(PageBuilder.measure(label, false) + PageBuilder.measure(value, false));
        b.text(label, LABEL);
        b.text(value, VALUE);
    }
}
