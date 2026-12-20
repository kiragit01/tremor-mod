package tremor.wasteland;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

import org.junit.jupiter.api.Test;

class GiftsTest {
    /** The items this test knows, by how much one stack of each holds; anything else is unknown (0). */
    private static final ToIntFunction<String> STACK = id -> switch (id) {
        case "minecraft:diamond" -> 64;
        case "minecraft:ender_pearl" -> 16;
        case "minecraft:elytra" -> 1;
        default -> 0;
    };

    private final List<Object> skipped = new ArrayList<>();

    private List<Gifts.Stack> read(Object... entries) {
        return Gifts.read(List.of(entries), STACK, (entry, why) -> skipped.add(entry));
    }

    @Test
    void plain() {
        assertEquals(List.of(new Gifts.Stack("minecraft:diamond", 1)), read("minecraft:diamond"));
        assertEquals(List.of(new Gifts.Stack("minecraft:elytra", 1)), read("elytra"));
        assertEquals(List.of(), skipped);
    }

    @Test
    void withACount() {
        assertEquals(List.of(new Gifts.Stack("minecraft:diamond", 3)), read("minecraft:diamond*3"));
        assertEquals(List.of(new Gifts.Stack("minecraft:ender_pearl", 5)), read(" minecraft:ender_pearl * 5 "));
        assertEquals(List.of(), skipped);
    }

    @Test
    void overAStackIsSeveralStacks() {
        assertEquals(List.of(new Gifts.Stack("minecraft:diamond", 64), new Gifts.Stack("minecraft:diamond", 64),
                new Gifts.Stack("minecraft:diamond", 22)), read("minecraft:diamond*150"));
        assertEquals(List.of(new Gifts.Stack("minecraft:elytra", 1), new Gifts.Stack("minecraft:elytra", 1)),
                read("minecraft:elytra*2"));
        assertEquals(List.of(new Gifts.Stack("minecraft:ender_pearl", 16)), read("minecraft:ender_pearl*16"));
    }

    @Test
    void anUnknownIdIsSkippedAndTheRestGiven() {
        assertEquals(List.of(new Gifts.Stack("minecraft:diamond", 2), new Gifts.Stack("minecraft:elytra", 1)),
                read("minecraft:diamond*2", "minecraft:no_such_thing*4", "othermod:diamond", "minecraft:elytra"));
        assertEquals(List.of("minecraft:no_such_thing*4", "othermod:diamond"), skipped);
    }

    @Test
    void badTextIsSkipped() {
        List<Object> bad = List.of("", "minecraft:", "*3", "minecraft:diamond*", "minecraft:diamond*0",
                "minecraft:diamond*-1", "minecraft:diamond*x", "Minecraft:Diamond", "minecraft:diamond 3",
                "minecraft:diamond*9999999999", 5);
        assertEquals(List.of(), read(bad.toArray()));
        assertEquals(bad, skipped);
    }

    @Test
    void aSlipOfTooManyStacksIsSkipped() {
        assertEquals(List.of(), read("minecraft:elytra*65", "minecraft:diamond*999999999"));
        assertEquals(2, skipped.size());
        assertEquals(Gifts.MOST_STACKS, read("minecraft:elytra*64").size());
    }
}
