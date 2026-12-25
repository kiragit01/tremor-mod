package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import tremor.core.behavior.DespawnClock;
import tremor.core.behavior.Mass;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.motion.Crawler;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;

import java.util.Locale;

/**
 * Server-side state of the entity (SPEC 4). Not a vanilla {@code Entity}: it lives in {@link TremorSavedData} and is
 * driven by a {@link TremorRuntime}. Its position is a point on the skin of the world (the centre of a surface voxel
 * while standing). The route itself is not saved; an entity loaded with a target plans a new one.
 */
public final class TremorEntity {
    /** Highest anger (SPEC 8). */
    public static final float MAX_ANGER = 100;

    /**
     * The last sound the entity heard (SPEC 4 {@code lastHeard}, 7.3).
     *
     * @param position  where the vibration entered the ground
     * @param gameTime  when
     * @param perceived how loud it was at the entity
     * @param event     what made it ({@code step}, {@code fall}, {@code item_land}...)
     */
    public record Heard(Vec3 position, long gameTime, double perceived, String event) {
    }

    /** Who chose the target. */
    public enum TargetKind {
        /** {@code /tremor goto}: sounds do not replace it until it is reached or cancelled. */
        MANUAL,
        /** A heard sound (SPEC 7.3) the stage behaviour goes after (SPEC 8: investigate, creep, hunt). */
        SOUND,
        /** A wander leg (SPEC 5.6) or a search leg around a lost sound (SPEC 8 HUNTING). */
        ROAM
    }

    private final int instance;
    private final boolean natural;
    private final Crawler crawler;
    private final EntityParams params;
    private float anger;
    private Stage stage = Stage.DORMANT;
    private BlockPos target;
    private TargetKind targetKind;
    private Heard lastHeard;
    private boolean aiEnabled = true;
    /** In a frenzy over a dropped shard ({@link Frenzy}): not saved, the brain idle, much faster and taller. */
    private boolean frenzy;
    private tremor.core.behavior.Trait trait;
    private boolean leaving;
    private boolean absorbed;
    private final DespawnClock despawnClock;
    /** How many tremors it is ({@link Mass}): 1 until it joins with another. Saved. */
    private int mass = 1;
    /** The mass it came with ({@link tremor.core.behavior.Growth#bornMass}): calm, it divides down to this. Saved. */
    private int born = 1;
    /** The mass its hill is drawn at, easing from {@link #massFrom} to {@link #massTo} since {@link #massSince}. */
    private double shownMass = 1, massFrom = 1, massTo = 1;
    private long massSince;
    /** How long that easing takes (game ticks): {@link Mass#FLOW_TICKS} unless {@link #easeMass} was told another. */
    private int massTicks = Mass.FLOW_TICKS;
    /**
     * Shared by tremors that divided from one another (the instance of the first that divided), 0 for none: they are
     * one being and do not keep apart (Joining). Saved.
     */
    private int brood;
    /**
     * Let out of a trap's node (a burst or a spill, {@link Traps}): a cleansed place does not send it away (the owner,
     * 2026-11-22: those let out of a node by a lair he had won sank away at once). Saved.
     */
    private boolean released;
    /**
     * Came up by itself while the entity was young (spawn.smoothStart, {@code tremor.spawn.NaturalSpawner#reluctance}):
     * reluctant to climb, it hears what is above the height the entity has risen to only faintly. Saved.
     */
    private boolean young;
    /**
     * The huge tremor that emitted it, as its police ({@link Police}), 0 for none; set back to 0 once that one is gone,
     * and it is an ordinary tremor. Saved.
     */
    private int parent;
    /** Game time since which it has been calm (DORMANT and free), or -1; it divides after a while (Joining). Not saved. */
    long calmSince = -1;
    /**
     * Its top speed while it flows into another (blocks a second, Joining): so slow that it arrives as its hill is
     * gone, never sooner, else the two hills stack into a tower. Not saved.
     */
    double speedCap = Double.POSITIVE_INFINITY;

    /**
     * A new entity standing at {@code position} (a surface voxel centre) with the surface normal there.
     *
     * @param normal  a zero normal is replaced by straight up
     * @param natural spawned by the world rather than by a command; only such an entity despawns by itself (SPEC 11)
     */
    public TremorEntity(int instance, Vec3 position, Vec3 normal, boolean natural) {
        this(instance, natural, new Crawler(position, orUp(normal)), new EntityParams(), new DespawnClock());
    }

    private TremorEntity(int instance, boolean natural, Crawler crawler, EntityParams params,
                         DespawnClock despawnClock) {
        this.instance = instance;
        this.natural = natural;
        this.crawler = crawler;
        this.params = params;
        this.despawnClock = despawnClock;
    }

    /** Changes whenever an entity is (re)spawned in the dimension. */
    public int instance() {
        return instance;
    }

    /** Spawned by the world, not by {@code /tremor spawn}: it despawns by itself (SPEC 11). */
    public boolean natural() {
        return natural;
    }

    public Crawler crawler() {
        return crawler;
    }

    /** Per-entity shape and movement parameters. */
    public EntityParams params() {
        return params;
    }

    public float anger() {
        return anger;
    }

    /** Clamped to [0, {@link #MAX_ANGER}]. */
    public void setAnger(float anger) {
        this.anger = Math.max(0, Math.min(MAX_ANGER, anger));
    }

    public Stage stage() {
        return stage;
    }

    public void setStage(Stage stage) {
        this.stage = stage;
    }

    /** The surface node the entity is heading for, or null. */
    public BlockPos target() {
        return target;
    }

    /** Who chose the target; null when there is none. */
    public TargetKind targetKind() {
        return target == null ? null : targetKind;
    }

    /** Sets the target and who chose it (a null kind counts as manual); a null target clears both. */
    public void setTarget(BlockPos target, TargetKind kind) {
        this.target = target == null ? null : target.immutable();
        this.targetKind = target == null ? null : kind != null ? kind : TargetKind.MANUAL;
    }

    /** Moves the target (snapped again), keeping who chose it; null clears it. */
    public void setTarget(BlockPos target) {
        setTarget(target, targetKind);
    }

    /** Null until the entity has heard something. */
    public Heard lastHeard() {
        return lastHeard;
    }

    public void setLastHeard(Heard lastHeard) {
        this.lastHeard = lastHeard;
    }

    /** Whether it is in a frenzy over a dropped shard ({@link Frenzy}); not saved. */
    public boolean frenzy() {
        return frenzy;
    }

    public void setFrenzy(boolean frenzy) {
        this.frenzy = frenzy;
    }

    /** Its trait, by its number ({@link tremor.core.behavior.Trait#of}), or the one {@code /tremor trait} gave it. */
    public tremor.core.behavior.Trait trait() {
        return trait != null ? trait : tremor.core.behavior.Trait.of(instance);
    }

    /** {@code /tremor trait}, for tests: the trait it has until it is unloaded (null: its own again); not saved. */
    public void setTrait(tremor.core.behavior.Trait trait) {
        this.trait = trait;
    }

    /**
     * Whether the stage behaviour decides where the entity goes (SPEC 8; on by default). Off ({@code /tremor ai off},
     * a debug switch for scripted tests), it only obeys {@code /tremor goto} and {@code /tremor stop}; anger, stages,
     * contact and despawning still run.
     */
    public boolean aiEnabled() {
        return aiEnabled;
    }

    public void setAiEnabled(boolean aiEnabled) {
        this.aiEnabled = aiEnabled;
    }

    /** The entity is leaving (SPEC 11: "ныряет глубже и исчезает"): its bump sinks, then it is removed. */
    public boolean leaving() {
        return leaving;
    }

    public void setLeaving(boolean leaving) {
        this.leaving = leaving;
    }

    /**
     * Taken by an Awakening (SPEC 9): the entity is the whole area rather than a bump until it is removed, which every
     * Awakening ends with. Saved, so that one loaded in AWAKENING can be told from one that was seeking a player then
     * ({@link TremorManager#onLevelLoad}).
     */
    public boolean absorbed() {
        return absorbed;
    }

    public void setAbsorbed(boolean absorbed) {
        this.absorbed = absorbed;
    }

    /** How many tremors it is, at least 1 ({@link Mass}). */
    public int mass() {
        return mass;
    }

    /** Sets how many tremors it is (at least 1); its hill does not change size until {@link #easeMass} says so. */
    public void setMass(int mass) {
        this.mass = Math.max(1, mass);
    }

    /** {@link #born}. */
    public int born() {
        return born;
    }

    /** It comes as heavy as this ({@link #born}), its hill that size from the start. */
    public void setBorn(int mass) {
        born = Math.max(1, mass);
        setMass(born);
        easeMass(born, born, 0);
    }

    /** {@link #brood}: 0 for a tremor that never divided from another. */
    public int brood() {
        return brood;
    }

    public void setBrood(int brood) {
        this.brood = brood;
    }

    /** {@link #released}. */
    public boolean released() {
        return released;
    }

    public void setReleased(boolean released) {
        this.released = released;
    }

    /** {@link #young}. */
    public boolean young() {
        return young;
    }

    public void setYoung(boolean young) {
        this.young = young;
    }

    /** {@link #parent}: 0 for a tremor that is nobody's police. */
    public int parent() {
        return parent;
    }

    public void setParent(int parent) {
        this.parent = parent;
    }

    /** The mass its hill is drawn at now:a fraction while it grows or shrinks, 0 for one flowing into another. */
    public double shownMass() {
        return shownMass;
    }

    /**
     * Its hill goes from the size of mass {@code from} to that of {@code to} over {@link Mass#FLOW_TICKS} from
     * {@code now} (which may lie ahead: it keeps {@code from} until then), eased at both ends ({@link #tickMass}), so
     * that it never jumps in size.
     */
    public void easeMass(double from, double to, long now) {
        easeMass(from, to, now, Mass.FLOW_TICKS);
    }

    /** {@link #easeMass(double, double, long)} over {@code ticks} game ticks (the shards' ritual: they flow together fast). */
    public void easeMass(double from, double to, long now, int ticks) {
        massFrom = from;
        massTo = to;
        massSince = now;
        massTicks = Math.max(1, ticks);
        shownMass = from;
    }

    /** Moves the drawn mass on to game time {@code now}. */
    public void tickMass(long now) {
        shownMass = Mass.eased(massFrom, massTo, (now - massSince) / (double) massTicks);
    }

    /** Whether its hill is still growing or shrinking at game time {@code now}. */
    public boolean massEasing(long now) {
        return massFrom != massTo && now - massSince < massTicks;
    }


    /** The shape of its hill as the clients draw it: its parameters at its drawn mass ({@link Mass#shape}). */
    public BumpParams shape() {
        return Mass.shape(params.bumpParams(), shownMass);
    }

    /** How long no player was near and nothing happened (SPEC 11); only used for a {@link #natural()} entity. */
    public DespawnClock despawnClock() {
        return despawnClock;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("instance", instance);
        tag.putBoolean("natural", natural);
        tag.put("position", saveVec(crawler.position()));
        tag.put("normal", saveVec(crawler.normal()));
        tag.put("forward", saveVec(crawler.forward()));
        tag.putDouble("amplitude", crawler.amplitude());
        tag.putDouble("phase", crawler.phase());
        tag.putFloat("anger", anger);
        tag.putString("stage", stage.name().toLowerCase(Locale.ROOT));
        if (target != null) {
            tag.putLong("target", target.asLong());
            tag.putString("targetKind", targetKind().name().toLowerCase(Locale.ROOT));
        }
        if (lastHeard != null) {
            CompoundTag heard = new CompoundTag();
            heard.put("position", saveVec(lastHeard.position()));
            heard.putLong("gameTime", lastHeard.gameTime());
            heard.putDouble("perceived", lastHeard.perceived());
            heard.putString("event", lastHeard.event());
            tag.put("lastHeard", heard);
        }
        tag.put("params", params.save());
        tag.putBoolean("ai", aiEnabled);
        tag.putBoolean("leaving", leaving);
        tag.putBoolean("absorbed", absorbed);
        tag.putDouble("despawnFar", despawnClock.farSeconds());
        tag.putDouble("despawnQuiet", despawnClock.quietSeconds());
        tag.putInt("mass", mass);
        tag.putInt("born", born);
        tag.putInt("brood", brood);
        tag.putBoolean("released", released);
        tag.putBoolean("young", young);
        tag.putInt("parent", parent);
        return tag;
    }

    /** @throws IllegalArgumentException if the tag has no usable position */
    public static TremorEntity load(CompoundTag tag) {
        Vec3 position = loadVec(tag, "position", null);
        if (position == null) {
            throw new IllegalArgumentException("tremor entity without a position: " + tag);
        }
        Vec3 normal = orUp(loadVec(tag, "normal", Vec3.UNIT_Y));
        Vec3 forward = loadVec(tag, "forward", Vec3.ZERO);
        Crawler crawler = new Crawler(position, normal, forward, finiteOr(tag.getDouble("amplitude"), 0),
                wrapPhase(finiteOr(tag.getDouble("phase"), 0)));
        TremorEntity entity = new TremorEntity(tag.getInt("instance"), tag.getBoolean("natural"), crawler,
                EntityParams.load(tag.getCompound("params")),
                new DespawnClock(tag.getDouble("despawnFar"), tag.getDouble("despawnQuiet")));
        // Saves before stage 3 have no switch: the stage behaviour is on.
        entity.aiEnabled = !tag.contains("ai", Tag.TAG_BYTE) || tag.getBoolean("ai");
        entity.leaving = tag.getBoolean("leaving");
        // Saves before stage 4d have no flag: one in AWAKENING then counts as seeking (TremorManager.onLevelLoad).
        entity.absorbed = tag.getBoolean("absorbed");
        entity.setAnger(Float.isFinite(tag.getFloat("anger")) ? tag.getFloat("anger") : 0);
        entity.stage = parseStage(tag.getString("stage"));
        // Saves before 1.5.0 have no mass: every tremor then was one. A load shows the whole mass at once, as the
        // hill is not drawn before it.
        entity.setMass(tag.contains("mass", Tag.TAG_INT) ? tag.getInt("mass") : 1);
        entity.easeMass(entity.mass, entity.mass, 0);
        entity.born = Math.max(1, tag.getInt("born"));
        entity.brood = tag.getInt("brood");
        entity.released = tag.getBoolean("released");
        entity.young = tag.getBoolean("young");
        entity.parent = tag.getInt("parent");
        if (tag.contains("target", Tag.TAG_LONG)) {
            // Stage 1 saves have no kind: their targets came from /tremor goto.
            entity.setTarget(BlockPos.of(tag.getLong("target")), parseKind(tag.getString("targetKind")));
        }
        if (tag.contains("lastHeard", Tag.TAG_COMPOUND)) {
            CompoundTag heard = tag.getCompound("lastHeard");
            Vec3 heardAt = loadVec(heard, "position", null);
            if (heardAt != null) {
                entity.lastHeard = new Heard(heardAt, heard.getLong("gameTime"),
                        finiteOr(heard.getDouble("perceived"), 0), heard.getString("event"));
            }
        }
        return entity;
    }

    /**
     * The animation phase (seconds) reduced to {@code [0, }{@link BumpShape#JITTER_PERIOD_SECONDS}{@code )}: the same
     * jitter, and small enough to keep its precision as a float. The crawler's phase grows for as long as the entity
     * lives (it is saved), so it is reduced where it leaves the server and when it is loaded.
     */
    static double wrapPhase(double phase) {
        double wrapped = phase % BumpShape.JITTER_PERIOD_SECONDS;
        if (wrapped < 0) {
            wrapped += BumpShape.JITTER_PERIOD_SECONDS;
            return wrapped < BumpShape.JITTER_PERIOD_SECONDS ? wrapped : 0; // a tiny negative value rounds up
        }
        return wrapped;
    }

    /** Unknown or missing: {@link TargetKind#MANUAL}. */
    private static TargetKind parseKind(String name) {
        for (TargetKind kind : TargetKind.values()) {
            if (kind.name().equalsIgnoreCase(name)) {
                return kind;
            }
        }
        return TargetKind.MANUAL;
    }

    private static Stage parseStage(String name) {
        for (Stage stage : Stage.values()) {
            if (stage.name().equalsIgnoreCase(name)) {
                return stage;
            }
        }
        return Stage.DORMANT;
    }

    private static Vec3 orUp(Vec3 normal) {
        return normal.isNearZero() ? Vec3.UNIT_Y : normal;
    }

    private static double finiteOr(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }

    private static ListTag saveVec(Vec3 v) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(v.x()));
        list.add(DoubleTag.valueOf(v.y()));
        list.add(DoubleTag.valueOf(v.z()));
        return list;
    }

    private static Vec3 loadVec(CompoundTag tag, String key, Vec3 fallback) {
        ListTag list = tag.getList(key, Tag.TAG_DOUBLE);
        if (list.size() != 3) {
            return fallback;
        }
        Vec3 v = new Vec3(list.getDouble(0), list.getDouble(1), list.getDouble(2));
        return Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z()) ? v : fallback;
    }
}
