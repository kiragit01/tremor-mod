package tremor.config;

import net.minecraftforge.common.ForgeConfigSpec;
import tremor.core.lair.LairRules;

/**
 * The lairs ({@code tremor.lair.Lairs}), section {@code lair} of COMMON: what a death in the trial leaves in the world
 * where the player was taken. Read on the server; the client is told what to draw.
 */
public final class LairConfig {
    private static final String KEY = "tremor.configuration.lair";

    public final ForgeConfigSpec.BooleanValue enabled;
    public final ForgeConfigSpec.DoubleValue stainRadius;
    public final ForgeConfigSpec.BooleanValue crater;
    public final ForgeConfigSpec.IntValue craterRadius;
    public final ForgeConfigSpec.IntValue craterDepth;
    public final ForgeConfigSpec.IntValue moundHeight;
    public final ForgeConfigSpec.IntValue stages;
    public final ForgeConfigSpec.DoubleValue stageMinutes;
    public final ForgeConfigSpec.IntValue tremors;
    public final ForgeConfigSpec.IntValue riseSeconds;
    public final ForgeConfigSpec.DoubleValue drawDistance;
    public final ForgeConfigSpec.IntValue bigMass;
    public final ForgeConfigSpec.IntValue maxLairs;
    public final ForgeConfigSpec.EnumValue<LairRules.Past> pastLimit;
    public final ForgeConfigSpec.DoubleValue cleansedDistance;
    public final ForgeConfigSpec.DoubleValue cleansedMinutes;
    public final ForgeConfigSpec.DoubleValue sinkDepth;

    LairConfig(ForgeConfigSpec.Builder b) {
        b.comment("Lairs. Where a player is taken into the trial a pool of black oil stays in the world. If the player",
                        "wins, it draws back into the ground and the place is cleansed of tremors for a while. If the",
                        "player dies there, it stays and grows into a lair, stage by stage: the black spreads, the",
                        "ground sinks into a crater, tremors gather. Its pool is a way back into the trial, and only",
                        "winning a run entered through it ends it")
                .translation(KEY).push("lair");
        enabled = b.comment("Whether a death in the trial leaves a lair. Off: the pool of a death just draws back",
                        "into the ground, and the lairs already in the world stay as they are, growing no more")
                .translation(KEY + ".enabled").define("enabled", true);
        stainRadius = b.comment("How far the darkened ground of a full-grown lair reaches from its middle (blocks). It",
                        "is ragged: only its longest tongues reach this far (with spatters a few blocks beyond), most",
                        "of its edge lies at about four fifths of it, none nearer than seven tenths. The black of",
                        "the oil itself keeps to the middle, about a quarter of that; round it the ground is soaked dark",
                        "to about two thirds of it, and from there to the edge only damp")
                .translation(KEY + ".stainRadius").defineInRange("stainRadius", 28.0, 4.0, 48.0);
        crater = b.comment("Whether the ground of a lair sinks into a crater (real blocks, dug as the crater of a",
                        "defeat is, and taking what that one takes: everything but protected and unbreakable blocks).",
                        "Off: a lair is only its black, its pool and its tremors")
                .translation(KEY + ".crater").define("crater", true);
        craterRadius = b.comment("Radius of the crater of a full-grown lair (blocks; its rim lies up to a quarter",
                        "nearer or farther by direction). It opens small at the lair's second stage and is dug",
                        "wider and deeper at each stage after")
                .translation(KEY + ".craterRadius").defineInRange("craterRadius", 8, 1, 24);
        craterDepth = b.comment("Depth of the crater of a full-grown lair at its middle (blocks)")
                .translation(KEY + ".craterDepth").defineInRange("craterDepth", 8, 1, 40);
        moundHeight = b.comment("The earth dug out of the crater lies round its rim in a few uneven heaps with gaps",
                        "between them, which is what shows a lair from far off on level ground: how high the highest is",
                        "at the last stage (blocks; lower at the stages before; real blocks, left as the land is when the",
                        "lair ends; 0 = none). At its first stage, before there is a crater, the ground heaves up round",
                        "its oil in a few lumps seven tenths as high (at least two and a half)")
                .translation(KEY + ".moundHeight").defineInRange("moundHeight", 5, 0, 8);
        stages = b.comment("How many stages a lair grows through after the death. At the first the pool only spreads",
                        "and becomes the way back; from the second on the crater opens and tremors come; at the last",
                        "it is full-grown")
                .translation(KEY + ".stages").defineInRange("stages", 4, 1, 8);
        stageMinutes = b.comment("How long each stage takes (minutes of game time; 20 is one Minecraft day). The",
                        "black spreads all through a stage; the crater of a stage is dug when the stage begins. With",
                        "the defaults a lair is full-grown four Minecraft days after the death")
                .translation(KEY + ".stageMinutes").defineInRange("stageMinutes", 20.0, 0.1, 1440.0);
        tremors = b.comment("How many tremors may gather at a full-grown lair (fewer at the earlier stages, none at",
                        "the first), the big one not counted. They keep round it instead of roaming off, and do not",
                        "keep apart from each other there. 0 = none are drawn")
                .translation(KEY + ".tremors").defineInRange("tremors", 3, 0, 12);
        riseSeconds = b.comment("While fewer tremors than that are at a lair and a player is within drawDistance of",
                        "it, one more rises out of its black this often (seconds)")
                .translation(KEY + ".riseSeconds").defineInRange("riseSeconds", 40, 1, 3600);
        drawDistance = b.comment("How strongly a lair draws tremors: a calm tremor within this distance of a lair",
                        "(blocks) wanders to it and keeps round it")
                .translation(KEY + ".drawDistance").defineInRange("drawDistance", 96.0, 16.0, 512.0);
        bigMass = b.comment("A full-grown lair has a big tremor of this mass that keeps to its middle and does not",
                        "divide while it is there (4 is a huge one: its hill 5 blocks high and 11 across). 0 = none")
                .translation(KEY + ".bigMass").defineInRange("bigMass", 4, 0, 9);
        // Named maxLairs (3, 0 to 64) before: a config file an older build wrote keeps a line of that name, which the
        // game drops as unknown, so the 3 written there does not hold here (NeoForge clamps a value out of range to
        // the range's end rather than to the default). The owner, 2026-12-11: «можно вообще убирать эти ограничения
        // по стандарту либо увеличивать тоже 100+».
        maxLairs = b.comment("How many lairs a world may hold at once, in all its dimensions (0: none)")
                .translation(KEY + ".lairsAtOnce").defineInRange("lairsAtOnce", 100, 0, 1000);
        pastLimit = b.comment("What a death does once the world holds that many. NO_NEW: no new lair, that pool just",
                        "draws back into the ground. REPLACE_OLDEST: the oldest lair ends (its black draws back, its",
                        "tremors scatter, its crater stays) and the new one begins")
                .translation(KEY + ".pastLimit").defineEnum("pastLimit", LairRules.Past.NO_NEW);
        cleansedDistance = b.comment("After a win the place of the pool is cleansed: no tremor rises by itself within",
                        "this distance of it (blocks), and one that comes this near sinks away")
                .translation(KEY + ".cleansedDistance").defineInRange("cleansedDistance", 160.0, 0.0, 2048.0);
        cleansedMinutes = b.comment("...for this long after the win (minutes of game time; 60 is three Minecraft days)")
                .translation(KEY + ".cleansedMinutes").defineInRange("cleansedMinutes", 60.0, 0.0, 14400.0);
        sinkDepth = b.comment("A player whose feet have sunk this far under the surface of a lair's oil (blocks) is",
                        "taken into the trial again. Its deep columns are dug at least this deep, its middle a block",
                        "deeper")
                .translation(KEY + ".sinkDepth").defineInRange("sinkDepth", 2.0, 1.0, 4.0);
        b.pop();
    }
}
