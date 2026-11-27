package net.kebabrepublic.passport.book;

import net.kebabrepublic.passport.audit.AuditEntry;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkStatus;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.Passport;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.photo.BustRenderer;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PassportBookTest {

    private static PluginConfig config() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        return new PluginConfig(yaml, Logger.getLogger("test"));
    }

    private static PassportRecord record(String name, int marks, boolean revoked) {
        Instant now = Instant.now();
        UUID owner = UUID.randomUUID();
        Passport p = new Passport(7, 123, owner, name, LocalDate.of(2001, 2, 3), "female", LocalDate.of(2025, 1, 1),
                "mimozyr", now, null, "VeryLongClerkName_", now.plusSeconds(86400L * 90), revoked,
                revoked ? now : null, revoked ? "Clerk" : null,
                revoked ? "Нарушение правил республики, повторное, очень длинное описание причины" : null, now);
        List<Mark> list = new ArrayList<>();
        list.add(new Mark(1, 7, MarkType.RESIDENCE, "mimozyr", null, null, "Clerk", now, null, MarkStatus.ACTIVE, null, null, null));
        for (int i = 0; i < marks; i++) {
            MarkType t = MarkType.values()[1 + i % 4];
            String target = t.targetsTerritory() ? (i % 2 == 0 ? "lgbt" : "unknown_territory") : null;
            String text = t.targetsTerritory() ? null : "Главный архитектор правительственного квартала №" + i;
            list.add(new Mark(10 + i, 7, t, target, text, null, "Mayor" + i, now,
                    i % 3 == 0 ? now.plusSeconds(3600) : null, i % 5 == 0 ? MarkStatus.REMOVED : MarkStatus.ACTIVE,
                    null, null, null));
        }
        return new PassportRecord(p, list);
    }

    private static void assertFits(Book book) {
        for (Component page : book.pages()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(page);
            String[] lines = plain.split("\n", -1);
            assertTrue(lines.length <= FontWidths.PAGE_LINES, "too many lines: " + lines.length + "\n" + plain);
            for (String line : lines) {
                int w = FontWidths.width(line.replaceAll("[\\uE000-\\uF8FF]", ""), false);
                assertTrue(w <= FontWidths.PAGE_WIDTH, "line too wide (" + w + "): " + line);
            }
        }
    }

    @Test
    void basicPassportHasAllPages() {
        Book b = PassportBook.render(record("Steve", 0, false), BustRenderer.placeholder(), config(), null);
        assertEquals(4, b.pages().size());
        assertFits(b);
        String cover = PlainTextComponentSerializer.plainText().serialize(b.pages().getFirst());
        assertTrue(cover.contains("ПАСПОРТ"));
        assertTrue(cover.contains("PASSPORT"));
        assertTrue(cover.contains("000123"));
    }

    @Test
    void longNamesAndManyMarksStayWithinPageLimits() {
        Book b = PassportBook.render(record("ABCDEFGHIJKLMNOP", 40, true), BustRenderer.placeholder(), config(),
                new PassportBook.StaffInfo(List.of(
                        new AuditEntry(1, 0, "a", "Clerk", "s", "S", "PASSPORT_ISSUE", "", "", "", "", ""),
                        new AuditEntry(2, 0, "a", "Clerk", "s", "S", "MARK_ADD", "", "", "", "", ""))));
        assertTrue(b.pages().size() > 6, "marks should paginate, pages=" + b.pages().size());
        assertTrue(b.pages().size() <= 100);
        assertFits(b);
        String all = PlainTextComponentSerializer.plainText().serialize(Component.join(
                net.kyori.adventure.text.JoinConfiguration.newlines(), b.pages()));
        assertTrue(all.contains("АННУЛИРОВАН / REVOKED"));
        assertTrue(all.contains("#49"));
        assertTrue(all.contains("[Журнал / Log]"));
    }

    @Test
    void staffPageOnlyForStaff() {
        PassportRecord r = record("Alex", 1, false);
        int normal = PassportBook.render(r, BustRenderer.placeholder(), config(), null).pages().size();
        int staff = PassportBook.render(r, BustRenderer.placeholder(), config(),
                new PassportBook.StaffInfo(List.of())).pages().size();
        assertEquals(normal + 1, staff);
    }

    @Test
    void wrapNeverExceedsWidth() {
        for (String s : List.of("Место жительства / Residence", "Первый день на сервере / First day on the server",
                "Supercalifragilisticexpialidocious_ABCDEFGHIJ", "")) {
            for (String line : TextWrap.wrap(s, 78, true)) {
                assertTrue(FontWidths.width(line, true) <= 78, line);
            }
        }
    }
}
