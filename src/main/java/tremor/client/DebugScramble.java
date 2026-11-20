package tremor.client;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import tremor.client.awakening.ClientAwakening;
import tremor.depth.Depth;
import tremor.hollow.HollowDimension;
import tremor.wasteland.Wasteland;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The debug screen (F3) cannot tell where the player is in the hollow, in the trial's places (the wasteland with its
 * ending, the Depth: nor which run's region of them, {@code tremor.depth.TrialSlots}), nor while an Awakening has them
 * (the user's wish: where am I is part of the fear): the coordinates and what gives the place away are drawn
 * obfuscated, ever changing characters ({@link ChatFormatting#OBFUSCATED}, as vanilla draws it).
 * <p>
 * Now and then, rarely enough to be doubted (the owner, 2026-11-20), something readable resolves out of one scrambled
 * value and comes apart again, as a picture is drawn out of noise ({@link #resolve}): a word, a pattern, a face
 * ({@link #GLIMPSES}). Never two at once, never the same one twice running, nothing that tells direction, distance or
 * time.
 */
public final class DebugScramble {
    /** Lines (without their formatting) whose value is scrambled. */
    private static final String[] LABELS = {"XYZ:", "Block:", "Chunk:", "Facing:", "Biome:", "Targeted Block:",
            "Targeted Fluid:"};
    /** The lines a glimpse with no line of its own may take. */
    private static final String[] ANY = {"XYZ:", "Block:", "Chunk:", "Biome:"};

    /**
     * What may show through the noise, the owner's list (add lines here): the line it takes ({@code null}: one of
     * {@link #ANY} at random) and what it shows: a lang key ({@code tremor.glimpse.*}, EN and RU), {@code @name} (the
     * player's own name), or plain characters drawn as they are.
     */
    static final String[][] GLIMPSES = {
            {"XYZ:", "@name"},
            {null, "tremor.glimpse.quiet"},
            {null, "tremor.glimpse.deeper"},
            {null, "tremor.glimpse.hear"},
            {"XYZ:", "tremor.glimpse.here"},
            {"Facing:", "tremor.glimpse.down"},
            {"XYZ:", "0.000 / 0.00000 / 0.000"},
            {null, "~^~^~^~^~^~^~^~"},
            {null, "VVVVVVVVVVVVVVVV"},
            {null, "__/\\___/\\_____/\\__"},
            {null, ":)"},
            {null, "o_o"},
            {null, "=)"},
    };
    /** Between glimpses (ms, while the screen is open); a glimpse forming, standing and coming apart (ms). */
    static final long LEAST_GAP = 15_000, MOST_GAP = 40_000, FORM = 1000, HOLD = 400, DISSOLVE = 1000,
            SHOWN = FORM + HOLD + DISSOLVE;
    /** The glyphs a position flickers through, by their width in the font (so the line never shifts sideways). */
    private static java.util.Map<Integer, char[]> byWidth;

    private static long nextAt = -1, until, since;
    private static int seed;
    private static int shown = -1, last = -1;
    private static String line;

    private DebugScramble() {
    }

    public static void onDebugText(net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent.DebugText event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(HollowDimension.is(mc.level) || Wasteland.is(mc.level) || Depth.is(mc.level)
                || ClientAwakening.isTarget())) {
            return;
        }
        long now = Util.getMillis();
        if (shown >= 0 && now >= until) {
            shown = -1;
            nextAt = now + ThreadLocalRandom.current().nextLong(LEAST_GAP, MOST_GAP);
        } else if (nextAt < 0) {
            nextAt = now + ThreadLocalRandom.current().nextLong(LEAST_GAP, MOST_GAP);
        } else if (shown < 0 && now >= nextAt) {
            int n = ThreadLocalRandom.current().nextInt(GLIMPSES.length - 1);
            show(n >= last ? n + 1 : n, now); // never the same twice running
        }
        scramble(event.getLeft());
        scramble(event.getRight());
    }

    private static void show(int n, long now) {
        shown = last = n;
        since = now;
        seed = ThreadLocalRandom.current().nextInt();
        until = now + SHOWN;
        line = GLIMPSES[n][0] != null ? GLIMPSES[n][0] : ANY[ThreadLocalRandom.current().nextInt(ANY.length)];
        tremor.Tremor.LOGGER.info("debug screen: glimpse {} ({}) on {}", n, GLIMPSES[n][1], line);
    }

    /** For a still: glimpse {@code n} now (the autotest's {@code probe glimpse-<n>}), for {@code ms}. */
    public static void force(int n, long ms) {
        show(n, Util.getMillis());
        until = Util.getMillis() + Math.max(ms, SHOWN);
    }

    private static String text(int n) {
        String what = GLIMPSES[n][1];
        Minecraft mc = Minecraft.getInstance();
        return what.equals("@name") ? (mc.player != null ? mc.player.getGameProfile().getName() : "")
                : what.startsWith("tremor.") ? I18n.get(what) : what;
    }

    /**
     * The value while {@code word} resolves in it, {@code t} ms into a glimpse lasting {@code length}: each position
     * settles on its true character at a moment of its own (in a random order over {@link #FORM}), its glyph flickering
     * slower as that moment nears, a few settling on a wrong one first; it stands a while, one or two positions still
     * trembling; then each comes loose at a moment of its own over {@link #DISSOLVE}, flickering faster and faster. The
     * rest of the value stays vanilla's noise. Each flickering glyph is as wide as its true one.
     */
    static String resolve(String word, String value, long t, long length) {
        double form = ease(t / (double) FORM), loose = ease((t - (length - DISSOLVE)) / (double) DISSOLVE);
        StringBuilder out = new StringBuilder(ChatFormatting.RESET.toString());
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            double settle = unit(i, 1), leave = unit(i, 2);
            // How far from settled (0 settled, 1 pure noise), and how long each glyph stays (ms) by that.
            double far = loose > leave ? Math.min(1, (loose - leave) * 4) : form >= settle ? 0 : Math.min(1, (settle - form) * 3);
            boolean wrong = unit(i, 3) < 0.2 && form < settle && settle - form < 0.12 && loose <= leave;
            boolean tremble = far == 0 && (i == (seed & 0xff) % word.length() || i == (seed >>> 8 & 0xff) % word.length())
                    && unit(i, (int) (t / 90) + 7) < 0.35;
            if (far == 0 && !tremble) {
                out.append(c);
                continue;
            }
            long stay = wrong ? 1_000_000 : tremble ? 90 : (long) (30 + 220 * (1 - far));
            out.append(glyph(c, i, (int) (t / stay) + (wrong ? 5 : 0)));
        }
        if (value.length() > word.length()) {
            out.append(ChatFormatting.OBFUSCATED).append(value.substring(word.length()));
        }
        return out.toString();
    }

    private static double ease(double x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    /** A number in [0, 1) fixed for this glimpse, position and salt. */
    private static double unit(int i, int salt) {
        long h = (seed * 0x9E3779B97F4A7C15L) ^ (i * 0xC2B2AE3D27D4EB4FL) ^ (salt * 0x165667B19E3779F9L);
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (h >>> 11) / (double) (1L << 53);
    }

    /** A glyph other than {@code c} and as wide, the {@code k}-th for position {@code i}. */
    private static char glyph(char c, int i, int k) {
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        if (byWidth == null) {
            java.util.Map<Integer, StringBuilder> pools = new java.util.HashMap<>();
            String from = "!\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[]^_`abcdefghijklmnopqrstuvwxyz{|}~"
                    + "АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдежзийклмнопрстуфхцчшщъыьэюя";
            for (char g : from.toCharArray()) {
                pools.computeIfAbsent(font.width(String.valueOf(g)), w -> new StringBuilder()).append(g);
            }
            java.util.Map<Integer, char[]> ready = new java.util.HashMap<>();
            pools.forEach((w, b) -> ready.put(w, b.toString().toCharArray()));
            byWidth = ready;
        }
        char[] pool = byWidth.get(font.width(String.valueOf(c)));
        if (pool == null || pool.length < 2) {
            return c;
        }
        char g = pool[(int) (unit(i, k * 31 + 11) * pool.length)];
        return g == c ? pool[(java.util.Arrays.binarySearch(pool, c) + 1 + pool.length) % pool.length] : g;
    }

    private static void scramble(List<String> lines) {
        String hollow = HollowDimension.KEY.location().toString(), wasteland = Wasteland.KEY.location().toString(),
                depth = Depth.KEY.location().toString();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String plain = line == null ? null : ChatFormatting.stripFormatting(line);
            if (plain == null) {
                continue;
            }
            // The trial's dimension line only (its blocks' names start the same).
            if (plain.contains(hollow) || plain.startsWith(wasteland + " ") || plain.startsWith(depth + " ")) {
                lines.set(i, ChatFormatting.OBFUSCATED + plain);
                continue;
            }
            for (String label : LABELS) {
                if (plain.startsWith(label)) {
                    String value = plain.substring(label.length()).trim();
                    lines.set(i, label + " " + (shown >= 0 && label.equals(DebugScramble.line)
                            ? resolve(text(shown), value, Util.getMillis() - since, until - since)
                            : ChatFormatting.OBFUSCATED + value));
                    break;
                }
            }
        }
    }
}
