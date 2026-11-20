package tremor.lair;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import tremor.Tremor;
import tremor.core.lair.LairRules;

/**
 * The pools and lairs of a dimension and the places a win cleansed there, saved with it
 * ({@code data/tremor_lairs.dat}): everything a lair is survives a restart, the moment of its growth included (its
 * clock is the game time). A crater being dug when the server stops is dug on after the load.
 */
final class LairData extends SavedData {
    static final String NAME = Tremor.MODID + "_lairs";
    private static final SavedData.Factory<LairData> FACTORY = new SavedData.Factory<>(LairData::new, LairData::load);

    /** One pool of oil where a player was taken, or the lair it grew into. */
    static final class Lair {
        final int id;
        /** Where the player was taken: the middle of the stain; {@code y} about the ground's height there. */
        final double x, y, z;
        /** Picks the stain's shape. */
        final long seed;
        /** The game time the pool appeared. */
        final long born;
        /** 0: a pool, nobody has died of it; 1 and up: a lair's stage. */
        int stage;
        /** The game time its stage began; the next begins a stage's length later. */
        long stageSince;
        /** The stain's radius: evenly from {@code r0} at game time {@code t0} to {@code r1} at {@code t1}. */
        float r0, r1;
        long t0, t1;
        /**
         * The players in the trial through this pool now (each in a run of their own), in the order taken; when the
         * last was taken.
         */
        final java.util.Set<UUID> runners = new java.util.LinkedHashSet<>();
        long takenAt;
        /** One of them has won (then the only one left in {@link #runners}): the pool draws back once they are home. */
        boolean won;
        /** Drawing back into the ground: gone at {@code t1}. */
        boolean ending;
        /** The stage whose crater is dug (0: none yet), and the size it was dug at. */
        int crater, craterRadius, craterDepth;
        /** The game time a tremor last rose here. */
        long lastRise;
        /** The real blocks made oil in its middle (the way back in), and what they were, to put back exactly. */
        final Map<Long, BlockState> oil = new LinkedHashMap<>();
        /** What the lair keeps at each of those places (its oil, its bed, its crust, the air over it), to mend it. */
        final Map<Long, BlockState> want = new LinkedHashMap<>();

        // ---- not saved ----
        /** Counts its changes, so that each player near is told of each once. */
        int version = 1;
        /** Its crater is being dug now; no new dig is tried before {@code digAfter}. */
        boolean digging;
        long digAfter;
        /** How long the winner has been back by it (game ticks). */
        int homeTicks;

        Lair(int id, double x, double y, double z, long seed, long born) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.seed = seed;
            this.born = born;
        }

        /** How far its stain reaches at game time {@code now} (blocks). */
        double radius(double now) {
            return LairRules.radiusAt(r0, t0, r1, t1, now);
        }

        /** From now on the stain goes evenly to {@code to} blocks over {@code ticks}. */
        void spread(long now, double to, long ticks) {
            r0 = (float) radius(now);
            t0 = now;
            r1 = (float) to;
            t1 = now + Math.max(1, ticks);
            version++;
        }

        double distance(double px, double pz) {
            return Math.hypot(px - x, pz - z);
        }
    }

    /** A place a win cleansed: no tremor rises or stays within the config's distance of it until {@code until}. */
    record Cleansed(double x, double z, long until) {
    }

    private final List<Lair> lairs = new ArrayList<>();
    private final List<Cleansed> cleansed = new ArrayList<>();
    private int lastId;

    private LairData() {
    }

    /** The level's lairs, created empty (and not written until something changes) if there are none yet. */
    static LairData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    List<Lair> lairs() {
        return lairs;
    }

    List<Cleansed> cleansed() {
        return cleansed;
    }

    Lair add(double x, double y, double z, long seed, long now) {
        Lair lair = new Lair(++lastId, x, y, z, seed, now);
        lairs.add(lair);
        setDirty();
        return lair;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("lastId", lastId);
        ListTag list = new ListTag();
        for (Lair l : lairs) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", l.id);
            t.putDouble("x", l.x);
            t.putDouble("y", l.y);
            t.putDouble("z", l.z);
            t.putLong("seed", l.seed);
            t.putLong("born", l.born);
            t.putInt("stage", l.stage);
            t.putLong("stageSince", l.stageSince);
            t.putFloat("r0", l.r0);
            t.putLong("t0", l.t0);
            t.putFloat("r1", l.r1);
            t.putLong("t1", l.t1);
            ListTag runners = new ListTag();
            for (UUID runner : l.runners) {
                runners.add(NbtUtils.createUUID(runner));
            }
            t.put("runners", runners);
            t.putLong("takenAt", l.takenAt);
            t.putBoolean("won", l.won);
            t.putBoolean("ending", l.ending);
            t.putInt("crater", l.crater);
            t.putInt("craterRadius", l.craterRadius);
            t.putInt("craterDepth", l.craterDepth);
            t.putLong("lastRise", l.lastRise);
            ListTag oil = new ListTag();
            for (Map.Entry<Long, BlockState> e : l.oil.entrySet()) {
                CompoundTag o = new CompoundTag();
                o.putLong("pos", e.getKey());
                o.put("state", NbtUtils.writeBlockState(e.getValue()));
                oil.add(o);
            }
            t.put("oil", oil);
            ListTag want = new ListTag();
            for (Map.Entry<Long, BlockState> e : l.want.entrySet()) {
                CompoundTag o = new CompoundTag();
                o.putLong("pos", e.getKey());
                o.put("state", NbtUtils.writeBlockState(e.getValue()));
                want.add(o);
            }
            t.put("want", want);
            list.add(t);
        }
        tag.put("lairs", list);
        ListTag clean = new ListTag();
        for (Cleansed c : cleansed) {
            CompoundTag t = new CompoundTag();
            t.putDouble("x", c.x);
            t.putDouble("z", c.z);
            t.putLong("until", c.until);
            clean.add(t);
        }
        tag.put("cleansed", clean);
        return tag;
    }

    private static LairData load(CompoundTag tag, HolderLookup.Provider registries) {
        LairData data = new LairData();
        data.lastId = tag.getInt("lastId");
        for (Tag raw : tag.getList("lairs", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Lair l = new Lair(t.getInt("id"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("seed"),
                    t.getLong("born"));
            l.stage = t.getInt("stage");
            l.stageSince = t.getLong("stageSince");
            l.r0 = t.getFloat("r0");
            l.t0 = t.getLong("t0");
            l.r1 = t.getFloat("r1");
            l.t1 = t.getLong("t1");
            for (Tag runner : t.getList("runners", Tag.TAG_INT_ARRAY)) {
                l.runners.add(NbtUtils.loadUUID(runner));
            }
            if (t.hasUUID("runner")) { // saved before a pool could hold several
                l.runners.add(t.getUUID("runner"));
            }
            l.takenAt = t.getLong("takenAt");
            l.won = t.getBoolean("won");
            l.ending = t.getBoolean("ending");
            l.crater = t.getInt("crater");
            l.craterRadius = t.getInt("craterRadius");
            l.craterDepth = t.getInt("craterDepth");
            l.lastRise = t.getLong("lastRise");
            for (Tag o : t.getList("oil", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) o;
                l.oil.put(c.getLong("pos"), NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),
                        c.getCompound("state")));
            }
            for (Tag o : t.getList("want", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) o;
                l.want.put(c.getLong("pos"), NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),
                        c.getCompound("state")));
            }
            data.lairs.add(l);
            data.lastId = Math.max(data.lastId, l.id);
        }
        for (Tag raw : tag.getList("cleansed", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            data.cleansed.add(new Cleansed(t.getDouble("x"), t.getDouble("z"), t.getLong("until")));
        }
        return data;
    }
}
