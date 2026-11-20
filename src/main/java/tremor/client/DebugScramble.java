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
 * Now and then, rarely enough to be doubted (the owner, 2026-11-20), one scrambled value shows something readable for
 * half a second and goes back to noise: a word, a pattern, a face ({@link #GLIMPSES}). Never two at once, never the
 * same one twice running, nothing that tells direction, distance or time.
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
    /** Between glimpses (ms, while the screen is open), and how long one shows. */
    static final long LEAST_GAP = 15_000, MOST_GAP = 40_000, SHOWN = 500;

    private static long nextAt = -1, until;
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
        until = now + SHOWN;
        line = GLIMPSES[n][0] != null ? GLIMPSES[n][0] : ANY[ThreadLocalRandom.current().nextInt(ANY.length)];
        tremor.Tremor.LOGGER.info("debug screen: glimpse {} ({}) on {}", n, GLIMPSES[n][1], line);
    }

    /** For a still: glimpse {@code n} now (the autotest's {@code probe glimpse-<n>}), for {@code ms}. */
    public static void force(int n, long ms) {
        show(n, Util.getMillis());
        until = Util.getMillis() + ms;
    }

    private static String text(int n) {
        String what = GLIMPSES[n][1];
        Minecraft mc = Minecraft.getInstance();
        return what.equals("@name") ? (mc.player != null ? mc.player.getGameProfile().getName() : "")
                : what.startsWith("tremor.") ? I18n.get(what) : what;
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
                    lines.set(i, label + " " + (shown >= 0 && label.equals(DebugScramble.line) ? text(shown)
                            : ChatFormatting.OBFUSCATED + plain.substring(label.length()).trim()));
                    break;
                }
            }
        }
    }
}
