package tremor.config;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import tremor.core.behavior.BehaviorParams;
import tremor.core.behavior.Stage;
import tremor.core.hearing.HearingParams;
import tremor.core.shape.BumpParams;
import tremor.core.shape.RippleParams;
import tremor.hearing.LoudnessTable;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;

/** All tunables (SPEC 14.2). COMMON is read by the server logic, CLIENT only by rendering. */
public final class TremorConfig {
    /** Translation key prefix of the config screen entries (assets/tremor/lang). */
    private static final String KEY = "tremor.configuration.";

    private TremorConfig() {
    }

    public static final class Common {
        /** {@link #cavesOnly} in {@code level}: on, and the dimension has a sky. */
        public boolean cavesOnly(net.minecraft.world.level.Level level) {
            return cavesOnly.get() && level.dimensionType().hasSkyLight();
        }

        /** How hard the mod is as a whole ({@link Difficulty}): it scales the settings below. */
        public final ForgeConfigSpec.EnumValue<Difficulty> difficulty;
        public final ForgeConfigSpec.DoubleValue amplitude;
        public final ForgeConfigSpec.DoubleValue sigmaFront;
        public final ForgeConfigSpec.DoubleValue sigmaBack;
        public final ForgeConfigSpec.DoubleValue sigmaSide;
        public final ForgeConfigSpec.DoubleValue trailLag;
        public final ForgeConfigSpec.DoubleValue trailSigma;
        public final ForgeConfigSpec.DoubleValue trailDepth;
        public final ForgeConfigSpec.DoubleValue jitter;

        public final ForgeConfigSpec.IntValue maxDiveDepth;
        public final ForgeConfigSpec.IntValue minGroundWidth;
        public final ForgeConfigSpec.BooleanValue cavesOnly;
        public final ForgeConfigSpec.IntValue leapDormant;
        public final ForgeConfigSpec.IntValue leapAlert;
        public final ForgeConfigSpec.IntValue leapHunting;
        public final ForgeConfigSpec.IntValue leapAwakening;
        public final ForgeConfigSpec.IntValue leapFrenzy;
        public final ForgeConfigSpec.DoubleValue diveCost;
        public final ForgeConfigSpec.IntValue pathMaxNodes;
        public final ForgeConfigSpec.IntValue pathNodesPerTick;
        public final ForgeConfigSpec.DoubleValue speed;
        public final ForgeConfigSpec.DoubleValue acceleration;
        public final ForgeConfigSpec.DoubleValue normalSmoothing;
        public final ForgeConfigSpec.DoubleValue amplitudeSmoothing;
        public final ForgeConfigSpec.IntValue syncInterval;
        public final ForgeConfigSpec.IntValue syncRange;
        public final ForgeConfigSpec.IntValue cacheMaxAge;

        public final ForgeConfigSpec.DoubleValue hearingThreshold;
        public final ForgeConfigSpec.DoubleValue hearingMaxDistance;
        public final ForgeConfigSpec.DoubleValue hearingSampleStep;
        public final ForgeConfigSpec.DoubleValue minConductivity;
        public final ForgeConfigSpec.DoubleValue angerPerLoudness;
        public final ForgeConfigSpec.DoubleValue explosionAngerBonus;
        public final ForgeConfigSpec.IntValue retargetCooldownTicks;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> loudness;
        public final ForgeConfigSpec.DoubleValue sprintStepLoudness;
        public final ForgeConfigSpec.DoubleValue mountStepLoudness;
        public final ForgeConfigSpec.DoubleValue itemLandLoudness;
        public final ForgeConfigSpec.DoubleValue fallLoudness;
        public final ForgeConfigSpec.DoubleValue mobLoudnessFactor;
        public final ForgeConfigSpec.DoubleValue mobAngerFactor;
        public final ForgeConfigSpec.DoubleValue geophoneRange;
        public final ForgeConfigSpec.DoubleValue seismographRange;
        public final ForgeConfigSpec.BooleanValue trap;
        public final ForgeConfigSpec.IntValue nodeCapacity;
        public final ForgeConfigSpec.DoubleValue muffledStepsFactor;
        public final ForgeConfigSpec.IntValue shardsMin;
        public final ForgeConfigSpec.IntValue shardsMax;
        public final ForgeConfigSpec.BooleanValue shardFortune;
        public final ForgeConfigSpec.DoubleValue frenzySpeedFactor;
        public final ForgeConfigSpec.DoubleValue frenzyAmplitudeFactor;
        public final ForgeConfigSpec.IntValue frenzyBuildupTicks;
        public final ForgeConfigSpec.IntValue frenzySeconds;
        public final ForgeConfigSpec.IntValue bellyOldCaches;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> bellyFirstGifts;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> bellyGifts;
        public final ForgeConfigSpec.DoubleValue waterFactor;
        public final ForgeConfigSpec.DoubleValue rainFactor;
        public final ForgeConfigSpec.DoubleValue rustlingFactor;
        public final ForgeConfigSpec.DoubleValue conductivityInsulating;
        public final ForgeConfigSpec.DoubleValue conductivityWooden;
        public final ForgeConfigSpec.DoubleValue conductivityGravelly;
        public final ForgeConfigSpec.DoubleValue conductivitySandy;
        public final ForgeConfigSpec.DoubleValue conductivityEarth;
        public final ForgeConfigSpec.DoubleValue conductivityStony;
        public final ForgeConfigSpec.DoubleValue conductivityFluid;
        public final ForgeConfigSpec.DoubleValue conductivityAir;

        public final ForgeConfigSpec.DoubleValue alertAt;
        public final ForgeConfigSpec.DoubleValue huntAt;
        public final ForgeConfigSpec.DoubleValue awakenAt;
        public final ForgeConfigSpec.DoubleValue hysteresis;
        public final ForgeConfigSpec.DoubleValue decayPerSecond;
        public final ForgeConfigSpec.DoubleValue quietAfterSeconds;
        public final ForgeConfigSpec.DoubleValue quietDecayFactor;
        public final ForgeConfigSpec.DoubleValue dormantReactLoudness;
        public final ForgeConfigSpec.DoubleValue alertFreezeSeconds;
        public final ForgeConfigSpec.DoubleValue alertListenFactor;
        public final ForgeConfigSpec.DoubleValue netherSpeedFactor;
        public final ForgeConfigSpec.DoubleValue netherAngerFactor;
        public final ForgeConfigSpec.IntValue depthShallowY;
        public final ForgeConfigSpec.IntValue depthDeepY;
        public final ForgeConfigSpec.DoubleValue depthSpeedFactor;
        public final ForgeConfigSpec.DoubleValue depthAngerFactor;
        public final ForgeConfigSpec.DoubleValue depthHearingFactor;
        public final ForgeConfigSpec.DoubleValue alertLoseInterestSeconds;
        public final ForgeConfigSpec.DoubleValue huntSearchRadius;
        public final ForgeConfigSpec.DoubleValue huntSearchSeconds;
        public final ForgeConfigSpec.DoubleValue wanderPauseSeconds;
        public final ForgeConfigSpec.DoubleValue wanderMinRadius;
        public final ForgeConfigSpec.DoubleValue wanderMaxRadius;
        public final ForgeConfigSpec.DoubleValue minWanderDistance;
        public final ForgeConfigSpec.BooleanValue wanderKeepAway;
        public final ForgeConfigSpec.DoubleValue transitionVolume;
        private final EnumMap<Stage, ForgeConfigSpec.DoubleValue> stageSpeedFactors = new EnumMap<>(Stage.class);
        private final EnumMap<Stage, ForgeConfigSpec.DoubleValue> stageAmplitudeFactors = new EnumMap<>(Stage.class);
        public final ForgeConfigSpec.DoubleValue contactRadius;
        public final ForgeConfigSpec.IntValue contactCooldownTicks;
        public final ForgeConfigSpec.DoubleValue contactDamage;
        public final ForgeConfigSpec.DoubleValue contactKnockback;
        public final ForgeConfigSpec.DoubleValue contactLift;
        public final ForgeConfigSpec.DoubleValue contactAnger;
        public final ForgeConfigSpec.BooleanValue devourMobs;
        public final ForgeConfigSpec.BooleanValue devourItems;
        public final ForgeConfigSpec.IntValue spareDeathDropsSeconds;
        public final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> spareMobs;
        public final ForgeConfigSpec.BooleanValue spareTamed;
        public final ForgeConfigSpec.BooleanValue contactStalactites;
        public final ForgeConfigSpec.BooleanValue contactBuildUp;
        public final ForgeConfigSpec.BooleanValue eatBlocks;
        public final ForgeConfigSpec.BooleanValue eatContainers;
        public final ForgeConfigSpec.DoubleValue despawnPlayerDistance;
        public final ForgeConfigSpec.DoubleValue despawnFarSeconds;
        public final ForgeConfigSpec.DoubleValue despawnQuietSeconds;

        public final Spawn spawn;
        public final Hollow hollow;
        public final Awakening awakening;
        public final Ambush ambush;
        public final Stalactites stalactites;
        public final Listeners listeners;
        public final Echo echo;
        public final Summon summon;
        public final Marks marks;
        public final Growth growth;
        public final Voice voice;
        public final Trial trial;
        public final LairConfig lair;
        public final WorldLairConfig worldLair;

        Common(ForgeConfigSpec.Builder b) {
            BumpParams d = BumpParams.defaults();
            difficulty = b.comment("How hard the mod is as a whole. CALM: it hears less, is slower and rarer, there is",
                            "more time everywhere, and a defeat in the hollow does not kill. NORMAL: the settings below as",
                            "they are. HARD: it hears more, is angrier and faster, there is less time, and a defeat always",
                            "kills. NIGHTMARE: harder still, and a defeat also takes everything the player carries. A level",
                            "scales the settings below, so a value tuned by hand stays tuned, only softer or harder")
                    .translation(KEY + "difficulty").defineEnum("difficulty", Difficulty.NORMAL);
            b.comment("Shape of the bump the entity pushes through the ground. Lengths are in blocks.")
                    .translation(KEY + "shape").push("shape");
            amplitude = b.comment("A: height of the bump")
                    .translation(KEY + "shape.amplitude").defineInRange("amplitude", d.amplitude(), 0.1, 128.0);
            sigmaFront = b.comment("Half-length ahead of the bump (smaller = steeper front)")
                    .translation(KEY + "shape.sigmaFront").defineInRange("sigmaFront", d.sigmaFront(), 0.25, 256.0);
            sigmaBack = b.comment("Half-length behind the bump")
                    .translation(KEY + "shape.sigmaBack").defineInRange("sigmaBack", d.sigmaBack(), 0.25, 256.0);
            sigmaSide = b.comment("Half-width of the bump")
                    .translation(KEY + "shape.sigmaSide").defineInRange("sigmaSide", d.sigmaSide(), 0.25, 256.0);
            trailLag = b.comment("L: how far behind the bump the trailing depression sits")
                    .translation(KEY + "shape.trailLag").defineInRange("trailLag", d.trailLag(), 0.0, 512.0);
            trailSigma = b.comment("Length of the trailing depression")
                    .translation(KEY + "shape.trailSigma").defineInRange("trailSigma", d.trailSigma(), 0.25, 256.0);
            trailDepth = b.comment("k: depth of the trailing depression relative to A")
                    .translation(KEY + "shape.trailDepth").defineInRange("trailDepth", d.trailDepth(), 0.0, 1.0);
            jitter = b.comment("epsilon: amplitude of the fine tremble relative to A")
                    .translation(KEY + "shape.jitter").defineInRange("jitter", d.jitter(), 0.0, 0.5);
            b.pop();

            b.comment("Movement over the surface of the world").translation(KEY + "movement").push("movement");
            maxDiveDepth = b.comment("How far (blocks) the entity can travel straight through rock to another surface")
                    .translation(KEY + "movement.maxDiveDepth").defineInRange("maxDiveDepth", 4, 0, 16);
            minGroundWidth = b.comment("The narrowest ground (blocks) the entity crawls on: it does not climb pillars or walls",
                            "narrower than this, so a player high enough on one is out of reach. 1: anywhere")
                    .translation(KEY + "movement.minGroundWidth").defineInRange("minGroundWidth", 3, 1, 5);
            cavesOnly = b.comment("Whether the entity keeps to caves: it never crawls where the light of the sky reaches,",
                            "appears only in caves and takes nobody standing in the sky's light, so the surface is",
                            "safe from it. Only in dimensions with a sky")
                    .translation(KEY + "movement.cavesOnly").define("cavesOnly", false);
            leapDormant = leap(b, "leapDormant", "DORMANT", 1);
            leapAlert = leap(b, "leapAlert", "ALERT", 2);
            leapHunting = leap(b, "leapHunting", "HUNTING", 3);
            leapAwakening = leap(b, "leapAwakening", "AWAKENING", 3);
            leapFrenzy = leap(b, "leapFrenzy", "a frenzy over a dropped shard", 5);
            diveCost = b.comment("Path cost of a block travelled through rock, relative to a block on the surface")
                    .translation(KEY + "movement.diveCost").defineInRange("diveCost", 2.0, 1.0, 20.0);
            pathMaxNodes = b.comment("A* gives up after expanding this many nodes and heads for the best one found")
                    .translation(KEY + "movement.pathMaxNodes").defineInRange("pathMaxNodes", 4000, 100, 100000);
            pathNodesPerTick = b.comment("A* nodes expanded per server tick (the search is spread over ticks)")
                    .translation(KEY + "movement.pathNodesPerTick").defineInRange("pathNodesPerTick", 500, 10, 100000);
            speed = b.comment("Crawling speed, blocks per second")
                    .translation(KEY + "movement.speed").defineInRange("speed", 3.0, 0.1, 30.0);
            acceleration = b.comment("Speed change limit, blocks per second squared")
                    .translation(KEY + "movement.acceleration").defineInRange("acceleration", 3.0, 0.1, 100.0);
            normalSmoothing = b.comment("Time constant (s) of the normal smoothing; a floor-to-wall turn takes ~3x this")
                    .translation(KEY + "movement.normalSmoothing").defineInRange("normalSmoothing", 0.25, 0.0, 5.0);
            amplitudeSmoothing = b.comment("Time constant (s) of the bump rising and sinking (surfacing / diving)")
                    .translation(KEY + "movement.amplitudeSmoothing")
                    .defineInRange("amplitudeSmoothing", 0.35, 0.0, 5.0);
            b.pop();

            b.comment("Server internals").translation(KEY + "server").push("server");
            syncInterval = b.comment("Server ticks between state packets to nearby players (2 = 10 per second)")
                    .translation(KEY + "server.syncInterval").defineInRange("syncInterval", 2, 1, 20);
            syncRange = b.comment("Players within this many blocks of the entity receive its state")
                    .translation(KEY + "server.syncRange").defineInRange("syncRange", 160, 16, 1024);
            cacheMaxAge = b.comment("Ticks after which cached terrain is re-read even without a block change event")
                    .translation(KEY + "server.cacheMaxAge").defineInRange("cacheMaxAge", 600, 20, 72000);
            b.pop();

            HearingParams h = HearingParams.defaults();
            b.comment("Hearing: vibrations through the ground.",
                            "perceived = loudness * footing / (1 + distance * average resistance along the way)")
                    .translation(KEY + "hearing").push("hearing");
            hearingThreshold = b.comment("Perceived loudness from which the entity hears a vibration")
                    .translation(KEY + "hearing.threshold").defineInRange("threshold", h.threshold(), 0.001, 100.0);
            hearingMaxDistance = b.comment("Vibrations further away than this (blocks) are never heard")
                    .translation(KEY + "hearing.maxDistance").defineInRange("maxDistance", h.maxDistance(), 4.0, 256.0);
            hearingSampleStep = b.comment("Spacing (blocks) of the conductivity samples between source and entity;",
                            "raised automatically so that one vibration reads at most " + MAX_HEARING_SAMPLES + " blocks")
                    .translation(KEY + "hearing.sampleStep").defineInRange("sampleStep", h.sampleStep(), 0.1, 8.0);
            minConductivity = b.comment("Conductivities are clamped to at least this before taking the resistance 1/c")
                    .translation(KEY + "hearing.minConductivity")
                    .defineInRange("minConductivity", h.minConductivity(), 0.001, 1.0);
            angerPerLoudness = b.comment("Anger added per unit of perceived loudness of a heard vibration")
                    .translation(KEY + "hearing.angerPerLoudness").defineInRange("angerPerLoudness", 6.0, 0.0, 100.0);
            explosionAngerBonus = b.comment("Anger added on top when an explosion is heard")
                    .translation(KEY + "hearing.explosionAngerBonus")
                    .defineInRange("explosionAngerBonus", 20.0, 0.0, 100.0);
            retargetCooldownTicks = b.comment("A heard sound replaces the one being followed at most this often (ticks),",
                            "unless it is at least 1.5 times louder")
                    .translation(KEY + "hearing.retargetCooldownTicks")
                    .defineInRange("retargetCooldownTicks", 10, 0, 1200);
            loudness = b.comment("Base loudness of vanilla game events, \"namespace:event=loudness\"; events not listed",
                            "(or 0) are ignored. Steps of sneaking players are never heard.")
                    .translation(KEY + "hearing.loudness")
                    .defineListAllowEmpty(List.of("loudness"), () -> LoudnessTable.DEFAULTS, LoudnessTable::isValid);
            sprintStepLoudness = b.comment("Loudness of a sprinting player's step (replaces the step loudness)")
                    .translation(KEY + "hearing.sprintStepLoudness")
                    .defineInRange("sprintStepLoudness", 8.0, 0.0, 1000.0);
            mountStepLoudness = b.comment("Loudness of a step of a mount ridden by a player, and of a moving minecart")
                    .translation(KEY + "hearing.mountStepLoudness")
                    .defineInRange("mountStepLoudness", 6.0, 0.0, 1000.0);
            itemLandLoudness = b.comment("Loudness of a dropped item hitting the ground (up to 2 more for fast impacts)")
                    .translation(KEY + "hearing.itemLandLoudness").defineInRange("itemLandLoudness", 3.0, 0.0, 1000.0);
            fallLoudness = b.comment("Loudness of a fall with fall damage, plus the fall height in blocks")
                    .translation(KEY + "hearing.fallLoudness").defineInRange("fallLoudness", 10.0, 0.0, 1000.0);
            mobLoudnessFactor = b.comment("Loudness factor for living non-player sources: the entity hears animals and",
                            "monsters too and goes for them (0: it listens for players only); explosions always count fully")
                    .translation(KEY + "hearing.mobLoudnessFactor").defineInRange("mobLoudnessFactor", 0.6, 0.0, 10.0);
            mobAngerFactor = b.comment("Share of the usual anger a heard animal or monster adds (it goes for them, but",
                            "only players really anger it)")
                    .translation(KEY + "hearing.mobAngerFactor").defineInRange("mobAngerFactor", 0.3, 0.0, 10.0);
            waterFactor = b.comment("Footing of a source that is not on the ground but in water or in a boat",
                            "(a source in the air makes no vibration)")
                    .translation(KEY + "hearing.waterFactor").defineInRange("waterFactor", 0.2, 0.0, 10.0);
            rainFactor = b.comment("Where it rains on a sound's place or on whoever listens (down to 8 blocks under the ground's",
                            "top or a roof; not snow): this share of its loudness and of the distance it is heard from is",
                            "left, in a thunderstorm less (0.5: 0.35). 1: rain drowns nothing. Lightning is heard as ever")
                    .translation(KEY + "hearing.rainFactor").defineInRange("rainFactor", 0.5, 0.0, 1.0);
            rustlingFactor = b.comment("Footing of a source on a rustling block (block tag #tremor:rustling: leaves),",
                            "which rustles under the feet: louder than stone. The leaves it rustles in carry the",
                            "rustle at this factor too; leaves farther along the way conduct as their class below",
                            "(leaves: insulating)")
                    .translation(KEY + "hearing.rustlingFactor").defineInRange("rustlingFactor", 1.5, 0.0, 10.0);

            b.comment("Vibration conductivity of blocks by class (block tags #tremor:conductivity/<class>,",
                            "first match in this order); 1 = baseline")
                    .translation(KEY + "hearing.conductivity").push("conductivity");
            conductivityInsulating = conductivity(b, "insulating", "Wool, carpets", 0.1);
            conductivityWooden = conductivity(b, "wooden", "Planks, logs and other wooden blocks", 0.4);
            conductivityGravelly = conductivity(b, "gravelly", "Gravel", 0.4);
            conductivitySandy = conductivity(b, "sandy", "Sand, soul sand and soil, snow", 0.7);
            conductivityStony = conductivity(b, "stony", "Stone, deepslate, ores, bedrock, obsidian", 1.2);
            conductivityEarth = conductivity(b, "earth", "Any other block with a collision shape (dirt, grass...)", 1.0);
            conductivityFluid = conductivity(b, "fluid", "Water and other fluids", 0.3);
            conductivityAir = conductivity(b, "air", "Air and other open blocks; also unloaded terrain", 0.05);
            b.pop(2);

            BehaviorParams bp = BehaviorParams.defaults();
            b.comment("Anger and stage behaviour. The anger runs from 0 to awakenAt. Times are in seconds,",
                            "distances in blocks, loudness in perceived units (see hearing). Needs",
                            "0 < alertAt < huntAt < awakenAt and hysteresis < alertAt, else the defaults are used.")
                    .translation(KEY + "behavior").push("behavior");
            alertAt = b.comment("Anger from which the entity is ALERT")
                    .translation(KEY + "behavior.alertAt").defineInRange("alertAt", bp.alertAt(), 1.0, 100.0);
            huntAt = b.comment("Anger from which the entity is HUNTING")
                    .translation(KEY + "behavior.huntAt").defineInRange("huntAt", bp.huntAt(), 1.0, 100.0);
            awakenAt = b.comment("Anger of the AWAKENING (the entity seeks a player; the Awakening starts once it has",
                            "reached one, see the awakening section); also the top of the scale")
                    .translation(KEY + "behavior.awakenAt").defineInRange("awakenAt", bp.awakenAt(), 1.0, 100.0);
            hysteresis = b.comment("A stage is left downwards only once the anger is this far below its threshold")
                    .translation(KEY + "behavior.hysteresis").defineInRange("hysteresis", bp.hysteresis(), 0.0, 50.0);
            decayPerSecond = b.comment("Anger lost per second")
                    .translation(KEY + "behavior.decayPerSecond")
                    .defineInRange("decayPerSecond", bp.decayPerSecond(), 0.0, 20.0);
            quietAfterSeconds = b.comment("After this long without a heard sound...")
                    .translation(KEY + "behavior.quietAfterSeconds")
                    .defineInRange("quietAfterSeconds", bp.quietAfterSeconds(), 0.0, 3600.0);
            quietDecayFactor = b.comment("...the anger decays this many times faster")
                    .translation(KEY + "behavior.quietDecayFactor")
                    .defineInRange("quietDecayFactor", bp.quietDecayFactor(), 1.0, 50.0);
            dormantReactLoudness = b.comment("A DORMANT entity goes after a sound only if it is at least this loud",
                            "(quieter heard sounds still add anger)")
                    .translation(KEY + "behavior.dormantReactLoudness")
                    .defineInRange("dormantReactLoudness", bp.dormantReactLoudness(), 0.0, 100.0);
            alertFreezeSeconds = b.comment("An ALERT entity freezes and turns toward each heard sound for this long,",
                            "then creeps toward it")
                    .translation(KEY + "behavior.alertFreezeSeconds")
                    .defineInRange("alertFreezeSeconds", bp.alertFreezeSeconds(), 0.0, 60.0);
            alertListenFactor = b.comment("While it stands frozen (its ring of ripples running out), vibrations reach",
                            "it this many times louder: whoever moves then gives themselves away")
                    .translation(KEY + "behavior.alertListenFactor")
                    .defineInRange("alertListenFactor", 3.0, 1.0, 20.0);
            alertLoseInterestSeconds = b.comment("An ALERT entity that hears nothing for this long wanders again")
                    .translation(KEY + "behavior.alertLoseInterestSeconds")
                    .defineInRange("alertLoseInterestSeconds", bp.alertLoseInterestSeconds(), 0.0, 600.0);
            huntSearchRadius = b.comment("A HUNTING entity that finds nobody at the sound searches this far around it...")
                    .translation(KEY + "behavior.huntSearchRadius")
                    .defineInRange("huntSearchRadius", bp.huntSearchRadius(), 0.0, 64.0);
            huntSearchSeconds = b.comment("...until this long after the sound, then wanders")
                    .translation(KEY + "behavior.huntSearchSeconds")
                    .defineInRange("huntSearchSeconds", bp.huntSearchSeconds(), 0.0, 600.0);
            wanderPauseSeconds = b.comment("Mean pause between two legs of wandering")
                    .translation(KEY + "behavior.wanderPauseSeconds")
                    .defineInRange("wanderPauseSeconds", bp.wanderPauseSeconds(), 0.0, 120.0);
            wanderMinRadius = b.comment("A wander leg ends at least this far away...")
                    .translation(KEY + "behavior.wanderMinRadius").defineInRange("wanderMinRadius", 16.0, 1.0, 64.0);
            wanderMaxRadius = b.comment("...and at most this far (a smaller value than wanderMinRadius counts as it)")
                    .translation(KEY + "behavior.wanderMaxRadius").defineInRange("wanderMaxRadius", 32.0, 1.0, 64.0);
            minWanderDistance = b.comment("A DORMANT entity wanders no closer than this to any player (not a",
                            "spectator); nor does one seeking at the top of its anger (AWAKENING) with no sound to go",
                            "for, to any player it could take (alive, in survival mode), and its way there passes none",
                            "of them within awakening.catchDistance. ALERT and HUNTING wandering keeps this distance",
                            "only with wanderKeepAway. In every stage a wander point counts as seen by the nearest",
                            "player (and is preferred, so that the bump is seen) only this far or farther from the",
                            "eye; a nearer one is not preferred and can only be picked at random among the others.",
                            "Going for a sound and searching around it (huntSearchRadius, awakening.searchRadius) are",
                            "not wandering")
                    .translation(KEY + "behavior.minWanderDistance")
                    .defineInRange("minWanderDistance", bp.minWanderDistance(), 0.0, 128.0);
            wanderKeepAway = b.comment("ALERT and HUNTING wandering keeps minWanderDistance from every player (not a",
                            "spectator) too. Off: those legs are random and may end next to a quiet player, as a",
                            "warden roams; none is drawn toward a player either way")
                    .translation(KEY + "behavior.wanderKeepAway")
                    .define("wanderKeepAway", bp.wanderKeepAway());
            netherSpeedFactor = b.comment("In the Nether it is fiercer: its speed is this many times what the stage",
                            "gives elsewhere...")
                    .translation(KEY + "behavior.netherSpeedFactor")
                    .defineInRange("netherSpeedFactor", 1.25, 0.1, 5.0);
            netherAngerFactor = b.comment("...and a heard sound angers it this many times as much")
                    .translation(KEY + "behavior.netherAngerFactor")
                    .defineInRange("netherAngerFactor", 1.5, 0.1, 5.0);
            depthShallowY = b.comment("Deeper underground it is fiercer (not in the Nether, which has the factors above):",
                            "no effect at or above this height...")
                    .translation(KEY + "behavior.depthShallowY")
                    .defineInRange("depthShallowY", 40, -64, 320);
            depthDeepY = b.comment("...all of it at or below this one, in a straight line between")
                    .translation(KEY + "behavior.depthDeepY")
                    .defineInRange("depthDeepY", -40, -64, 320);
            depthSpeedFactor = b.comment("At full depth its speed is this many times what the stage gives...")
                    .translation(KEY + "behavior.depthSpeedFactor")
                    .defineInRange("depthSpeedFactor", 1.25, 0.1, 5.0);
            depthAngerFactor = b.comment("...a heard sound angers it this many times as much...")
                    .translation(KEY + "behavior.depthAngerFactor")
                    .defineInRange("depthAngerFactor", 1.5, 0.1, 5.0);
            depthHearingFactor = b.comment("...and sounds reach it this many times as loud (it hears from farther)")
                    .translation(KEY + "behavior.depthHearingFactor")
                    .defineInRange("depthHearingFactor", 1.5, 0.1, 5.0);
            transitionVolume = b.comment("Volume of the stage change sounds; heard up to 16 blocks times this away")
                    .translation(KEY + "behavior.transitionVolume")
                    .defineInRange("transitionVolume", 3.0, 0.0, 16.0);

            b.comment("Movement per stage: factors on movement.speed and on the bump height")
                    .translation(KEY + "behavior.stages").push("stages");
            stage(b, Stage.DORMANT, "Lazy wandering: slow, a low bump", 0.6, 0.6);
            stage(b, Stage.ALERT, "Freezing and creeping toward sounds", 0.5, 0.85);
            stage(b, Stage.HUNTING, "Going for sounds: fast, a higher bump", 1.6, 1.25);
            stage(b, Stage.AWAKENING, "Seeking a player at the top of the anger (see the awakening section): faster and"
                    + " higher than hunting, a little faster than a player running and jumping", 2.5, 1.4);
            b.pop();

            b.comment("Contact of the bump with a player while HUNTING or AWAKENING, with the bump at least",
                            "half up; not in creative or spectator mode, and never through rock")
                    .translation(KEY + "behavior.contact").push("contact");
            contactRadius = b.comment("Radius of the zone around the axis of the bump, from the middle of its block",
                            "to 1.5 blocks above its top: players with feet, middle or head in it are struck")
                    .translation(KEY + "behavior.contact.radius").defineInRange("radius", 1.6, 0.1, 8.0);
            contactCooldownTicks = b.comment("Each player is struck at most this often (ticks)")
                    .translation(KEY + "behavior.contact.cooldownTicks").defineInRange("cooldownTicks", 20, 1, 1200);
            contactDamage = b.comment("Damage of a strike (2 = one heart); a shield does not block it")
                    .translation(KEY + "behavior.contact.damage").defineInRange("damage", 4.0, 0.0, 100.0);
            contactKnockback = b.comment("Horizontal speed a strike throws the player away with, blocks per tick, as",
                            "the player's client gets it; times 1 - the player's knockback resistance")
                    .translation(KEY + "behavior.contact.knockback").defineInRange("knockback", 0.9, 0.0, 3.9);
            contactLift = b.comment("Upward speed of that throw, blocks per tick; also times 1 - the knockback",
                            "resistance")
                    .translation(KEY + "behavior.contact.lift").defineInRange("lift", 0.45, 0.0, 3.0);
            contactAnger = b.comment("Anger added by a strike")
                    .translation(KEY + "behavior.contact.anger").defineInRange("anger", 15.0, 0.0, 100.0);
            devourMobs = b.comment("Animals and monsters the bump touches while it is not DORMANT are pulled under and",
                            "gone (no drops, no crater); bosses and #tremor:undevourable never")
                    .translation(KEY + "behavior.contact.devourMobs").define("devourMobs", true);
            devourItems = b.comment("Items lying on the ground that the bump touches while it is not DORMANT are",
                            "pulled under: gone for good. What the mod laid down for a player (it never despawns) is",
                            "spared; what a player dropped by dying is too, for as long as spareDeathDropsSeconds says")
                    .translation(KEY + "behavior.contact.devourItems").define("devourItems", true);
            spareDeathDropsSeconds = b.comment("What a player dropped by dying is not pulled under for this long after the",
                            "death (seconds): time to come back for it; after that it is an item like any other.",
                            "0: no such time, it is taken as any item on the ground")
                    .translation(KEY + "behavior.contact.spareDeathDropsSeconds")
                    .defineInRange("spareDeathDropsSeconds", 0, 0, 3600);
            spareMobs = b.comment("Mobs the bump never takes: entity ids (\"minecraft:villager\") or entity tags",
                            "(\"#minecraft:raiders\"), e.g. [\"minecraft:villager\", \"minecraft:wolf\"]")
                    .translation(KEY + "behavior.contact.spareMobs")
                    .defineListAllowEmpty(List.of("spareMobs"), List::of, tremor.entity.Devour::isSpareEntry);
            spareTamed = b.comment("Whether the bump never takes a tamed animal (a pet with an owner, from any mod)")
                    .translation(KEY + "behavior.contact.spareTamed").define("spareTamed", false);
            contactStalactites = b.comment("A player out of reach up high (more than 5 blocks over the entity, on a pillar, a",
                            "platform or a bridge it cannot get onto) is guarded from below; under a ceiling a small bump",
                            "crawls up over where the player was heard and drops a pointed dripstone on them")
                    .translation(KEY + "behavior.contact.stalactites").define("stalactites", true);
            contactBuildUp = b.comment("After 3 stalactites missed such a player (or after 10 s without a ceiling) it builds the",
                            "pillar up to them out of the ground around it, a rough heap at least 3 wide, and comes up")
                    .translation(KEY + "behavior.contact.buildUp").define("buildUp", true);
            eatBlocks = b.comment("Whether it eats its way through blocks to a player it heard behind them (walled in, in a",
                            "house; a frenzy's player up on sand): a few blocks at a time, never one a player cannot break,",
                            "the mod's own or in the spawn protection. Off: it eats nothing; at a wall it goes round or",
                            "waits, as at bedrock; nor does it break a jukebox whose disc it heard to the end, or a block",
                            "that sounds by itself on redstone")
                    .translation(KEY + "behavior.contact.eatBlocks").define("eatBlocks", true);
            eatContainers = b.comment("Whether that eating takes blocks that hold things too (a chest, a barrel, a furnace, a",
                            "hopper, a shulker box: any block with a block entity, other mods' storage and machines too):",
                            "the block as Silk Touch takes it and all it held go into the belly. Off: such a block stands",
                            "in its way as bedrock does, and only the blocks round it are eaten")
                    .translation(KEY + "behavior.contact.eatContainers").define("eatContainers", true);
            b.pop();

            b.comment("A naturally spawned entity leaves (sinks and disappears) when no player was near for",
                            "farSeconds, or nothing happened (no sound heard while DORMANT) for quietSeconds; while",
                            "its chunk is not loaded the times run on, and it disappears at once")
                    .translation(KEY + "behavior.despawn").push("despawn");
            despawnPlayerDistance = b.comment("A player within this distance counts as near")
                    .translation(KEY + "behavior.despawn.playerDistance")
                    .defineInRange("playerDistance", 96.0, 8.0, 1024.0);
            despawnFarSeconds = b.comment("Seconds without a player near")
                    .translation(KEY + "behavior.despawn.farSeconds").defineInRange("farSeconds", 120.0, 1.0, 86400.0);
            despawnQuietSeconds = b.comment("Seconds without anything happening")
                    .translation(KEY + "behavior.despawn.quietSeconds")
                    .defineInRange("quietSeconds", 600.0, 1.0, 86400.0);
            b.pop(2);

            b.comment("The things made from the entity's shard")
                    .translation(KEY + "items").push("items");
            geophoneRange = b.comment("A geophone hears the entity within this many blocks (its redstone signal is 15",
                            "right by it and 1 at this distance)")
                    .translation(KEY + "items.geophoneRange").defineInRange("geophoneRange", 32.0, 4.0, 128.0);
            seismographRange = b.comment("The needle of a seismograph points at the entity within this many blocks",
                            "(as far as the client knows of it); beyond, it turns idly")
                    .translation(KEY + "items.seismographRange").defineInRange("seismographRange", 64.0, 8.0, 160.0);
            trap = b.comment("Whether the trap catches tremors: a thumper's strike over a node passes into it through a",
                            "tremor pressed against the node and pulls it in (tears one off a merged one, breaks on a huge",
                            "one). Off: a strike only goes into the ground, as one beside no node (still heard, still",
                            "calling tremors up), and a node catches nothing; one holding some already keeps them")
                    .translation(KEY + "items.trap").define("trap", true);
            nodeCapacity = b.comment("How many tremors a node of the trap holds, counted by mass (a merged one of three",
                            "takes three places); one more and it bursts")
                    .translation(KEY + "items.nodeCapacity").defineInRange("nodeCapacity", 8, 1, 64);
            muffledStepsFactor = b.comment("Loudness of the steps and landings of a player whose boots have the",
                            "\"muffled steps\" enchantment, as a share of the usual")
                    .translation(KEY + "items.muffledStepsFactor")
                    .defineInRange("muffledStepsFactor", 0.2, 0.0, 1.0);
            shardsMin = b.comment("Shards a destroyed node gives: at least...")
                    .translation(KEY + "items.shardsMin").defineInRange("shardsMin", 1, 0, 64);
            shardsMax = b.comment("...and at most")
                    .translation(KEY + "items.shardsMax").defineInRange("shardsMax", 1, 0, 64);
            shardFortune = b.comment("Fortune on the tool that breaks the node may give one more shard, at the chance",
                            "it gives an ore: level/(level+2) (33% with Fortune I, 60% with III)")
                    .translation(KEY + "items.shardFortune").define("shardFortune", true);
            frenzySpeedFactor = b.comment("A dropped shard is lost to the ground at once and drives the entity into a",
                            "frenzy: it rushes to whoever dropped it. Its speed is this many times its HUNTING speed...")
                    .translation(KEY + "items.frenzySpeedFactor").defineInRange("frenzySpeedFactor", 4.5, 1.0, 10.0);
            frenzyAmplitudeFactor = b.comment("...and its bump this many times taller")
                    .translation(KEY + "items.frenzyAmplitudeFactor")
                    .defineInRange("frenzyAmplitudeFactor", 1.7, 1.0, 5.0);
            frenzyBuildupTicks = b.comment("When it reaches that player an Awakening starts with a build-up of only this",
                            "many ticks (no running from it)")
                    .translation(KEY + "items.frenzyBuildupTicks").defineInRange("frenzyBuildupTicks", 20, 1, 600);
            frenzySeconds = b.comment("A frenzy that has not reached the player in this long dies down (seconds)")
                    .translation(KEY + "items.frenzySeconds").defineInRange("frenzySeconds", 90, 5, 3600);
            b.pop();

            b.comment("The belly's ending: the shore of the oil after the Depth").translation(KEY + "belly").push("belly");
            bellyOldCaches = b.comment("Caches of old loot on the shore at every ending, beside those holding the",
                            "player's own things: stains of the oil with what earlier victims carried in them (invented",
                            "loot, never a real player's things); 0 = none")
                    .translation(KEY + "belly.oldCaches").defineInRange("oldCaches", 3, 0, 8);
            // Any text is let in: an entry is read at the ending, and one that cannot be read is logged and skipped
            // there, never dropped from the file.
            bellyFirstGifts = b.comment("Things each player is given once, on the shore the first time they reach it while this",
                            "list is set. For a modpack that wants its players to go through the trial: put the items",
                            "they need to get on in the pack here. They lie in a cache of their own, given up as the",
                            "player's own things are, and what is not taken waits for the player as their own things do.",
                            "Item ids, with a count after a * for more than one; a count over a stack lies as several",
                            "stacks, e.g. [\"minecraft:elytra\", \"minecraft:diamond*3\"]. A pack that sets awakening.onCatch",
                            "to KILL has no hollow and so no shards: it can give them here (\"tremor:tremor_shard*4\"). An",
                            "entry that cannot be read, or names no known item, is written to the log and skipped")
                    .translation(KEY + "belly.firstGifts")
                    .defineListAllowEmpty(List.of("firstGifts"), List::of, o -> o instanceof String);
            bellyGifts = b.comment("Things given on the shore every time, the same way (beside the first time's). This list",
                            "gives exactly what it says; random loot is the old caches' loot table,",
                            "tremor:chests/belly_cache, which a datapack can change")
                    .translation(KEY + "belly.gifts")
                    .defineListAllowEmpty(List.of("gifts"), List::of, o -> o instanceof String);
            b.pop();

            spawn = new Spawn(b);
            hollow = new Hollow(b);
            awakening = new Awakening(b);
            ambush = new Ambush(b);
            stalactites = new Stalactites(b);
            listeners = new Listeners(b);
            echo = new Echo(b);
            summon = new Summon(b);
            marks = new Marks(b);
            growth = new Growth(b);
            voice = new Voice(b);
            trial = new Trial(b);
            lair = new LairConfig(b);
            worldLair = new WorldLairConfig(b);
        }

        private static ForgeConfigSpec.DoubleValue conductivity(ForgeConfigSpec.Builder b, String name, String comment,
                                                              double value) {
            return b.comment(comment).translation(KEY + "hearing.conductivity." + name)
                    .defineInRange(name, value, 0.0, 10.0);
        }

        /** The subsection {@code behavior.stages.<stage>}: its speed and amplitude factors. */
        private void stage(ForgeConfigSpec.Builder b, Stage stage, String comment, double speed, double amplitude) {
            String name = stage.name().toLowerCase(Locale.ROOT);
            b.comment(comment).translation(KEY + "behavior.stages." + name).push(name);
            stageSpeedFactors.put(stage, b.comment("Factor on movement.speed")
                    .translation(KEY + "behavior.stages.speedFactor").defineInRange("speedFactor", speed, 0.05, 10.0));
            stageAmplitudeFactors.put(stage, b.comment("Factor on the bump height (shape.amplitude)")
                    .translation(KEY + "behavior.stages.amplitudeFactor")
                    .defineInRange("amplitudeFactor", amplitude, 0.0, 4.0));
            b.pop();
        }

        /**
         * Stage behaviour (SPEC 8) from the {@code behavior} section, and the search radius of the seeking from the
         * {@code awakening} one.
         *
         * @throws IllegalArgumentException if the thresholds contradict each other ({@link BehaviorParams})
         */
        public BehaviorParams behaviorParams() {
            return new BehaviorParams(alertAt.get(), huntAt.get(), awakenAt.get(), hysteresis.get(),
                    decayPerSecond.get(), quietAfterSeconds.get(), quietDecayFactor.get(), dormantReactLoudness.get(),
                    alertFreezeSeconds.get(), alertLoseInterestSeconds.get(), huntSearchRadius.get(),
                    huntSearchSeconds.get(), wanderPauseSeconds.get(), minWanderDistance.get(),
                    awakening.searchRadius.get(), wanderKeepAway.get());
        }

        /**
         * The factor of {@code full} at height {@code y} in {@code level} for how deep it is
         * ({@code behavior.depth*}): 1 at or above {@code depthShallowY}, {@code full} at or below
         * {@code depthDeepY}; 1 in the Nether, which has its own factors.
         */
        public double depth(net.minecraft.world.level.Level level, double y, ForgeConfigSpec.DoubleValue full) {
            if (level.dimension() == net.minecraft.world.level.Level.NETHER) {
                return 1;
            }
            return tremor.core.behavior.Depth.factor(full.get(),
                    tremor.core.behavior.Depth.share(y, depthShallowY.get(), depthDeepY.get()));
        }

        /**
         * Longest gap of open space (blocks) the entity flings itself across between two surfaces in {@code stage}
         * ({@code frenzy}: in a frenzy over a dropped shard).
         */
        public int leap(Stage stage, boolean frenzy) {
            if (frenzy) {
                return leapFrenzy.get();
            }
            return switch (stage) {
                case DORMANT -> leapDormant.get();
                case ALERT -> leapAlert.get();
                case HUNTING -> leapHunting.get();
                case AWAKENING -> leapAwakening.get();
            };
        }

        private static ForgeConfigSpec.IntValue leap(ForgeConfigSpec.Builder b, String key, String when, int blocks) {
            return b.comment("Longest gap of open air (blocks) the entity flings itself across to another surface "
                            + when + " (0 = none)")
                    .translation(KEY + "movement." + key).defineInRange(key, blocks, 0, 8);
        }

        /** Factor on the crawling speed in {@code stage} (SPEC 5.5, 8), and of the difficulty. */
        public double speedFactor(Stage stage) {
            return stageSpeedFactors.get(stage).get() * Difficulty.current().speed();
        }

        /** Factor on the bump height in {@code stage} (SPEC 8). */
        public double amplitudeFactor(Stage stage) {
            return stageAmplitudeFactors.get(stage).get();
        }

        public BumpParams bumpParams() {
            return new BumpParams(amplitude.get(), sigmaFront.get(), sigmaBack.get(), sigmaSide.get(),
                    trailLag.get(), trailSigma.get(), trailDepth.get(), jitter.get());
        }

        /**
         * How vibrations travel (SPEC 7.2). The sample step is raised where needed so that one vibration reads at
         * most {@value TremorConfig#MAX_HEARING_SAMPLES} voxels.
         */
        public HearingParams hearingParams() {
            double maxDistance = hearingMaxDistance.get();
            return new HearingParams(Difficulty.current().hearingThreshold(hearingThreshold.get()), maxDistance,
                    Math.max(hearingSampleStep.get(), maxDistance / MAX_HEARING_SAMPLES), minConductivity.get());
        }
    }

    /** Natural spawn (SPEC 11), section {@code spawn} of COMMON; read by {@link tremor.spawn.NaturalSpawner}. */
    public static final class Spawn {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> dimensions;
        public final ForgeConfigSpec.IntValue checkIntervalSeconds;
        public final ForgeConfigSpec.DoubleValue baseChance;
        public final ForgeConfigSpec.BooleanValue horror;
        public final ForgeConfigSpec.BooleanValue smoothStart;
        public final ForgeConfigSpec.DoubleValue caveMultiplier;
        public final ForgeConfigSpec.DoubleValue darkMultiplier;
        public final ForgeConfigSpec.DoubleValue deepMultiplier;
        public final ForgeConfigSpec.DoubleValue nightMultiplier;
        public final ForgeConfigSpec.DoubleValue minDistance;
        public final ForgeConfigSpec.DoubleValue maxDistance;
        public final ForgeConfigSpec.DoubleValue routeHalfWidth;
        public final ForgeConfigSpec.IntValue verticalRange;
        public final ForgeConfigSpec.IntValue minY;
        public final ForgeConfigSpec.IntValue maxY;
        public final ForgeConfigSpec.IntValue attempts;
        public final ForgeConfigSpec.IntValue cooldownSeconds;
        public final ForgeConfigSpec.IntValue distanceBetween;
        public final ForgeConfigSpec.IntValue maxEntities;
        public final ForgeConfigSpec.IntValue giveWayDistance;
        public final ForgeConfigSpec.IntValue graceSeconds;
        public final ForgeConfigSpec.IntValue protectionRadius;
        public final ForgeConfigSpec.BooleanValue allowPeaceful;
        public final ForgeConfigSpec.BooleanValue undergroundOnly;
        public final ForgeConfigSpec.BooleanValue darkOnly;

        Spawn(ForgeConfigSpec.Builder b) {
            b.comment("Natural spawn: the entity appears by itself in the distance")
                    .translation(KEY + "spawn").push("spawn");
            enabled = b.comment("Whether the entity appears by itself")
                    .translation(KEY + "spawn.enabled").define("enabled", true);
            dimensions = b.comment("Dimensions it appears in, ids like minecraft:overworld")
                    .translation(KEY + "spawn.dimensions")
                    .defineListAllowEmpty(List.of("dimensions"),
                            () -> List.of("minecraft:overworld", "minecraft:the_nether"), Spawn::isDimensionId);
            checkIntervalSeconds = b.comment("Every player in such a dimension gets a spawn check this often",
                            "(seconds); the checks of different players are spread over this time")
                    .translation(KEY + "spawn.checkIntervalSeconds")
                    .defineInRange("checkIntervalSeconds", 30, 1, 3600);
            baseChance = b.comment("Chance that a check spawns the entity, before the multipliers below")
                    .translation(KEY + "spawn.baseChance").defineInRange("baseChance", 0.04, 0.0, 1.0);
            horror = b.comment("Horror mode, for filming and short play: the entity comes three times as often (the",
                            "chance three times higher, the pauses after it left or went deep a third as long), and",
                            "every night in the overworld one rare situation comes near each player: a thunderstorm, a",
                            "procession, a mimic or a patient one, none twice until all four were seen")
                    .translation(KEY + "spawn.horror").define("horror", false);
            smoothStart = b.comment("Smooth start of its development: in a young world it appears by itself only near the",
                            "bottom of the world (on day 0 within 16 blocks of it), and that height rises 16 blocks a",
                            "day until on day 7 it is grown and appears anywhere. A player above the height it has",
                            "risen to gets only signs of it: a low rumble from below, and once it is near, the ground",
                            "trembling underfoot. One that came up down there is reluctant to climb: what it hears from",
                            "above that height reaches it a third as loud, so only a lot of noise up there draws it, and",
                            "once it comes it attacks as anywhere. The days are the world's, as F3 shows them")
                    .translation(KEY + "spawn.smoothStart").define("smoothStart", false);
            caveMultiplier = b.comment("Chance multiplier when the player cannot see the sky (in a cave or under a",
                            "roof; leaves and water are no roof)")
                    .translation(KEY + "spawn.caveMultiplier").defineInRange("caveMultiplier", 2.5, 0.0, 100.0);
            darkMultiplier = b.comment("Chance multiplier when the light at the player's eyes is below 7 (block light,",
                            "or sky light dimmed by night and weather)")
                    .translation(KEY + "spawn.darkMultiplier").defineInRange("darkMultiplier", 2.0, 0.0, 100.0);
            deepMultiplier = b.comment("Chance multiplier when the player is below y = 0")
                    .translation(KEY + "spawn.deepMultiplier").defineInRange("deepMultiplier", 1.5, 0.0, 100.0);
            nightMultiplier = b.comment("Chance multiplier at night under the open sky, not in a cave (a thunderstorm",
                            "counts as night, as for beds)")
                    .translation(KEY + "spawn.nightMultiplier").defineInRange("nightMultiplier", 2.0, 0.0, 100.0);
            minDistance = b.comment("Nearest spawn point to the player (blocks)")
                    .translation(KEY + "spawn.minDistance").defineInRange("minDistance", 40.0, 0.0, 256.0);
            maxDistance = b.comment("Farthest spawn point from the player (blocks; at least minDistance + 1 is used).",
                            "Only loaded terrain is searched; a point the player sees but will not pass must also",
                            "lie within the player's view distance")
                    .translation(KEY + "spawn.maxDistance").defineInRange("maxDistance", 80.0, 1.0, 256.0);
            routeHalfWidth = b.comment("A spawn point the player does not see must lie within this distance (blocks,",
                            "sideways) of the player's way ahead, which may climb or fall up to 45 degrees")
                    .translation(KEY + "spawn.routeHalfWidth").defineInRange("routeHalfWidth", 10.0, 0.0, 64.0);
            minY = b.comment("It appears by itself only at or above this height (y of where it comes up): with",
                            "maxY, a band of the world it keeps to (say, only under the deepslate line: maxY 0)")
                    .translation(KEY + "spawn.minY").defineInRange("minY", -2048, -2048, 2048);
            maxY = b.comment("It appears by itself only at or below this height (y of where it comes up)")
                    .translation(KEY + "spawn.maxY").defineInRange("maxY", 2048, -2048, 2048);
            verticalRange = b.comment("Spawn points are looked for this many blocks above and below the player's feet")
                    .translation(KEY + "spawn.verticalRange").defineInRange("verticalRange", 24, 0, 128);
            attempts = b.comment("Candidate points tried per spawn (each costs a column scan and a line of sight)")
                    .translation(KEY + "spawn.attempts").defineInRange("attempts", 48, 1, 1024);
            cooldownSeconds = b.comment("No natural spawn within 500 blocks of where a naturally spawned entity left,",
                            "for this long after (seconds)")
                    .translation(KEY + "spawn.cooldownSeconds").defineInRange("cooldownSeconds", 600, 0, 86400);
            // was spacing until 2.0: files of 1.4 hold 500 under that key, it is dropped on load and all get 0
            distanceBetween = b.comment("None appears by itself within this distance (blocks) of another one, and a",
                            "command spawn this near another replaces it; 0 = off: several may be about together")
                    .translation(KEY + "spawn.distanceBetween").defineInRange("distanceBetween", 0, 0, 100000);
            // Named maxEntities (4, 1 to 64) before: a config file an older build wrote keeps a line of that name, which
            // the game drops as unknown, so the 4 written there does not hold here (NeoForge clamps a value out of range
            // to the range's end rather than to the default). The owner, 2026-12-12: «а зачем нам такое ограничение?
            // почему мы тоже не сделаем там 200+ и пофиг».
            maxEntities = b.comment("At most this many entities appear by themselves in a dimension at once (1: one",
                            "for the whole dimension, as before 1.1.0); the difficulty adds to it or takes from it")
                    .translation(KEY + "spawn.tremorsAtOnce").defineInRange("tremorsAtOnce", 200, 1, 1000);
            // was crowdDistance until 2.0: files of 1.4 hold 100 under that key, it is dropped on load and all get 0
            giveWayDistance = b.comment("Two entities that come this near each other (blocks, horizontally) do not stay",
                            "so: the calmer one gives way, turning away, calming down and sinking into the ground;",
                            "0 = off")
                    .translation(KEY + "spawn.giveWayDistance").defineInRange("giveWayDistance", 0, 0, 10000);
            graceSeconds = b.comment("A player's first spawn check comes this long after the player enters the",
                            "dimension: joining, the server starting, changing dimension (seconds)")
                    .translation(KEY + "spawn.graceSeconds").defineInRange("graceSeconds", 60, 0, 3600);
            protectionRadius = b.comment("No spawn this close (blocks, horizontally) to the world spawn point and to",
                            "the beds and respawn anchors of the players online; 0 = off")
                    .translation(KEY + "spawn.protectionRadius").defineInRange("protectionRadius", 32, 0, 1024);
            allowPeaceful = b.comment("Whether the entity comes in peaceful difficulty too, by itself and when called.",
                            "Off: on peaceful none comes in any way (a thumper, a tremor's call, shards, a lair's",
                            "raid and its ticks) and those about sink into the ground")
                    .translation(KEY + "spawn.allowPeaceful").define("allowPeaceful", false);
            undergroundOnly = b.comment("Whether the entity appears by itself only in caves: under the ground where",
                            "no light of the sky reaches, however dark it is (not under an overhang or a tree at",
                            "night). Once there it may still crawl up after sounds. Only in dimensions with a sky")
                    .translation(KEY + "spawn.undergroundOnly").define("undergroundOnly", false);
            darkOnly = b.comment("Whether the entity appears by itself only where it is dark enough for monsters to",
                            "spawn (the vanilla rule: no torch light, night or deep shade). Only in dimensions with",
                            "a sky")
                    .translation(KEY + "spawn.darkOnly").define("darkOnly", false);
            b.pop();
        }

        private static boolean isDimensionId(Object entry) {
            return entry instanceof String s && ResourceLocation.tryParse(s) != null;
        }
    }

    /** The hollow (SPEC 9, 12), section {@code hollow} of COMMON; read by {@link tremor.hollow.HollowManager}. */
    public static final class Hollow {
        public final ForgeConfigSpec.IntValue radius;
        public final ForgeConfigSpec.IntValue below;
        public final ForgeConfigSpec.IntValue above;
        public final ForgeConfigSpec.DoubleValue budgetMillis;
        public final ForgeConfigSpec.IntValue fadeTicks;
        public final ForgeConfigSpec.IntValue settleTicks;
        public final ForgeConfigSpec.IntValue maxEvents;
        public final ForgeConfigSpec.BooleanValue trap;
        public final ForgeConfigSpec.IntValue playerLight;
        public final ForgeConfigSpec.BooleanValue heartsByMass;
        public final ForgeConfigSpec.DoubleValue heartBonusSeconds;
        public final HollowLevel level;

        Hollow(ForgeConfigSpec.Builder b) {
            b.comment("The hollow: a copy of the terrain around a swallowed player in the dimension tremor:hollow,",
                            "where the Awakening is played out")
                    .translation(KEY + "hollow").push("hollow");
            radius = b.comment("Blocks copied around the player horizontally (the copy is 2 * radius + 1 wide)")
                    .translation(KEY + "hollow.radius").defineInRange("radius", 32, 8, 96);
            below = b.comment("Blocks copied below the player's feet (cut at the bottom of the world)")
                    .translation(KEY + "hollow.below").defineInRange("below", 24, 4, 128);
            above = b.comment("Blocks copied above the player's feet (cut at the top of the world)")
                    .translation(KEY + "hollow.above").defineInRange("above", 24, 4, 128);
            budgetMillis = b.comment("Server time per tick for copying the terrain, preparing the level inside it and",
                            "clearing it again (milliseconds); the work is spread over as many ticks as it needs")
                    .translation(KEY + "hollow.budgetMillis").defineInRange("budgetMillis", 5.0, 0.5, 50.0);
            fadeTicks = b.comment("Length of the fade to black before a move into or out of the hollow, and of the",
                            "fade back (ticks)")
                    .translation(KEY + "hollow.fadeTicks").defineInRange("fadeTicks", 20, 0, 200);
            settleTicks = b.comment("After a move the screen stays black until the client has had the terrain around",
                            "the player for this many ticks")
                    .translation(KEY + "hollow.settleTicks").defineInRange("settleTicks", 10, 0, 200);
            // Named maxEvents (8, 1 to 64) before: a file an older build wrote keeps a line of that name, which the
            // game drops as unknown, so the 8 written there does not hold here (the owner, 2026-12-10: no limit
            // wanted, «ставь да, 50+ а может и сотку»).
            maxEvents = b.comment("Hollows at the same time (one player each); at most as many as there are slots")
                    .translation(KEY + "hollow.maxHollows")
                    .defineInRange("maxHollows", 100, 1, tremor.hollow.SlotLayout.MAX_SLOTS);
            trap = b.comment("The trap may come up among a hollow's events: a mouth lying in the floor of a way that",
                            "bites one who steps on it and shuts for good on a thing thrown onto it")
                    .translation(KEY + "hollow.trap").define("trap", true);
            playerLight = b.comment("Light level around a player in the hollow (a torch gives 14): enough to make out the",
                            "walls next to them without one; 0 for none. Shader packs show a faint light each their own",
                            "way, some far darker than vanilla")
                    .translation(KEY + "hollow.playerLight").defineInRange("playerLight", 3, 0, 15);
            heartsByMass = b.comment("A hollow has as many hearts as tremors merged into the one that took the player",
                            "(1 to 4), all to be broken; false: always one")
                    .translation(KEY + "hollow.heartsByMass").define("heartsByMass", true);
            heartBonusSeconds = b.comment("Each heart broken while others are left adds this much time (seconds)")
                    .translation(KEY + "hollow.heartBonusSeconds").defineInRange("heartBonusSeconds", 20.0, 0.0, 600.0);
            level = new HollowLevel(b);
            b.pop();
        }
    }

    /**
     * The level inside the hollow (SPEC 9, phase 2: the widened cave, the node, the closing, the moving walls, the soft
     * ground), section {@code hollow.level} of COMMON; read by {@link tremor.hollow.level.HollowLevels}.
     */
    public static final class HollowLevel {
        public final ForgeConfigSpec.DoubleValue budgetMillis;
        public final ForgeConfigSpec.IntValue widenBelow;
        public final ForgeConfigSpec.IntValue nodeMinDistance;
        public final ForgeConfigSpec.IntValue nodeMaxDistance;
        public final ForgeConfigSpec.DoubleValue nodeMinStraight;
        public final ForgeConfigSpec.IntValue minDeadEnds;
        public final ForgeConfigSpec.IntValue maxDeadEnds;
        public final ForgeConfigSpec.IntValue graceSeconds;
        public final ForgeConfigSpec.DoubleValue closeSpeed;
        public final ForgeConfigSpec.DoubleValue noiseFactor;
        public final ForgeConfigSpec.DoubleValue noiseSeconds;
        public final ForgeConfigSpec.DoubleValue minRadius;
        public final ForgeConfigSpec.DoubleValue lurePauseSeconds;
        public final ForgeConfigSpec.DoubleValue lureCooldownSeconds;
        public final ForgeConfigSpec.DoubleValue lureMinDistance;
        public final ForgeConfigSpec.IntValue fillsPerTick;
        public final ForgeConfigSpec.DoubleValue wallShiftSeconds;
        public final ForgeConfigSpec.IntValue wallShifts;
        public final ForgeConfigSpec.DoubleValue standStillSeconds;
        public final ForgeConfigSpec.DoubleValue sinkSeconds;
        public final ForgeConfigSpec.DoubleValue breathSeconds;
        public final ForgeConfigSpec.DoubleValue digFactor;
        public final ForgeConfigSpec.DoubleValue recoverSeconds;
        public final ForgeConfigSpec.IntValue beatSlowTicks;
        public final ForgeConfigSpec.IntValue beatFastTicks;

        HollowLevel(ForgeConfigSpec.Builder b) {
            b.comment("The level inside the hollow: the node to destroy, the edges closing in, walls that",
                            "move, ground that pulls in a player who stands still")
                    .translation(KEY + "hollow.level").push("level");
            budgetMillis = b.comment("Server time per tick for the level of one player while the player is inside",
                            "(milliseconds; it is prepared within hollow.budgetMillis); the closing gets what the rest",
                            "leaves of it")
                    .translation(KEY + "hollow.level.budgetMillis").defineInRange("budgetMillis", 2.0, 0.2, 20.0);
            widenBelow = b.comment("A place with fewer open blocks than this connected to the player within 8 blocks",
                            "(a tunnel up to some 4 blocks across, a small room) is widened into a cave some 16 blocks",
                            "across before the player arrives (0 = never)")
                    .translation(KEY + "hollow.level.widenBelow").defineInRange("widenBelow", 400, 0, 2000);
            nodeMinDistance = b.comment("The node is put at least this many steps from the player along the way",
                            "there, a tunnel dug through the copy to a chamber under the ground (where the copy leaves",
                            "no room for that, the best way found is taken: /tremor hollow status and the log say SHORT)")
                    .translation(KEY + "hollow.level.nodeMinDistance").defineInRange("nodeMinDistance", 40, 2, 120);
            nodeMaxDistance = b.comment("...and at most this many")
                    .translation(KEY + "hollow.level.nodeMaxDistance").defineInRange("nodeMaxDistance", 60, 2, 120);
            nodeMinStraight = b.comment("...and at least this far from where the player arrived in a straight line",
                            "(blocks)")
                    .translation(KEY + "hollow.level.nodeMinStraight")
                    .defineInRange("nodeMinStraight", 12.0, 0.0, 64.0);
            minDeadEnds = b.comment("Dead ends dug besides the way to the node, at least: out of the start (or decoy",
                            "throats on open ground) and forking off the way")
                    .translation(KEY + "hollow.level.minDeadEnds").defineInRange("minDeadEnds", 3, 0, 12);
            maxDeadEnds = b.comment("...and at most")
                    .translation(KEY + "hollow.level.maxDeadEnds").defineInRange("maxDeadEnds", 5, 0, 12);
            graceSeconds = b.comment("The edges start closing in this long after the player arrives (seconds)")
                    .translation(KEY + "hollow.level.graceSeconds").defineInRange("graceSeconds", 10, 0, 600);
            closeSpeed = b.comment("How fast the edges close in while the player is silent (blocks per second)")
                    .translation(KEY + "hollow.level.closeSpeed").defineInRange("closeSpeed", 0.08, 0.0, 10.0);
            noiseFactor = b.comment("Extra closing speed per unit of noise: blocks per second for each loudness per",
                            "second the ground gets from the player (walking on stone makes about 6, sprinting",
                            "about 16, sneaking nothing)")
                    .translation(KEY + "hollow.level.noiseFactor").defineInRange("noiseFactor", 0.02, 0.0, 10.0);
            noiseSeconds = b.comment("The noise of the player fades away over this time (seconds)")
                    .translation(KEY + "hollow.level.noiseSeconds").defineInRange("noiseSeconds", 3.0, 0.1, 60.0);
            minRadius = b.comment("The edges stop closing at this distance from where the player arrived (blocks);",
                            "the way to the node always stays open")
                    .translation(KEY + "hollow.level.minRadius").defineInRange("minRadius", 6.0, 2.0, 96.0);
            lurePauseSeconds = b.comment("A lure (a thrown item or projectile landing in the hollow away from the",
                            "player) stops the closing for this long (seconds)")
                    .translation(KEY + "hollow.level.lurePauseSeconds")
                    .defineInRange("lurePauseSeconds", 4.0, 0.0, 60.0);
            lureCooldownSeconds = b.comment("A lure within this long after the last one does nothing (seconds)")
                    .translation(KEY + "hollow.level.lureCooldownSeconds")
                    .defineInRange("lureCooldownSeconds", 8.0, 0.0, 600.0);
            lureMinDistance = b.comment("A landing closer to the player than this is no lure (blocks)")
                    .translation(KEY + "hollow.level.lureMinDistance")
                    .defineInRange("lureMinDistance", 4.0, 0.0, 64.0);
            fillsPerTick = b.comment("Blocks the closing fills per tick at most")
                    .translation(KEY + "hollow.level.fillsPerTick").defineInRange("fillsPerTick", 96, 1, 4096);
            wallShiftSeconds = b.comment("Walls 5 to 14 blocks from the player bulge and recede this often (seconds)")
                    .translation(KEY + "hollow.level.wallShiftSeconds")
                    .defineInRange("wallShiftSeconds", 2.0, 0.1, 60.0);
            wallShifts = b.comment("...this many blocks each time (0 = the walls stand still)")
                    .translation(KEY + "hollow.level.wallShifts").defineInRange("wallShifts", 3, 0, 64);
            // It was stillSeconds, 3 by default; renamed so that a config file of before comes up at the new 5 (the
            // owner, 2026-11-29: «пока ждешь открытия двери или чет такое, тебя сразу практически засасывает, лучше дать
            // больше времени на маневр игроку»), as spawn.spacing was.
            standStillSeconds = b.comment("A player who stays within a quarter of a block for this long is standing still,",
                            "and the ground under the player starts to soften (seconds)")
                    .translation(KEY + "hollow.level.standStillSeconds")
                    .defineInRange("standStillSeconds", 5.0, 0.5, 60.0);
            sinkSeconds = b.comment("How long the softening takes to pull a player who keeps standing on it in over",
                            "the eyes: the defeat (seconds)")
                    .translation(KEY + "hollow.level.sinkSeconds").defineInRange("sinkSeconds", 10.0, 1.0, 120.0);
            breathSeconds = b.comment("Time the player has inside the hollow (seconds; 0 = no limit): it runs out whatever the",
                            "player eats or drinks, shown as a bar at the top of the screen; at its end the ground takes",
                            "the player (the defeat)")
                    .translation(KEY + "hollow.level.breathSeconds").defineInRange("breathSeconds", 60.0, 0.0, 600.0);
            digFactor = b.comment("Blocks of the hollow break this many times as fast as elsewhere (the node excepted;",
                            "no effect on the player): digging a way out is slow work")
                    .translation(KEY + "hollow.level.digFactor").defineInRange("digFactor", 0.15, 0.0, 1.0);
            recoverSeconds = b.comment("Soft ground sets again this long after the player got off it (seconds)")
                    .translation(KEY + "hollow.level.recoverSeconds")
                    .defineInRange("recoverSeconds", 4.0, 0.5, 120.0);
            beatSlowTicks = b.comment("Ticks between two beats of the node when the player arrives")
                    .translation(KEY + "hollow.level.beatSlowTicks").defineInRange("beatSlowTicks", 30, 4, 200);
            beatFastTicks = b.comment("Ticks between two beats of the node once the hollow has closed")
                    .translation(KEY + "hollow.level.beatFastTicks").defineInRange("beatFastTicks", 12, 4, 200);
            b.pop();
        }
    }

    /**
     * The Awakening (SPEC 9 phase 1 and the outcomes), section {@code awakening} of COMMON; read by
     * {@link tremor.awakening.AwakeningManager}, {@link tremor.awakening.Outcomes} and
     * {@link tremor.awakening.Craters}, and the seeking before it (SPEC 8 AWAKENING) by the entity's mind
     * ({@link tremor.entity.TremorMind}).
     */
    public static final class Awakening {
        public final ForgeConfigSpec.IntValue seekSeconds;
        public final ForgeConfigSpec.DoubleValue catchDistance;
        public final ForgeConfigSpec.DoubleValue searchRadius;
        public final ForgeConfigSpec.DoubleValue radius;
        public final ForgeConfigSpec.IntValue buildupSeconds;
        public final ForgeConfigSpec.DoubleValue buildupDrag;
        public final ForgeConfigSpec.IntValue swallowTicks;
        public final ForgeConfigSpec.IntValue cooldownSeconds;
        public final ForgeConfigSpec.IntValue emergeTicks;
        public final ForgeConfigSpec.IntValue craterRadius;
        public final ForgeConfigSpec.IntValue craterDepth;
        public final ForgeConfigSpec.IntValue craterBlocksPerTick;
        public final ForgeConfigSpec.DoubleValue craterBudgetMillis;
        public final ForgeConfigSpec.IntValue craterSendTicks;
        public final ForgeConfigSpec.BooleanValue lethal;
        public final ForgeConfigSpec.BooleanValue spawnProtection;
        public final ForgeConfigSpec.EnumValue<tremor.awakening.AwakeningRules.OnCatch> onCatch;
        public final ForgeConfigSpec.EnumValue<tremor.awakening.AwakeningRules.KillThings> killThings;

        Awakening(ForgeConfigSpec.Builder b) {
            b.comment("The Awakening: at the top of its anger the entity seeks a player, and once it has",
                            "reached one it becomes the whole area around that player; the player escapes by leaving",
                            "the zone in time, or the ground swallows the player into the hollow")
                    .translation(KEY + "awakening").push("awakening");
            onCatch = b.comment("What a tremor does with a player it has caught (reached at the top of its anger, brought",
                            "to a huge one by its police, run down in a frenzy over a shard, pulled under by one lying",
                            "in wait). AWAKENING: the Awakening as described here: a zone round the player, time to get",
                            "out of it, then the ground swallows the player into the hollow. SWALLOW: no Awakening and",
                            "nothing to run from: the player is held at once, the tremor's hill runs over them and",
                            "swallows them straight into the hollow (a huge one's maw closes round them instead, and the",
                            "trial has them). KILL: no Awakening and",
                            "no hollow: the player is held, the hill runs over them, takes them in and they die inside",
                            "it (what becomes of their things: killThings), and the ground settles back as it was, with",
                            "no crater. With either the tremor then goes deep as after an Awakening (cooldownSeconds).",
                            "Mind with KILL: with no hollow there are no shards, so the resonant helmet, the geophone,",
                            "the seismograph, the hush charm and the muffled steps book cannot be crafted; resonance",
                            "arrows and the thumper still can. The lairs are not changed: their oil, their closing and",
                            "a node's catch still take players into the trial, where the belly gives their things",
                            "back. The shards' ritual is not changed either")
                    .translation(KEY + "awakening.onCatch")
                    .defineEnum("onCatch", tremor.awakening.AwakeningRules.OnCatch.AWAKENING);
            killThings = b.comment("With onCatch = KILL, what becomes of the things the killed player carried. BELLY: they",
                            "go into the creature's belly, as after a death in the hollow, and can be taken back in",
                            "the trial (a lair still leads there). DROP: they lie where the player died, as after any",
                            "death. GONE: they are destroyed. keepInventory and the curse of vanishing work as in",
                            "vanilla, and the experience falls where the player died with every value")
                    .translation(KEY + "awakening.killThings")
                    .defineEnum("killThings", tremor.awakening.AwakeningRules.KillThings.BELLY);
            seekSeconds = b.comment("At the top of its anger (AWAKENING) the entity goes for the sounds it hears,",
                            "faster than hunting, its anger held at the top; if it has reached nobody this long after",
                            "it got there, it calms down to HUNTING (halfway between behavior.huntAt and awakenAt) and",
                            "the anger decays again (seconds)")
                    .translation(KEY + "awakening.seekSeconds").defineInRange("seekSeconds", 35, 1, 600);
            // was reachDistance until 2.0: files of 1.4 hold 8 under that key, it is dropped on load and all get 3
            catchDistance = b.comment("The Awakening starts once the bump of the seeking entity is this close to a",
                            "player in survival mode (blocks, horizontally, and at most 5 blocks above or below the",
                            "feet) with nothing solid between them: its hill touches the player (a merged one's as",
                            "much farther as its hill is wider); the zone is around that player")
                    .translation(KEY + "awakening.catchDistance").defineInRange("catchDistance", 3.0, 1.0, 32.0);
            searchRadius = b.comment("The seeking entity searches only this far around the last sound it heard",
                            "(blocks; behavior.huntSearchRadius applies while hunting). So a player who makes a noise,",
                            "then gets quietly a little more than searchRadius + catchDistance (7) blocks away from",
                            "it before the entity is there, not toward the entity coming for it, and keeps still, is",
                            "not found; with nothing to go for the entity roams away from the players",
                            "(behavior.minWanderDistance)")
                    .translation(KEY + "awakening.searchRadius")
                    .defineInRange("searchRadius", BehaviorParams.defaults().seekSearchRadius(), 0.0, 64.0);
            radius = b.comment("Radius of the zone (blocks, horizontally) around where the player stood at the start")
                    .translation(KEY + "awakening.radius").defineInRange("radius", 32.0, 4.0, 128.0);
            buildupSeconds = b.comment("Time to get out of the zone before it closes (seconds); the last third is dark")
                    .translation(KEY + "awakening.buildupSeconds").defineInRange("buildupSeconds", 7, 1, 600);
            buildupDrag = b.comment("The ground grabs at the target's feet during the build-up: its movement speed and jump",
                            "strength are cut by up to this share, growing from 0 at the start to it at the end")
                    .translation(KEY + "awakening.buildupDrag").defineInRange("buildupDrag", 0.6, 0.0, 1.0);
            swallowTicks = b.comment("How long the hill rises under the rooted player before the screen goes dark",
                            "(ticks)")
                    .translation(KEY + "awakening.swallowTicks").defineInRange("swallowTicks", 50, 1, 600);
            cooldownSeconds = b.comment("After an Awakening the entity has gone deep: no natural spawn within 500",
                            "blocks of it for this long (seconds)")
                    .translation(KEY + "awakening.cooldownSeconds")
                    .defineInRange("cooldownSeconds", 3600, 0, 604800);
            emergeTicks = b.comment("After a victory: how long the hill at the swallow point rises (the first fifth)",
                            "and settles again, letting the player out (the rest; ticks); in between it stands while",
                            "the player is put into it and the screen comes back")
                    .translation(KEY + "awakening.emergeTicks").defineInRange("emergeTicks", 80, 1, 600);
            craterRadius = b.comment("After a defeat, and after an escape through the edge of the hollow, a real",
                            "crater opens where the player was swallowed: an irregular funnel with steep walls; its",
                            "radius (blocks, the rim up to a quarter nearer or farther by direction, so it reaches up",
                            "to 1.25 x the radius; 0 = no crater). It never takes blocks with a block entity, blocks of",
                            "#tremor:protected, unbreakable blocks or the spawn protection, nor lets a fluid in (the",
                            "fluid is plugged where it touches the crater)")
                    .translation(KEY + "awakening.craterRadius").defineInRange("craterRadius", 12, 0, 24);
            craterDepth = b.comment("Depth of the crater at its middle (blocks). At the surface it also takes all that",
                            "stands over it up to the top of the terrain (a hill, trees; 48 blocks over the swallow",
                            "point at most); deep under a roof (a cave, a mine) it cuts this far up, under the rest")
                    .translation(KEY + "awakening.craterDepth").defineInRange("craterDepth", 20, 1, 40);
            craterBlocksPerTick = b.comment("The crater caves in gradually, from the top down: at most this many blocks",
                            "are changed per tick")
                    .translation(KEY + "awakening.craterBlocksPerTick")
                    .defineInRange("craterBlocksPerTick", 120, 1, 10000);
            craterBudgetMillis = b.comment("Server time per tick for digging the craters, however many blocks that",
                            "is (milliseconds)")
                    .translation(KEY + "awakening.craterBudgetMillis")
                    .defineInRange("craterBudgetMillis", 2.0, 0.1, 50.0);
            craterSendTicks = b.comment("The players see a crater cave in this many ticks at a time: what it changed in",
                            "them reaches them at once, in one place of it, so their game redraws each piece of the",
                            "world there once, not every tick (their FPS while it is dug). 1: every tick")
                    .translation(KEY + "awakening.craterSendTicks")
                    .defineInRange("craterSendTicks", 2, 1, 10);
            lethal = b.comment("A defeat kills the player, whose things are hidden on the bottom of the crater (in",
                            "caches of rubble, some of them buried); false: the player comes out there alive,",
                            "keeping everything, but badly weakened")
                    .translation(KEY + "awakening.lethal").define("lethal", true);
            spawnProtection = b.comment("Whether the server's spawn protection (spawn-protection of server.properties, 16",
                            "blocks in single player) is spared: no crater there, nothing taken there for what it builds,",
                            "no leaves shaken down, no block broken by a stalactite (the tremor's or a stalactite",
                            "crawler's), no jukebox or block that sounds by itself broken. Off: a player who builds where",
                            "they were born is not safe either")
                    .translation(KEY + "awakening.spawnProtection").define("spawnProtection", false);
            b.pop();
        }
    }

    /**
     * The radius of the server's spawn protection (a square around the world spawn, as vanilla has it, in the
     * overworld) the tremor spares in {@code level}: 0 unless {@code awakening.spawnProtection} says so (the user).
     */
    public static int spawnProtection(net.minecraft.world.level.Level level) {
        return COMMON.awakening.spawnProtection.get() && level.getServer() != null
                && level.dimension() == net.minecraft.world.level.Level.OVERWORLD
                ? Math.max(0, level.getServer().getSpawnProtectionRadius()) : 0;
    }

    /** The ambush ({@link tremor.core.behavior.Ambush}): lying in wait for a player, and the quicksand. */
    public static final class Ambush {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.DoubleValue chance;
        public final ForgeConfigSpec.DoubleValue senseDistance;
        public final ForgeConfigSpec.DoubleValue triggerRadius;
        public final ForgeConfigSpec.IntValue lurkSeconds;
        public final ForgeConfigSpec.IntValue cooldownSeconds;
        public final ForgeConfigSpec.DoubleValue quicksandSeconds;
        public final ForgeConfigSpec.DoubleValue escapeSeconds;

        Ambush(ForgeConfigSpec.Builder b) {
            b.comment("The ambush: in ALERT or HUNTING, on a floor with at least four blocks of ground under it, the",
                            "entity may lie in wait for a player who is coming and does not see it: it stops, its bump",
                            "flat and wide, breathing; whoever steps onto it is pulled under into quicksand (the ground",
                            "turns into mud for a moment, and back), into a hollow of their own, and a mob sinks")
                    .translation(KEY + "ambush").push("ambush");
            enabled = b.comment("Whether the entity lies in wait at all")
                    .translation(KEY + "ambush.enabled").define("enabled", true);
            chance = b.comment("Chance that it lies in wait when it senses a player coming who does not see it; after",
                            "a no it tries again 10 seconds later")
                    .translation(KEY + "ambush.chance").defineInRange("chance", 0.35, 0.0, 1.0);
            senseDistance = b.comment("How far it senses a player coming (blocks, horizontally)")
                    .translation(KEY + "ambush.senseDistance").defineInRange("senseDistance", 20.0, 4.0, 64.0);
            triggerRadius = b.comment("Stepping this near the middle of where it lies springs it (blocks,",
                            "horizontally)")
                    .translation(KEY + "ambush.triggerRadius").defineInRange("triggerRadius", 3.5, 1.0, 8.0);
            lurkSeconds = b.comment("It gives up lying in wait after this long without a catch (seconds)")
                    .translation(KEY + "ambush.lurkSeconds").defineInRange("lurkSeconds", 40, 5, 600);
            cooldownSeconds = b.comment("After lying in wait (a catch or not) it does not again for this long (seconds)")
                    .translation(KEY + "ambush.cooldownSeconds").defineInRange("cooldownSeconds", 90, 0, 3600);
            quicksandSeconds = b.comment("How long the quicksand takes to pull a player under (seconds): slowly at",
                            "first; the eyes are under the ground about 70% of the way, the whole player a little later")
                    .translation(KEY + "ambush.quicksandSeconds")
                    .defineInRange("quicksandSeconds", 5.0, 1.0, 10.0);
            escapeSeconds = b.comment("For this long after stepping in a player may still get out of the quicksand",
                            "onto firm ground (the mud holds: only one who sprints and jumps off at once makes it);",
                            "then it holds the player (seconds)")
                    .translation(KEY + "ambush.escapeSeconds").defineInRange("escapeSeconds", 2.0, 0.0, 5.0);
            b.pop();
        }
    }

    /** The marks: the hollow harder for every time a tremor took the player ({@link tremor.hollow.Marks}). */
    public static final class Marks {
        public final ForgeConfigSpec.BooleanValue enabled;

        Marks(ForgeConfigSpec.Builder b) {
            b.comment("The marks: every time a tremor takes a player into the hollow they get a mark, and their hollow is",
                            "harder the more they have (the node farther, the walls faster, less time); a hushing charm",
                            "takes one off")
                    .translation(KEY + "marks").push("marks");
            enabled = b.comment("Whether marks are counted and make the hollow harder")
                    .translation(KEY + "marks.enabled").define("enabled", true);
            b.pop();
        }
    }

    /** The growth: a tremor grows with the played days of the player it hunts ({@link tremor.core.behavior.Growth}). */
    public static final class Growth {
        public final ForgeConfigSpec.BooleanValue enabled;

        Growth(ForgeConfigSpec.Builder b) {
            b.comment("The growth: the tremor grows with the days the player it hunts has played (the game's own",
                            "play time, 20 minutes a day, kept over a death; with nobody hunted, the least grown of the",
                            "players within 96 blocks), from the first hour as ever to the fifth level from day 35: it",
                            "searches longer, cools slower, calls sooner, hears quieter steps when calm, is fooled by a",
                            "thrown thing once only, leaves more listeners and catches from farther. On the calm",
                            "difficulty it stops at the second level")
                    .translation(KEY + "growth").push("growth");
            enabled = b.comment("Whether the tremor grows. Off: it is as it always was, whoever it hunts")
                    .translation(KEY + "growth.enabled").define("enabled", true);
            b.pop();
        }
    }

    /** Echolocation: the ring of a frozen tremor finds what stands on the ground ({@code tremor.entity.Echo}). */
    public static final class Echo {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.DoubleValue range;
        public final ForgeConfigSpec.DoubleValue speed;
        public final ForgeConfigSpec.IntValue rings;

        Echo(ForgeConfigSpec.Builder b) {
            b.comment("Echolocation: the ring a frozen tremor sends through the ground gives an echo back from whatever",
                            "stands on the ground where it passes, a rough fix (a player clearly, a mob faintly); not one",
                            "in the air just then (a jump), in water, or on wool or a carpet")
                    .translation(KEY + "echo").push("echo");
            enabled = b.comment("Whether the ring finds anyone")
                    .translation(KEY + "echo.enabled").define("enabled", true);
            range = b.comment("How far its front runs (blocks); the ring is seen out to some 33")
                    .translation(KEY + "echo.range").defineInRange("range", 32.0, 2.0, 64.0);
            speed = b.comment("How fast its front runs (blocks per second): as the ring is seen by default")
                    .translation(KEY + "echo.speed").defineInRange("speed", 6.0, 1.0, 40.0);
            rings = b.comment("Rings a tremor sends one after another while they find nobody and it hears nothing,",
                            "drawing in before each")
                    .translation(KEY + "echo.rings").defineInRange("rings", 3, 1, 6);
            b.pop();
        }
    }

    /** The call: a tremor long hunting calls one more ({@code tremor.entity.Summons}). */
    public static final class Summon {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.DoubleValue afterSeconds;
        public final ForgeConfigSpec.DoubleValue quietSeconds;

        Summon(ForgeConfigSpec.Builder b) {
            b.comment("The call: a tremor that has hunted (or sought) this long in a row without taking anyone stands,",
                            "calls with a long low sound and a wide slow ring, and one more tremor comes and flows into",
                            "it; again after as long, until it is huge")
                    .translation(KEY + "summon").push("summon");
            enabled = b.comment("Whether a tremor long hunting calls")
                    .translation(KEY + "summon.enabled").define("enabled", true);
            afterSeconds = b.comment("Seconds at HUNTING or above in a row before it calls (and between calls)")
                    .translation(KEY + "summon.afterSeconds").defineInRange("afterSeconds", 45.0, 5.0, 3600.0);
            quietSeconds = b.comment("The count holds (not lost) while the tremor has heard nothing for longer than this,",
                            "and runs on when it hears again: slipping away quietly stops the call")
                    .translation(KEY + "summon.quietSeconds").defineInRange("quietSeconds", 8.0, 1.0, 600.0);
            b.pop();
        }
    }

    /** The listeners ({@link tremor.entity.Listeners}). */
    public static final class Listeners {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.IntValue count;
        public final ForgeConfigSpec.IntValue lifetimeSeconds;
        public final ForgeConfigSpec.DoubleValue hearingRange;
        public final ForgeConfigSpec.DoubleValue hearingFactor;
        public final ForgeConfigSpec.DoubleValue signalSpeed;

        Listeners(ForgeConfigSpec.Builder b) {
            b.comment("Listeners: small still mounds a tremor leaves where it lost the player it hunted. Hearing a player",
                            "near, one sends a signal along the ground to its tremor (wool or a carpet on the way soaks",
                            "it up); wool or a carpet over one deafens it, breaking its block kills it")
                    .translation(KEY + "listeners").push("listeners");
            enabled = b.comment("Whether a tremor leaves listeners")
                    .translation(KEY + "listeners.enabled").define("enabled", true);
            count = b.comment("It leaves 1 to this many where it lost the player, and keeps at most this many")
                    .translation(KEY + "listeners.count").defineInRange("count", 3, 0, 8);
            lifetimeSeconds = b.comment("A listener sinks away after this long (seconds)")
                    .translation(KEY + "listeners.lifetimeSeconds").defineInRange("lifetimeSeconds", 240, 10, 3600);
            hearingRange = b.comment("How far a listener hears (blocks)")
                    .translation(KEY + "listeners.hearingRange").defineInRange("hearingRange", 12.0, 2.0, 48.0);
            hearingFactor = b.comment("How much better than a tremor a listener hears what reaches it")
                    .translation(KEY + "listeners.hearingFactor").defineInRange("hearingFactor", 1.5, 0.1, 20.0);
            signalSpeed = b.comment("How fast the signal runs along the ground to the tremor (blocks per second): the",
                            "time a player has to stop it")
                    .translation(KEY + "listeners.signalSpeed").defineInRange("signalSpeed", 7.0, 1.0, 40.0);
            b.pop();
        }
    }

    /** The stalactite crawlers ({@link tremor.entity.StalactiteCrawlers}). */
    public static final class Stalactites {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.DoubleValue spawnChance;
        public final ForgeConfigSpec.IntValue maxNearPlayer;
        public final ForgeConfigSpec.DoubleValue hearingRange;
        public final ForgeConfigSpec.DoubleValue hearingFactor;
        public final ForgeConfigSpec.DoubleValue speed;
        public final ForgeConfigSpec.IntValue crackleTicks;
        public final ForgeConfigSpec.IntValue cooldownSeconds;
        public final ForgeConfigSpec.IntValue lightLevel;
        public final ForgeConfigSpec.DoubleValue damage;

        Stalactites(ForgeConfigSpec.Builder b) {
            b.comment("Stalactite crawlers: small creatures of their own on the ceilings of dark caves. Hearing a",
                            "player under them they creep along the ceiling to over them, crackle for a moment and drop",
                            "stalactites. Light keeps them off; breaking the block one is in kills it")
                    .translation(KEY + "stalactites").push("stalactites");
            enabled = b.comment("Whether they come by themselves near players underground (the command still makes them)")
                    .translation(KEY + "stalactites.enabled").define("enabled", true);
            spawnChance = b.comment("Chance every 5 seconds that one comes near a player underground")
                    .translation(KEY + "stalactites.spawnChance").defineInRange("spawnChance", 0.03, 0.0, 1.0);
            maxNearPlayer = b.comment("No more come while this many are within 48 blocks of the player")
                    .translation(KEY + "stalactites.maxNearPlayer").defineInRange("maxNearPlayer", 1, 0, 16);
            hearingRange = b.comment("How far one hears (blocks)")
                    .translation(KEY + "stalactites.hearingRange").defineInRange("hearingRange", 24.0, 4.0, 64.0);
            hearingFactor = b.comment("How much better than a tremor one hears what reaches it")
                    .translation(KEY + "stalactites.hearingFactor").defineInRange("hearingFactor", 2.0, 0.1, 20.0);
            speed = b.comment("How fast one creeps along the ceiling (blocks per second)")
                    .translation(KEY + "stalactites.speed").defineInRange("speed", 2.0, 0.2, 10.0);
            crackleTicks = b.comment("How long one crackles over the sound before it drops (ticks, a little more by",
                            "chance): the time to jump away")
                    .translation(KEY + "stalactites.crackleTicks").defineInRange("crackleTicks", 16, 0, 100);
            cooldownSeconds = b.comment("After a drop one hangs there bulging, deaf, for this long (seconds)")
                    .translation(KEY + "stalactites.cooldownSeconds").defineInRange("cooldownSeconds", 8, 0, 120);
            lightLevel = b.comment("Light from this level on keeps them off: they never go there and sink away from it")
                    .translation(KEY + "stalactites.lightLevel").defineInRange("lightLevel", 8, 1, 15);
            damage = b.comment("Damage of a stalactite that falls on someone (scaled by the difficulty)")
                    .translation(KEY + "stalactites.damage").defineInRange("damage", 6.0, 0.0, 40.0);
            b.pop();
        }
    }

    /** The trial: the wasteland, the Depth and its tunnels, the belly's ending ({@code tremor.depth.TrialRules}). */
    public static final class Trial {
        public final ForgeConfigSpec.BooleanValue realDeath;

        Trial(ForgeConfigSpec.Builder b) {
            b.comment("The trial: the wasteland, the Depth and its tunnels, the belly's ending")
                    .translation(KEY + "trial").push("trial");
            realDeath = b.comment("Whether being taken in the trial (by the wave, the Depth's creature, the oil) is the",
                            "game's own death of the player: what they carry goes into the belly's store and waits for",
                            "them in the lamp room on their next run, and only a totem of undying saves. Off (for",
                            "testing): being taken sends the player home unharmed, running out of air too")
                    .translation(KEY + "trial.realDeath").define("realDeath", true);
            b.pop();
        }
    }

    /** Players speaking in Simple Voice Chat, if it is installed ({@link tremor.hearing.Voices}). */
    public static final class Voice {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.DoubleValue loudness;
        public final ForgeConfigSpec.DoubleValue whisperFactor;
        public final ForgeConfigSpec.DoubleValue quietDb;
        public final ForgeConfigSpec.DoubleValue loudDb;

        Voice(ForgeConfigSpec.Builder b) {
            b.comment("Simple Voice Chat, if it is installed: the entity hears players speak, as a vibration in the",
                            "ground under them, the louder the voice the louder (it hears through the ground like a step)")
                    .translation(KEY + "voice").push("voice");
            enabled = b.comment("Whether it hears players speak at all")
                    .translation(KEY + "voice.enabled").define("enabled", true);
            loudness = b.comment("How loud the loudest voice is (a sprinting step is 8, a walking one about 4)")
                    .translation(KEY + "voice.loudness").defineInRange("loudness", 8.0, 0.0, 100.0);
            whisperFactor = b.comment("A whisper (the voice chat's whisper mode) is this share of that")
                    .translation(KEY + "voice.whisperFactor").defineInRange("whisperFactor", 0.3, 0.0, 1.0);
            quietDb = b.comment("A voice at this level or quieter is not heard (dBFS: 0 is the loudest a microphone",
                            "gives)")
                    .translation(KEY + "voice.quietDb").defineInRange("quietDb", -50.0, -100.0, 0.0);
            loudDb = b.comment("A voice at this level or louder is as loud as it gets (dBFS)")
                    .translation(KEY + "voice.loudDb").defineInRange("loudDb", -15.0, -100.0, 0.0);
            b.pop();
        }
    }

    /** Upper bound of the conductivity samples per vibration (performance, SPEC 16). */
    public static final int MAX_HEARING_SAMPLES = 128;

    /** How the deformation is drawn. */
    public enum Style {
        /** SPEC 6.3: whole block copies shifted along the normal, the gap filled with more copies. */
        BLOCKS,
        /** Every vertex shifted by the height at that vertex: one smooth continuous mound. */
        WARP;

        public Component getTranslatedName() {
            return Component.translatable(KEY + "render.style." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** How a finger of the grip on a world lair's heart ends once it is broken away (a switch to compare the two). */
    public enum GripEnding {
        /** It dies into the cave's own stone where it stands, its tip snapping off the heart; the stone claw stays. */
        PETRIFY,
        /** It convulses, lets go of the heart, whips back and is dragged slowly into its root; the floor tears and settles over a wound oozing oil. */
        RECOIL,
        /** Its light dies, it dries from the tip down, cracks, and falls apart in pieces that the oil floor swallows. */
        WITHER;

        public Component getTranslatedName() {
            return Component.translatable(KEY + "effects.gripEnding." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** One switch for weaker computers: scales the work of the client's effects (see {@link Client#quality}). */
    public enum Quality {
        /** A third of the block copies, half the distance, no fine tremble, no dust; a quarter of what a pack shows past our fog. */
        LOW(0.3, 0.5, false, false, 0.25, 0.85),
        /** Two thirds of the block copies, three quarters of the distance; half of what a pack shows past our fog. */
        MEDIUM(0.65, 0.75, true, true, 0.5, 0.925),
        /** As configured. */
        HIGH(1, 1, true, true, 1, 1);

        final double blocks;
        final double distance;
        final boolean jitter;
        final boolean dust;
        /**
         * Of what is drawn past where the mod's own fog would end, where a shader pack's own thinner fog lets it be seen
         * (the Depth's creature, the hollow's parts), the share drawn.
         */
        final double packFar;
        /** How far the Depth's creature is drawn in its water's own fog, of the sight: its last stretch is mostly fog. */
        final double creatureFog;

        Quality(double blocks, double distance, boolean jitter, boolean dust, double packFar, double creatureFog) {
            this.blocks = blocks;
            this.distance = distance;
            this.jitter = jitter;
            this.dust = dust;
            this.packFar = packFar;
            this.creatureFog = creatureFog;
        }

        public Component getTranslatedName() {
            return Component.translatable(KEY + "render.quality." + name().toLowerCase(Locale.ROOT));
        }
    }

    public static final class Client {
        public final ForgeConfigSpec.IntValue maxDeformedBlocks;
        public final ForgeConfigSpec.IntValue awakeningMaxBlocks;
        public final ForgeConfigSpec.IntValue renderDistance;
        public final ForgeConfigSpec.IntValue depthCreatureDistance;
        public final ForgeConfigSpec.BooleanValue jitter;
        public final ForgeConfigSpec.EnumValue<Style> style;
        public final ForgeConfigSpec.BooleanValue ripple;
        public final ForgeConfigSpec.DoubleValue rippleAmplitude;
        public final ForgeConfigSpec.BooleanValue rippleDust;
        public final ForgeConfigSpec.DoubleValue hollowFogDistance;
        public final ForgeConfigSpec.BooleanValue hollowSigns;
        public final ForgeConfigSpec.BooleanValue hollowPulsePaint;
        public final ForgeConfigSpec.BooleanValue hollowWave;
        public final ForgeConfigSpec.BooleanValue hollowVein;
        public final ForgeConfigSpec.BooleanValue seamCubic;
        public final ForgeConfigSpec.BooleanValue hangUpsideDown;
        public final ForgeConfigSpec.BooleanValue hints;
        public final ForgeConfigSpec.BooleanValue spotHints;
        public final ForgeConfigSpec.BooleanValue skipButton;
        public final ForgeConfigSpec.EnumValue<GripEnding> gripEnding;
        public final ForgeConfigSpec.BooleanValue packWaterFog;
        public final ForgeConfigSpec.IntValue vineReach;
        public final ForgeConfigSpec.IntValue vineDistance;
        public final ForgeConfigSpec.DoubleValue rustleVolume;
        public final ForgeConfigSpec.DoubleValue silenceFloor;
        public final ForgeConfigSpec.DoubleValue heartbeatVolume;
        public final ForgeConfigSpec.DoubleValue humVolume;
        public final ForgeConfigSpec.DoubleValue pullVolume;
        public final ForgeConfigSpec.EnumValue<Quality> quality;
        public final ForgeConfigSpec.IntValue filmFogDistance;
        public final ForgeConfigSpec.IntValue filmRopeDistance;

        /** Block copies drawn per frame at most, by the quality. */
        public int deformedBlocks() {
            return (int) Math.round(maxDeformedBlocks.get() * quality.get().blocks);
        }

        /** The same while the ground of an Awakening zone is drawn, by the quality. */
        public int awakeningBlocks() {
            return (int) Math.round(awakeningMaxBlocks.get() * quality.get().blocks);
        }

        /** Distance the deformation is drawn within, by the quality. */
        public double deformationDistance() {
            return renderDistance.get() * quality.get().distance;
        }

        /** How far round the player the wasteland's wave is drawn, of {@code full} (its reach on HIGH), by the quality. */
        public double wastelandReach(double full) {
            return full * quality.get().distance;
        }

        /** Block copies the wasteland's wave may draw in a frame, of {@code full} (its bound on HIGH), by the quality. */
        public int wastelandBlocks(int full) {
            return (int) Math.round(full * quality.get().blocks);
        }

        /** Of {@code full} pieces drawn on HIGH (a swarm's blocks), how many the quality draws. */
        public int pieces(int full) {
            return (int) Math.round(full * quality.get().blocks);
        }

        /** How far something is drawn, of {@code full} (its reach on HIGH, blocks), by the quality. */
        public double nearer(double full) {
            return full * quality.get().distance;
        }

        /**
         * How far something is drawn under a shader pack's own fog, where it shows past the end of the mod's fog
         * ({@code ours}, blocks) out to {@code pack} on HIGH: LOW and MEDIUM draw a quarter and a half of the way past.
         */
        public double packFar(double ours, double pack) {
            return ours + (pack - ours) * quality.get().packFar;
        }

        /** How far the Depth's creature is drawn in the mod's own water fog, of the sight, by the quality. */
        public double creatureFog() {
            return quality.get().creatureFog;
        }

        /** The strands of the vine set down as a carpet reach this far (blocks): {@code effects.vineReach}, by the quality. */
        public int vineStrands() {
            return (int) (vineReach.get() * quality.get().distance);
        }

        /** Whether the fine tremble of the ground is drawn (never on LOW). */
        public boolean drawJitter() {
            return jitter.get() && quality.get().jitter;
        }

        /** Whether the ripples throw up dust (never on LOW). */
        public boolean drawDust() {
            return rippleDust.get() && quality.get().dust;
        }

        /** Whether the Depth's oil comes over the rock as blots (never on LOW: each face of rock it takes darkens whole). */
        public boolean oilBlots() {
            return quality.get() != Quality.LOW;
        }

        Client(ForgeConfigSpec.Builder b) {
            b.comment("Rendering quality of the ground deformation").translation(KEY + "render").push("render");
            quality = b.comment("One switch for weaker computers: LOW draws a third of the block copies within half the",
                            "distance, with no fine tremble and no dust; MEDIUM two thirds within three quarters;",
                            "HIGH everything as set below. So too the wasteland's wave and the ring round its lake:",
                            "drawn within half or three quarters of the distance HIGH draws them at, with a third or",
                            "two thirds of the copies. LOW and MEDIUM draw lighter elsewhere too: the Depth's creature",
                            "not as far where its water's fog all but hides it (to 85 or 92.5 % of the sight; under a",
                            "shader pack's own fog a quarter or half of the way past the sight, out to twice which HIGH",
                            "draws it), a third or two thirds of the blocks of the whirl in its maw and fewer teeth",
                            "round it (its middle row left out, on LOW a third fewer round each row); the hollow's",
                            "parts under a shader pack a quarter or half of the way past where its dark ends; the strands",
                            "of a vine carpet half or three quarters as long. The oil's blots creeping over the rock in the",
                            "Depth's tunnels: MEDIUM draws them three quarters as far, LOW none at all (each face of rock",
                            "the oil takes darkens whole and smoothly instead)")
                    .translation(KEY + "render.quality").defineEnum("quality", Quality.HIGH);
            maxDeformedBlocks = b.comment("Upper bound of block copies drawn per frame; the rest is skipped")
                    .translation(KEY + "render.maxDeformedBlocks").defineInRange("maxDeformedBlocks", 1500, 0, 500000);
            awakeningMaxBlocks = b.comment("The same bound while the ground of an Awakening zone is drawn,",
                            "where all of it in view breathes; the nearest is kept, and it lowers smoothly towards",
                            "where the bound cuts it off")
                    .translation(KEY + "render.awakeningMaxBlocks")
                    .defineInRange("awakeningMaxBlocks", 4000, 0, 40000);
            renderDistance = b.comment("Deformation further than this from the camera (blocks) is not drawn")
                    .translation(KEY + "render.renderDistance").defineInRange("renderDistance", 128, 16, 512);
            depthCreatureDistance = b.comment("How far off the Depth's creature is drawn (blocks): 0 = as far as one",
                            "sees in its water (twice that in a shader pack's own fog); nearer for weaker computers,",
                            "farther for a film (far costs frames)")
                    .translation(KEY + "render.depthCreatureDistance")
                    .defineInRange("depthCreatureDistance", 0, 0, 1000);
            jitter = b.comment("Draw the fine tremble of the ground (noise term of the shape)")
                    .translation(KEY + "render.jitter").define("jitter", true);
            style = b.comment("blocks: whole block copies pushed out, the gap filled with more copies;",
                            "warp: every vertex moved by the height at that vertex, a smooth mound")
                    .translation(KEY + "render.style").defineEnum("style", Style.BLOCKS);
            b.pop();

            b.comment("Visible effects of the entity's behaviour")
                    .translation(KEY + "effects").push("effects");
            ripple = b.comment("Draw the ripple that runs over the ground around an alerted entity")
                    .translation(KEY + "effects.ripple").define("ripple", true);
            rippleAmplitude = b.comment("Height of the ripple around a bump of full height (shape.amplitude), blocks",
                            "(0 = off); it is lower around a lower bump and gone while the bump dives")
                    .translation(KEY + "effects.rippleAmplitude")
                    .defineInRange("rippleAmplitude", RippleParams.defaults().amplitude(), 0.0, 1.0);
            rippleDust = b.comment("Kick up a little dust of the ground along the front of the ripples while they are",
                            "drawn (around an alerted entity, the rings of steps in an Awakening and the rings of the",
                            "node in the hollow, there with a few faint glints where it is too dark to see dust); half",
                            "as much with the Particles video setting at Decreased, none at Minimal")
                    .translation(KEY + "effects.rippleDust").define("rippleDust", true);
            hollowFogDistance = b.comment("In the hollow a black fog hides everything further than this",
                            "(blocks); it starts about a tenth of the way out and closes in a little as the hollow",
                            "closes. Night vision does not lift it. The rings of the node and the heaving ground are",
                            "drawn only about as far as this (at most 20 blocks)")
                    .translation(KEY + "effects.hollowFogDistance")
                    .defineInRange("hollowFogDistance", 5.5, 2.0, 32.0);
            hollowSigns = b.comment("In the hollow, signs of the ways out for one who pays attention: the beats of the",
                            "node run along the passages from it (walk against them to reach it), and the dust drifts",
                            "into the mouth of the escape tunnel on a faint draught. Off: the hollow as it was before",
                            "2.0, every beat's ring moving all the ground round straight out from its heart")
                    .translation(KEY + "effects.hollowSigns").define("hollowSigns", true);
            hollowPulsePaint = b.comment("With the signs on, each beat's light is also painted on the floor of the passages",
                            "as red pixels (off: the wave of the ground alone shows the way)")
                    .translation(KEY + "effects.hollowPulsePaint").define("hollowPulsePaint", false);
            hollowWave = b.comment("With the signs on, each beat also sends a wave of the ground along the passages",
                            "(the blocks lift and settle as it passes; off: the ground only heaves slowly by itself)")
                    .translation(KEY + "effects.hollowWave").define("hollowWave", false);
            hints = b.comment("Short hints over the hotbar the first time in a game one meets the hollow, a lair's raid and",
                            "its escape, for a player who has read nothing about the mod")
                    .translation(KEY + "effects.hints").define("hints", false);
            spotHints = b.comment("Hints at the very spot: where to strike and with what (the tool you carry nearest to hand",
                            "in a ring of a segment a strike), where to throw a thing, where to go. Shown the first time",
                            "you meet a thing that needs it, and again when you stay by it a while without doing it",
                            "(remembered for each player in config/tremor-hints.properties: a thing once done no longer",
                            "shows at first sight)")
                    .translation(KEY + "effects.spotHints").define("spotHints", true);
            skipButton = b.comment("Show the button of the key that skips the Depth's first frame (shown two seconds as the",
                            "skip becomes there, and while the key is held); off, the key still skips")
                    .translation(KEY + "effects.skipButton").define("skipButton", true);
            hollowVein = b.comment("With the signs on, the creature's web lies over every passage of the hollow, denser",
                            "near a heart; each heart's beat runs out through it, so the way shows only in where the",
                            "light comes from")
                    .translation(KEY + "effects.hollowVein").define("hollowVein", true);
            seamCubic = b.comment("The membrane of flesh across a way in the hollow (the seam) drawn as little cubes, slabs a",
                            "texel square (the owner, 2026-11-29: the cubic seam by default, the other one a choice in the",
                            "settings); off: a smooth flat sheet. Only the drawing changes")
                    .translation(KEY + "effects.seamCubic").define("seamCubic", true);
            hangUpsideDown = b.comment("Hung head down by a main nest's vine, one's own first person view turns upside down with",
                            "the body, eased in and out (the owner, 2026-12-03); the mouse works as always, so against the",
                            "screen up and down and left and right go the other way. Off: the view stays upright")
                    .translation(KEY + "effects.hangUpsideDown").define("hangUpsideDown", true);
            gripEnding = b.comment("How a tentacle of the grip on a world lair's heart ends once it is broken away: petrify:",
                            "it dies into the cave's own stone where it stands, its light going out, its tip snapping off",
                            "the heart, and the stone claw stays; recoil (a spare): it convulses, lets go of the heart,",
                            "whips back and is dragged slowly down into its root, the floor round it tearing up and",
                            "settling over a raw wound that oozes oil; wither (a spare): its light dies, it dries from the",
                            "tip down, cracks along its length and falls apart in pieces that sink into the oil floor")
                    .translation(KEY + "effects.gripEnding").defineEnum("gripEnding", GripEnding.PETRIFY);
            packWaterFog = b.comment("Under a shader pack, lay the mod's own fog over the Depth's water as well: none close",
                            "by, all of it toward the edge of sight, so the creature's far side is never seen being drawn",
                            "in. Off: only the pack's own water fog. The black inside the oil is laid either way; without",
                            "a shader pack this changes nothing")
                    .translation(KEY + "effects.packWaterFog").define("packWaterFog", false);
            vineReach = b.comment("How far the strands of the lair's vine set down as a carpet crawl out over the blocks",
                            "round it, like tentacles from where it was set (blocks along them, over the faces as they lie,",
                            "round corners and steps); thin as the lair's own vine. Only drawn: 0 keeps it on its own faces")
                    .translation(KEY + "effects.vineReach").defineInRange("vineReach", 6, 0, 8);
            vineDistance = b.comment("How far off the lair's vine set down as a carpet is drawn (blocks)")
                    .translation(KEY + "effects.vineDistance").defineInRange("vineDistance", 48, 16, 128);
            b.pop();

            b.comment("Sounds of the entity").translation(KEY + "sound").push("sound");
            rustleVolume = b.comment("Volume of the rustle of the moving bump (1 = normal, 0 = silent). Above 1 it is",
                            "louder than the other hostile sounds, but at most at full volume: that only counts while",
                            "the Hostile Creatures volume is below 100%")
                    .translation(KEY + "sound.rustleVolume").defineInRange("rustleVolume", 1.0, 0.0, 2.0);
            silenceFloor = b.comment("Inside the zone of an Awakening every sound of the world (mobs, weather, blocks,",
                            "music) fades to this share of its volume over 3 s, and comes back once you are out.",
                            "The music plays on through it. 0 = complete silence, 1 = no silence; the menu",
                            "and the mod's own sounds stay, and so may sound loops of other mods")
                    .translation(KEY + "sound.silenceFloor").defineInRange("silenceFloor", 0.05, 0.0, 1.0);
            heartbeatVolume = b.comment("Volume of the heartbeat heard inside the zone of an Awakening; it starts at",
                            "40% of this and quickens and grows to all of it as the zone closes (0 = off). In the",
                            "hollow the heartbeat comes from the node: louder near it and as the hollow closes, and",
                            "never quieter than about a fifth of this far off; the ring of a beat thumps faintly",
                            "under you as it passes")
                    .translation(KEY + "sound.heartbeatVolume").defineInRange("heartbeatVolume", 0.8, 0.0, 1.0);
            humVolume = b.comment("Volume of the low hum of the ground inside the zone of an Awakening and in the",
                            "hollow; it starts at 35% of this and swells to all of it as the zone (the hollow) closes",
                            "(0 = off)")
                    .translation(KEY + "sound.humVolume").defineInRange("humVolume", 0.7, 0.0, 1.0);
            pullVolume = b.comment("Volume of the squelch of the soft ground of the hollow pulling you in; it starts",
                            "at 40% of this and grows to all of it the deeper you sink (0 = off)")
                    .translation(KEY + "sound.pullVolume").defineInRange("pullVolume", 0.8, 0.0, 1.0);
            b.pop();

            b.comment("For filming the Depth, a replay's playback too; 0 leaves each as it is in play")
                    .translation(KEY + "film").push("film");
            filmFogDistance = b.comment("How far one sees in the Depth's water (blocks); 0 = as far as the scene",
                            "itself lets one see. The creature and the rope are drawn at least this far")
                    .translation(KEY + "film.fogDistance").defineInRange("fogDistance", 0, 0, 1000);
            filmRopeDistance = b.comment("How far off the route's rope and its lanterns are drawn (blocks); 0 = a",
                            "little past where one sees")
                    .translation(KEY + "film.ropeDistance").defineInRange("ropeDistance", 0, 0, 1000);
            b.pop();
        }
    }

    public static final Common COMMON;
    public static final ForgeConfigSpec COMMON_SPEC;
    public static final Client CLIENT;
    public static final ForgeConfigSpec CLIENT_SPEC;

    static {
        ForgeConfigSpec.Builder common = new ForgeConfigSpec.Builder();
        COMMON = new Common(common);
        COMMON_SPEC = common.build();
        ForgeConfigSpec.Builder client = new ForgeConfigSpec.Builder();
        CLIENT = new Client(client);
        CLIENT_SPEC = client.build();
    }
}
