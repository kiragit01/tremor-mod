package tremor.lair;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The lairs in the world of a level ({@link WorldLairs}), kept with it: where each is, its seed (its shape follows
 * from it, {@link tremor.core.lair.LairShape}), and whether its raid is over. A raid itself is not kept: a lair is
 * asleep again after a restart.
 */
public final class WorldLairData extends SavedData {
    private static final String NAME = "tremor_world_lairs";
    private static final SavedData.Factory<WorldLairData> FACTORY = new SavedData.Factory<>(WorldLairData::new,
            WorldLairData::load);

    /** One lair: its middle column at {@code x, z}, the floor there at {@code y} (the first air over it). */
    static final class Lair {
        int id;
        int x, y, z;
        long seed;
        int sleepers;
        /** How many times the tunnel looked at the surface before it came out (its length, for the same shape again). */
        int steps;
        /** Its raid is over: the heart is gone, the tunnel shut. */
        boolean spent;
        /** No tremor rises near it before this game time. */
        long cleansedUntil;
        long since;

        double distance(double px, double pz) {
            return Math.hypot(px - (x + 0.5), pz - (z + 0.5));
        }
    }

    private final List<Lair> lairs = new ArrayList<>();
    private int lastId;

    static WorldLairData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    List<Lair> lairs() {
        return lairs;
    }

    Lair add(int x, int y, int z, long seed, int sleepers, int steps, long now) {
        Lair lair = new Lair();
        lair.id = ++lastId;
        lair.x = x;
        lair.y = y;
        lair.z = z;
        lair.seed = seed;
        lair.sleepers = sleepers;
        lair.steps = steps;
        lair.since = now;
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
            t.putInt("x", l.x);
            t.putInt("y", l.y);
            t.putInt("z", l.z);
            t.putLong("seed", l.seed);
            t.putInt("sleepers", l.sleepers);
            t.putInt("steps", l.steps);
            t.putBoolean("spent", l.spent);
            t.putLong("cleansedUntil", l.cleansedUntil);
            t.putLong("since", l.since);
            list.add(t);
        }
        tag.put("lairs", list);
        return tag;
    }

    private static WorldLairData load(CompoundTag tag, HolderLookup.Provider registries) {
        WorldLairData data = new WorldLairData();
        data.lastId = tag.getInt("lastId");
        for (Tag raw : tag.getList("lairs", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Lair l = new Lair();
            l.id = t.getInt("id");
            l.x = t.getInt("x");
            l.y = t.getInt("y");
            l.z = t.getInt("z");
            l.seed = t.getLong("seed");
            l.sleepers = t.getInt("sleepers");
            l.steps = t.getInt("steps");
            l.spent = t.getBoolean("spent");
            l.cleansedUntil = t.getLong("cleansedUntil");
            l.since = t.getLong("since");
            data.lairs.add(l);
        }
        return data;
    }
}
