package tremor.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The lairs as places in the world ({@code tremor.lair.WorldLairs}), section {@code worldLair} of COMMON: rare places
 * deep under the ground, a string of caves with sleeping tremors and a heart in the last, found near players over
 * time, and the raid their heart starts. Read on the server (a lair keeps the sizes it was made with).
 */
public final class WorldLairConfig {
    private static final String KEY = "tremor.configuration.worldLair";

    public final ModConfigSpec.BooleanValue enabled;
    public final ModConfigSpec.DoubleValue checkMinutes;
    public final ModConfigSpec.DoubleValue chance;
    public final ModConfigSpec.IntValue spacing;
    public final ModConfigSpec.IntValue chambers;
    public final ModConfigSpec.IntValue sleepers;
    public final ModConfigSpec.IntValue sentries;
    public final ModConfigSpec.IntValue caches;
    public final ModConfigSpec.IntValue raidSeconds;
    public final ModConfigSpec.IntValue waves;
    public final ModConfigSpec.DoubleValue cleansedDays;
    public final ModConfigSpec.IntValue cleansedDistance;

    WorldLairConfig(ModConfigSpec.Builder b) {
        b.comment("Lairs in the world. They come with the world's generation, deep under ground nobody has been to",
                        "(/locate structure tremor:lair finds them): a torn mouth, a long descent, and a string of caves joined by winding passages,",
                        "tremors asleep under their floors; in the last and deepest cave its heart, veins running from it",
                        "to every sleeper. Signs show over it, the seismograph points to its mouth. Touching the heart",
                        "starts a raid; the one who lives through it takes the node and runs out as the lair closes")
                .translation(KEY).push("worldLair");
        enabled = b.comment("Whether lairs come in the world by themselves: with the world's generation, and by chance",
                        "if chance is above 0 (the commands make them all the same)")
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
        sleepers = b.comment("How many tremors sleep under the floor round the heart")
                .translation(KEY + ".sleepers").defineInRange("sleepers", 5, 2, 8);
        sentries = b.comment("How many tremors sleep under the floor of each of the other caves, beside the way through")
                .translation(KEY + ".sentries").defineInRange("sentries", 2, 0, 4);
        caches = b.comment("How many dead-end pockets with a cache of what the creature swallowed lie off the passages")
                .translation(KEY + ".caches").defineInRange("caches", 3, 0, 6);
        raidSeconds = b.comment("How long the raid lasts from the touch to the node coming loose (seconds)")
                .translation(KEY + ".raidSeconds").defineInRange("raidSeconds", 300, 60, 1200);
        waves = b.comment("In how many waves the sleepers let out their small ones during the raid")
                .translation(KEY + ".waves").defineInRange("waves", 5, 1, 12);
        cleansedDays = b.comment("After the raid no tremor rises near the lair for this long (Minecraft days)")
                .translation(KEY + ".cleansedDays").defineInRange("cleansedDays", 10.0, 0.0, 365.0);
        cleansedDistance = b.comment("...within this many blocks of it")
                .translation(KEY + ".cleansedDistance").defineInRange("cleansedDistance", 96, 0, 1024);
        b.pop();
    }
}
