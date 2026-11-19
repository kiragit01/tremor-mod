package tremor.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The lairs as places in the world ({@code tremor.lair.WorldLairs}), section {@code worldLair} of COMMON: rare caves deep
 * under the ground with sleeping tremors and a heart, found near players over time, and the raid their heart starts.
 * Read on the server.
 */
public final class WorldLairConfig {
    private static final String KEY = "tremor.configuration.worldLair";

    public final ModConfigSpec.BooleanValue enabled;
    public final ModConfigSpec.DoubleValue checkMinutes;
    public final ModConfigSpec.DoubleValue chance;
    public final ModConfigSpec.IntValue spacing;
    public final ModConfigSpec.IntValue sleepers;
    public final ModConfigSpec.IntValue raidSeconds;
    public final ModConfigSpec.IntValue waves;
    public final ModConfigSpec.DoubleValue cleansedDays;
    public final ModConfigSpec.IntValue cleansedDistance;

    WorldLairConfig(ModConfigSpec.Builder b) {
        b.comment("Lairs in the world. Now and then a lair forms deep under the ground some way from a player, in",
                        "old worlds too: a big cave black with oil where tremors sleep under the floor round a heart.",
                        "Signs show over it, the seismograph points to it, a ragged tunnel leads down. Touching the",
                        "heart starts a raid; the one who lives through it takes the node out")
                .translation(KEY).push("worldLair");
        enabled = b.comment("Whether lairs form in the world by themselves (the commands make them all the same)")
                .translation(KEY + ".enabled").define("enabled", true);
        checkMinutes = b.comment("How often each player in the overworld is looked at for a lair to form near them",
                        "(minutes of game time)")
                .translation(KEY + ".checkMinutes").defineInRange("checkMinutes", 10.0, 0.1, 1440.0);
        chance = b.comment("The chance at each look that one forms, if none is near yet and the ground there suits")
                .translation(KEY + ".chance").defineInRange("chance", 0.15, 0.0, 1.0);
        spacing = b.comment("No lair forms within this many blocks of another")
                .translation(KEY + ".spacing").defineInRange("spacing", 400, 64, 10000);
        sleepers = b.comment("How many tremors sleep under the floor of a lair")
                .translation(KEY + ".sleepers").defineInRange("sleepers", 5, 2, 8);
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
