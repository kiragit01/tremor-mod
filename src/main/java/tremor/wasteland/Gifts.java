package tremor.wasteland;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Ebb's gift lists of the config ({@code belly.firstGifts}, {@code belly.gifts}; laid by {@link BellyEnding}):
 * entries {@code "namespace:item"} or {@code "namespace:item*count"} ({@code "item"} alone is in the {@code minecraft}
 * namespace). No Minecraft classes, so it is unit-tested directly.
 */
final class Gifts {
    /** One stack to give: the item's id and how many, at most a stack of it. */
    record Stack(String id, int count) {
    }

    /** An entry giving more stacks than this is a slip (a zero too many): skipped, so the shore never chokes on it. */
    static final int MOST_STACKS = 64;

    /** The id in a ResourceLocation's character sets, then an optional count. */
    private static final Pattern ENTRY =
            Pattern.compile("\\s*(?:([a-z0-9_.-]+):)?([a-z0-9_./-]+)\\s*(?:\\*\\s*([0-9]{1,9})\\s*)?");

    private Gifts() {
    }

    /**
     * The stacks {@code entries} give, in their order, a count over a stack as several stacks. An entry that is not an
     * id with an optional count of 1 or more, names an item {@code stackSize} does not know (0 for it), or asks for
     * more than {@link #MOST_STACKS} stacks is told to {@code skipped} with the reason, and left out.
     */
    static List<Stack> read(List<?> entries, ToIntFunction<String> stackSize, BiConsumer<Object, String> skipped) {
        List<Stack> stacks = new ArrayList<>();
        for (Object entry : entries) {
            Matcher m = ENTRY.matcher(entry instanceof String s ? s : "");
            int count = !m.matches() ? 0 : m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
            if (count < 1) {
                skipped.accept(entry, "not an item id with an optional *count of 1 or more");
                continue;
            }
            String id = (m.group(1) != null ? m.group(1) : "minecraft") + ":" + m.group(2);
            int most = stackSize.applyAsInt(id);
            if (most < 1) {
                skipped.accept(entry, "there is no item " + id);
                continue;
            }
            if ((count + (long) most - 1) / most > MOST_STACKS) {
                skipped.accept(entry, "more than " + MOST_STACKS + " stacks");
                continue;
            }
            for (int left = count; left > 0; left -= most) {
                stacks.add(new Stack(id, Math.min(most, left)));
            }
        }
        return stacks;
    }
}
