package tremor.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The lairs as places in the world ({@code tremor.lair.WorldLairs}), section {@code worldLair} of COMMON: rare places
 * deep under the ground, a string of caves with sleeping tremors and a heart in the last, found near players over
 * time, and the raid their heart starts. Read on the server (a lair keeps the sizes it was made with).
 */
public final class WorldLairConfig {
    private static final String KEY = "tremor.configuration.worldLair";

    public final ForgeConfigSpec.BooleanValue enabled;
    public final ForgeConfigSpec.DoubleValue checkMinutes;
    public final ForgeConfigSpec.DoubleValue chance;
    public final ForgeConfigSpec.IntValue spacing;
    public final ForgeConfigSpec.IntValue chambers;
    public final ForgeConfigSpec.IntValue sleepers;
    public final ForgeConfigSpec.IntValue sentries;
    public final ForgeConfigSpec.IntValue caches;
    public final ForgeConfigSpec.DoubleValue cleansedDays;
    public final ForgeConfigSpec.IntValue cleansedDistance;
    public final ForgeConfigSpec.IntValue beatReach;
    public final ForgeConfigSpec.BooleanValue vineMending;

    WorldLairConfig(ForgeConfigSpec.Builder b) {
        b.comment("Lairs in the world. They come with the world's generation, deep under ground nobody has been to",
                        "(/locate structure tremor:lair finds them): a torn mouth, a long descent, and a string of caves joined by winding passages,",
                        "nests of ticks on their floors, walls and roofs; in the last and deepest cave its heart,",
                        "veins running from it to every nest. Signs show over it, the seismograph points to its mouth.",
                        "Touching the heart starts a raid: waves of ticks, and the grip on the heart to break away",
                        "tentacle by tentacle; the one who breaks it takes the node and runs out as the lair closes")
                .translation(KEY).push("worldLair");
        enabled = b.comment("Whether lairs come in the world by themselves: with the world's generation, and by chance",
                        "if chance is above 0 (the commands make them all the same). Off: no new ones, in new chunks",
                        "nor near players; those already in the world (in chunks generated before) stay and live on")
                .translation(KEY + ".enabled").define("enabled", true);
        checkMinutes = b.comment("How often each player in the overworld is looked at for a lair to form near them",
                        "(minutes of game time)")
                .translation(KEY + ".checkMinutes").defineInRange("checkMinutes", 10.0, 0.1, 1440.0);
        chance = b.comment("The chance at each look that one forms near a player, if none is near yet and the ground",
                        "there suits. 0: lairs come only with the world's generation (structure tremor:lair, in chunks",
                        "generated from now on), never by a player's base; above 0, also by chance near players, old",
                        "worlds too (as before 2.0's world lairs became a structure)")
                .translation(KEY + ".chance").defineInRange("chance", 0.0, 0.0, 1.0);
        spacing = b.comment("No lair forms within this many blocks of another")
                .translation(KEY + ".spacing").defineInRange("spacing", 400, 64, 10000);
        chambers = b.comment("How many caves a lair has, the heart's among them (some 30 blocks of way more a cave)")
                .translation(KEY + ".chambers").defineInRange("chambers", 5, 2, 8);
        sleepers = b.comment("How many nests of ticks lie round the heart")
                .translation(KEY + ".sleepers").defineInRange("sleepers", 5, 2, 8);
        sentries = b.comment("How many nests of ticks lie in each of the other caves, beside the way through")
                .translation(KEY + ".sentries").defineInRange("sentries", 2, 0, 4);
        caches = b.comment("How many dead-end pockets with a cache of what the creature swallowed lie off the passages")
                .translation(KEY + ".caches").defineInRange("caches", 3, 0, 6);
        cleansedDays = b.comment("After the raid no tremor rises near the lair for this long (Minecraft days)")
                .translation(KEY + ".cleansedDays").defineInRange("cleansedDays", 10.0, 0.0, 365.0);
        cleansedDistance = b.comment("...within this many blocks of it")
                .translation(KEY + ".cleansedDistance").defineInRange("cleansedDistance", 96, 0, 1024);
        beatReach = b.comment("A player within this many blocks of a living lair's heart hears now and then one far",
                        "heartbeat from its side: under the ground at any hour, on the surface at night; some 2 minutes",
                        "apart at the farthest, 45 seconds within 100 blocks. 0: never")
                .translation(KEY + ".beatReach").defineInRange("beatReach", 300, 0, 1000);
        vineMending = b.comment("Experimental. How a block broken in a living lair's heart cave comes back: off, it slides",
                        "back in hunting for its look, as it always has (27 ticks); on, the lair's vine fills it, its walls",
                        "first, and turns into it (43 ticks; heavier on the client when a block is broken)")
                .translation(KEY + ".vineMending").define("vineMending", false);
        b.pop();
    }
}
