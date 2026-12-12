package tremor.hearing;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code hearing.loudness} config list (SPEC 7.1): base loudness of vanilla game events as
 * {@code "namespace:event=loudness"} entries ({@code "event=loudness"} means the {@code minecraft} namespace).
 * No Minecraft classes, so it is unit-tested directly.
 */
public final class LoudnessTable {
    /** Highest loudness an entry may give. */
    public static final double MAX = 1000;

    /**
     * Doors, trapdoors and fence gates ({@code block_open}, {@code block_close}) louder than an arrow (the user). The
     * horn, the bell, the note block and the jukebox (the owner, 2026-12-10: «Рог, колокол, нотный блок, проигрыватель.
     * Она их слышит. Колокол в деревне приводит её в деревню. Проигрыватель работает как приманка, пока играет
     * пластинка»): a goat horn blown goes into the ground under whoever blows it, a bell rung ({@code tremor:bell}: the
     * game says only that a block changed), a note block's note and each second of a disc playing
     * ({@code jukebox_play}) into what they stand on. A lightning strike, the loudest sound
     * in the world (twice an explosion), into the ground it strikes ({@link Thunder}).
     */
    public static final List<String> DEFAULTS = List.of(
            "minecraft:step=3",
            "minecraft:hit_ground=8",
            "minecraft:block_destroy=9",
            "minecraft:block_place=6",
            "minecraft:projectile_land=10",
            "minecraft:explode=20",
            "minecraft:block_open=14",
            "minecraft:block_close=14",
            "minecraft:instrument_play=16",
            "tremor:bell=16",
            "minecraft:note_block_play=6",
            "minecraft:jukebox_play=12",
            "minecraft:lightning_strike=40");

    /** The bell's row ({@link #DEFAULTS}): not a game event of its own. */
    public static final String BELL = "tremor:bell";

    /**
     * The defaults of older versions: up to 1.2.3, and up to 2.1 (before the horn, the bell, the note block and the
     * jukebox). A config that still holds one of them untouched gets {@link #DEFAULTS}.
     */
    static final List<List<String>> OLD_DEFAULTS = List.of(
            List.of(
                    "minecraft:step=3",
                    "minecraft:hit_ground=8",
                    "minecraft:block_destroy=6",
                    "minecraft:block_place=4",
                    "minecraft:projectile_land=10",
                    "minecraft:explode=20"),
            List.of(
                    "minecraft:step=3",
                    "minecraft:hit_ground=8",
                    "minecraft:block_destroy=9",
                    "minecraft:block_place=6",
                    "minecraft:projectile_land=10",
                    "minecraft:explode=20",
                    "minecraft:block_open=14",
                    "minecraft:block_close=14"));

    /** Same character sets as a {@code ResourceLocation}. */
    private static final Pattern ENTRY =
            Pattern.compile("\\s*(?:([a-z0-9_.-]+):)?([a-z0-9_./-]+)\\s*=\\s*([0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)\\s*");

    private LoudnessTable() {
    }

    /** Whether {@code entries} are the defaults of an older version, never changed: they become {@link #DEFAULTS}. */
    public static boolean outdated(List<?> entries) {
        return OLD_DEFAULTS.contains(entries);
    }

    /** Config validator: a string entry with a valid id and a loudness in [0, {@value #MAX}]. */
    public static boolean isValid(Object entry) {
        return entry instanceof String s && parseEntry(s) != null;
    }

    /**
     * Event id ({@code namespace:path}) to loudness, in list order; invalid entries are skipped, a later entry for
     * the same event replaces an earlier one.
     */
    public static Map<String, Double> parse(List<?> entries) {
        Map<String, Double> table = new LinkedHashMap<>();
        for (Object entry : entries) {
            if (entry instanceof String s) {
                Map.Entry<String, Double> parsed = parseEntry(s);
                if (parsed != null) {
                    table.put(parsed.getKey(), parsed.getValue());
                }
            }
        }
        return table;
    }

    private static Map.Entry<String, Double> parseEntry(String entry) {
        Matcher m = ENTRY.matcher(entry);
        if (!m.matches()) {
            return null;
        }
        double value = Double.parseDouble(m.group(3));
        if (!(value <= MAX)) {
            return null;
        }
        String namespace = m.group(1) != null ? m.group(1) : "minecraft";
        return Map.entry(namespace + ":" + m.group(2), value);
    }
}
