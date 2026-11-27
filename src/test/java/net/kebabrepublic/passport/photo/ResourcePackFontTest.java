package net.kebabrepublic.passport.photo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Keeps the resource pack font in sync with the glyphs the plugin emits. */
class ResourcePackFontTest {

    private static final Path PACK = Path.of("resourcepack");

    private static JsonArray providers() throws Exception {
        String json = Files.readString(PACK.resolve("assets/kebab/font/passport.json"), StandardCharsets.UTF_8);
        return JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("providers");
    }

    @Test
    void pixelRowsAndSpacesMatchEncoder() throws Exception {
        Map<Character, Integer> ascents = new HashMap<>();
        Map<Character, Integer> advances = new HashMap<>();
        for (JsonElement el : providers()) {
            JsonObject p = el.getAsJsonObject();
            if (p.get("type").getAsString().equals("space")) {
                for (Map.Entry<String, JsonElement> e : p.getAsJsonObject("advances").entrySet()) {
                    advances.put(e.getKey().charAt(0), e.getValue().getAsInt());
                }
            } else if (p.get("file").getAsString().equals("kebab:font/pixel.png")) {
                assertEquals(16, p.get("height").getAsInt());
                char c = p.getAsJsonArray("chars").get(0).getAsString().charAt(0);
                ascents.put(c, p.get("ascent").getAsInt());
            }
        }
        for (int r = 0; r < PixelGlyphs.MAX_ROWS; r++) {
            Integer a = ascents.get((char) (PixelGlyphs.ROW_BASE + r));
            assertNotNull(a, "row glyph " + r);
            assertEquals(7 - r * PixelGlyphs.PIXEL, a);
        }
        for (int b = 0; b < 7; b++) {
            assertEquals(-(1 << b), advances.get((char) (PixelGlyphs.NEG_BASE + b + 1)));
            assertEquals(1 << b, advances.get((char) (PixelGlyphs.POS_BASE + b + 1)));
        }
    }

    @Test
    void artworkFilesExistWithDocumentedSizes() throws Exception {
        Path dir = PACK.resolve("assets/kebab/textures/font");
        assertSize(dir.resolve("coat_of_arms.png"), 32, 32);
        assertSize(dir.resolve("stamp.png"), 32, 32);
        assertSize(dir.resolve("divider.png"), 100, 5);
        assertSize(dir.resolve("frame_top.png"), 104, 7);
        assertSize(dir.resolve("frame_bottom.png"), 104, 7);
        BufferedImage pixel = ImageIO.read(dir.resolve("pixel.png").toFile());
        assertEquals(1, pixel.getWidth());
        assertTrue((pixel.getRGB(0, 0) >>> 24) == 255);
    }

    private static void assertSize(Path file, int w, int h) throws Exception {
        BufferedImage img = ImageIO.read(file.toFile());
        assertNotNull(img, file.toString());
        assertEquals(w, img.getWidth(), file + " width");
        assertEquals(h, img.getHeight(), file + " height");
    }
}
