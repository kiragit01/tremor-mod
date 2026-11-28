package tremor.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The mod's advancement tab (the hints) against what the game loads for it: one root, every parent in the tab, every
 * title and description in both languages, every trigger of the mod's one {@link TremorTriggers} registers (an unknown
 * one drops the advancement and leaves its children hanging), and every moment there used.
 */
class AdvancementsTest {
    private static final Path RESOURCES = Paths.get(System.getProperty("user.dir")).resolve("src/main/resources");
    private static final Pattern PARENT = Pattern.compile("\"parent\"\\s*:\\s*\"tremor:([a-z_]+)\"");
    private static final Pattern TRANSLATE = Pattern.compile("\"translate\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern TRIGGER = Pattern.compile("\"trigger\"\\s*:\\s*\"tremor:([a-z_]+)\"");
    private static final Pattern ICON = Pattern.compile("\"icon\"\\s*:\\s*\\{\\s*\"item\"\\s*:\\s*\"tremor:([a-z_]+)\"");
    private static final Pattern FRAME = Pattern.compile("\"frame\"\\s*:\\s*\"(task|goal|challenge)\"");
    private static final Pattern MOMENT = Pattern.compile("moment\\(\"([a-z_]+)\"\\)");

    /** The tab's advancements (the recipes' folder apart), by name. */
    private static Map<String, String> advancements() throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(RESOURCES.resolve("data/tremor/advancements"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                all.put(file.getFileName().toString().replace(".json", ""), Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        assertFalse(all.isEmpty(), "no advancements");
        return all;
    }

    @Test
    void oneTreeEveryTextInBothLanguages() throws IOException {
        Map<String, String> all = advancements();
        String en = Files.readString(RESOURCES.resolve("assets/tremor/lang/en_us.json"), StandardCharsets.UTF_8);
        String ru = Files.readString(RESOURCES.resolve("assets/tremor/lang/ru_ru.json"), StandardCharsets.UTF_8);
        List<String> roots = new ArrayList<>();
        for (Map.Entry<String, String> a : all.entrySet()) {
            String name = a.getKey(), json = a.getValue();
            Matcher parent = PARENT.matcher(json);
            if (parent.find()) {
                assertTrue(all.containsKey(parent.group(1)), name + ": its parent " + parent.group(1) + " is not in the tab");
            } else {
                roots.add(name);
                assertTrue(json.contains("\"background\""), name + ": a root needs the tab's background");
            }
            assertTrue(FRAME.matcher(json).find(), name + ": no frame of vanilla's");
            Matcher key = TRANSLATE.matcher(json);
            int keys = 0;
            for (; key.find(); keys++) {
                Pattern line = Pattern.compile("\"" + Pattern.quote(key.group(1)) + "\"\\s*:\\s*\"[^\"]+\"");
                assertTrue(line.matcher(en).find(), name + ": en_us lacks " + key.group(1));
                assertTrue(line.matcher(ru).find(), name + ": ru_ru lacks " + key.group(1));
            }
            assertEquals(2, keys, name + ": a title and a description");
            Matcher icon = ICON.matcher(json);
            if (icon.find()) {
                assertTrue(Files.exists(RESOURCES.resolve("assets/tremor/models/item/" + icon.group(1) + ".json")),
                        name + ": no item tremor:" + icon.group(1) + " for its icon");
            }
        }
        assertEquals(List.of("root"), roots, "one root, the tab's");
    }

    @Test
    void everyTriggerRegisteredEveryMomentUsed() throws IOException {
        String source = Files.readString(Paths.get(System.getProperty("user.dir"))
                .resolve("src/main/java/tremor/advancement/TremorTriggers.java"), StandardCharsets.UTF_8);
        Set<String> registered = new HashSet<>();
        for (Matcher m = MOMENT.matcher(source); m.find(); ) {
            registered.add(m.group(1));
        }
        Set<String> used = new HashSet<>();
        for (Map.Entry<String, String> a : advancements().entrySet()) {
            for (Matcher m = TRIGGER.matcher(a.getValue()); m.find(); ) {
                assertTrue(registered.contains(m.group(1)), a.getKey() + ": tremor:" + m.group(1) + " is not registered");
                used.add(m.group(1));
            }
        }
        assertEquals(registered, used, "every moment opens an advancement");
    }
}
