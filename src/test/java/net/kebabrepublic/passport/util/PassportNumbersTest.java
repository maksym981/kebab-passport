package net.kebabrepublic.passport.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PassportNumbersTest {

    @Test
    void formatsWithPrefixAndPadding() {
        PassportNumbers.configure("ПС-", 6);
        assertEquals("ПС-000001", PassportNumbers.format(1));
        assertEquals("ПС-123456", PassportNumbers.format(123456));
        assertEquals("ПС-1234567", PassportNumbers.format(1234567));
    }

    @Test
    void parsesSeveralSpellings() {
        PassportNumbers.configure("ПС-", 6);
        assertEquals(42, PassportNumbers.parse("ПС-000042").orElseThrow());
        assertEquals(42, PassportNumbers.parse("пс-000042").orElseThrow());
        assertEquals(42, PassportNumbers.parse("PS-42").orElseThrow());
        assertEquals(42, PassportNumbers.parse("42").orElseThrow());
        assertTrue(PassportNumbers.parse("ПС-").isEmpty());
        assertTrue(PassportNumbers.parse("Steve").isEmpty());
        assertTrue(PassportNumbers.parse("0").isEmpty());
    }
}
