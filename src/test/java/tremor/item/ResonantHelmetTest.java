package tremor.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * Any helmet made resonant: the mark the code reads is the one the recipe shows and the advancement asks for (a word
 * changed in one of the three breaks it without an error), the recipe takes any helmet and asks what the old one did, and
 * the lenses laid over any helmet are the old one's. What needs the game itself, that a helmet keeps all it had and that a
 * resonant one is not taken again, is in autotest/resonant-helmet.txt.
 */
class ResonantHelmetTest {
    private static final Path MAIN = Paths.get(System.getProperty("user.dir")).resolve("src/main");
    private static final Path DATA = MAIN.resolve("resources/data/tremor"), TEXTURES = MAIN.resolve("resources/assets/tremor/textures");

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private static String mark() throws IOException {
        Matcher made = Pattern.compile("MADE = \"([a-z_]+)\"").matcher(read(MAIN.resolve("java/tremor/item/ResonantHelmetItem.java")));
        assertTrue(made.find(), "no mark in the code");
        return made.group(1);
    }

    @Test
    void theRecipeTakesAnyHelmetAndShowsTheMark() throws IOException {
        String json = read(DATA.resolve("recipes/resonant_helmet.json"));
        List<String> laid = Pattern.compile("\"(?:tag|item)\"\\s*:\\s*\"([^\"]+)\"").matcher(json.substring(0, json.indexOf("\"result\""))).results().map(m -> m.group(1)).sorted().toList();
        assertEquals(List.of("forge:armors/helmets", "minecraft:amethyst_shard", "minecraft:amethyst_shard",
                "tremor:tremor_shard", "tremor:tremor_shard"), laid);
        assertTrue(json.contains("\"tag\": \"forge:armors/helmets\""), "any helmet, not one");
        assertTrue(json.contains("\"" + mark() + "\": true"), "what the recipe shows is not marked as the code reads it");
        String type = Pattern.compile("\"type\"\\s*:\\s*\"tremor:([a-z_]+)\"").matcher(json).results().map(MatchResult::group).findFirst().orElse("");
        String registered = read(MAIN.resolve("java/tremor/item/TremorItems.java"));
        assertTrue(type.contains("shapeless_resonant") && registered.contains("\"shapeless_resonant\""), "its serializer is not registered");
    }

    @Test
    void theAdvancementComesForTheOldOneOrTheMark() throws IOException {
        String json = read(DATA.resolve("advancements/resonant_helmet.json"));
        assertTrue(json.contains("\"tremor:resonant_helmet\""), "the old one");
        assertTrue(json.contains("\"nbt\": \"{" + mark() + ":1b}\""), "any made so");
        assertTrue(Pattern.compile("\"requirements\"\\s*:\\s*\\[\\s*\\[\\s*\"has_helmet\"\\s*,\\s*\"made_helmet\"\\s*]\\s*]").matcher(json).find(),
                "either is enough");
    }

    @Test
    void theLensesOverAnyHelmetAreTheOldOnes() throws IOException {
        assertEquals(24, same("item/resonant_overlay.png", "item/resonant_helmet.png"));
        assertEquals(8, same("models/armor/resonant_layer_1.png", "models/armor/resonant_helmet_layer_1.png"));
    }

    /** How many pixels {@code over} has, each the very one of {@code old}. */
    private static int same(String over, String old) throws IOException {
        BufferedImage a = ImageIO.read(TEXTURES.resolve(over).toFile()), b = ImageIO.read(TEXTURES.resolve(old).toFile());
        int pixels = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) >>> 24 != 0) {
                    assertEquals(b.getRGB(x, y), a.getRGB(x, y), over + " at " + x + ", " + y);
                    pixels++;
                }
            }
        }
        return pixels;
    }
}
