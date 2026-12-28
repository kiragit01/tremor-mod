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
 * The lairs in the world of a level ({@link WorldLairs}), kept with it: where each is, its seed and sizes (its shape
 * follows from them, {@link tremor.core.lair.LairShape}), and whether its raid is over. A raid itself is not kept: a
 * lair is asleep again after a restart.
 */
public final class WorldLairData extends SavedData {
    private static final String NAME = "tremor_world_lairs";
    private static final SavedData.Factory<WorldLairData> FACTORY = new SavedData.Factory<>(WorldLairData::new,
            WorldLairData::load);

    /**
     * One lair: its mouth at {@code x, z}, the first air over the ground there at {@code y}; everything else of it lies
     * where its shape puts it from there.
     */
    static final class Lair {
        int id;
        int x, y, z;
        long seed;
        /** Its sizes, as the config had them when it was made: caves, sleepers round the heart and in each other cave, caches. */
        int chambers, sleepers, sentries, caches;
        /** It is carved (a lair whose carving a restart cut short is carved again from the start). */
        boolean formed;
        /**
         * It formed by itself near a player, not by a command: carved only where the ground suits, a carving begun again
         * after a restart too (a lair kept before has none: carved again as a command's, as it was).
         */
        boolean natural;
        /** Its raid is over: the heart is gone, the way shut. */
        boolean spent;
        /**
         * Spent by a win (its node is somebody's: out with its runner, won back in the trial, or carried off some other
         * way: it stays shut for good) rather than a loss (the node went back into the ground: it comes alive again once
         * its cleansed days are over); {@code wonKnown}: kept so (a lair spent before it was is judged by its
         * mouth once it is next in: shut all the way, a win).
         */
        boolean won, wonKnown;
        /** Won with nobody there to see its way close: the rest of it closes once someone is near and nobody in it. */
        boolean ajar;
        /** No tremor rises near it before this game time. */
        long cleansedUntil;
        /** When its raid was last over (game time): a won one's web dries away round its mouth from then. */
        long wonAt;
        /**
         * The faces of its web the shears took off once it was won ({@link VineScrape}): the block's
         * {@code LairShape.key} (from its mouth) shifted by 3, its side.
         */
        final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet scraped = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
        /** How many raids on it failed, nobody left at its heart, since its heart was last taken: it grows stronger. */
        int failed;
        /**
         * When each of its main nests was killed, by their cave ({@code MainNests}; game time, Long.MIN_VALUE: alive;
         * null: none ever was): a killed nest grows back {@link tremor.core.lair.NestHeart#REGROWS} after it died, by the
         * world's time, through the lair's raids and its closing, its being let go and a restart.
         */
        long[] nestDied;
        /** The main nests whose first heart was torn out by hand, a bit for each cave: one grown back leaves none ({@code NestHands}). */
        int hearts;

        /** The main nest of {@code cave}'s heart is torn out by hand: whether it is its first. */
        boolean firstHeart(int cave) {
            boolean first = (hearts & 1 << cave) == 0;
            hearts |= 1 << cave;
            return first;
        }

        /** When the main nest of {@code cave} was killed (Long.MIN_VALUE: it lives). */
        long nestDied(int cave) {
            return nestDied == null || cave < 0 || cave >= nestDied.length ? Long.MIN_VALUE : nestDied[cave];
        }

        /** The main nest of {@code cave} killed at {@code when} (Long.MIN_VALUE: alive again). */
        void nestDied(int cave, long when) {
            if (nestDied == null || cave >= nestDied.length) {
                long[] more = new long[Math.max(cave + 1, nestDied == null ? 0 : nestDied.length)];
                java.util.Arrays.fill(more, Long.MIN_VALUE);
                if (nestDied != null) {
                    System.arraycopy(nestDied, 0, more, 0, nestDied.length);
                }
                nestDied = more;
            }
            nestDied[cave] = when;
        }
        /** The fingers of its grip broken away, a bit each by their place in {@code Grip.fingers}: its stone claws. */
        int gone;
        /** Of those, the stone claws that have crumbled away in it spent (struck, or the floor dug from under them). */
        int crumbled;
        /**
         * Its grip is kept here, not in blocks (a lair kept before has its grip's blocks read once when it is next near:
         * a finger with none standing was broken away; then they go).
         */
        boolean gripRead;
        long since;
        /**
         * What is asked of it while nobody is near, out of its shape ({@link WorldLairs#outline}): the box of its air
         * (min x, y, z, max x, y, z, from its mouth), its heart's cell (x, y, z) and its heart cave's middle column
         * (x, z). Kept with it, so its shape is worked out only when someone comes near; null in one kept before (worked
         * out once, off the server's thread, then kept).
         */
        int[] outline;
        /** Its outline was worked out since it was last saved. */
        transient boolean outlined;
        /**
         * Its shape, worked out from the above while it is wanted ({@link WorldLairs#shape}: let go once nobody is near),
         * being worked out on a worker ({@link WorldLairs#prepare}), and its socket's blocks (LairMend).
         */
        transient tremor.core.lair.LairShape shape;
        transient java.util.concurrent.CompletableFuture<tremor.core.lair.LairShape> building;
        transient java.util.Set<Long> socket;

        /** How far {@code px, pz} is from its mouth (blocks, across). */
        double distance(double px, double pz) {
            return Math.hypot(px - (x + 0.5), pz - (z + 0.5));
        }
    }

    private final List<Lair> lairs = new ArrayList<>();
    private int lastId;
    /**
     * Who a lair of this world put into the trial (which lair, carrying its node or not), and who won theirs carrying it
     * and is owed the node once home ({@code WorldLairs#trialOver}, {@code WorldLairs#reward}): kept with the world, so
     * a restart between the win and coming home keeps the node owed, and another world opened in the same game never
     * sees them. The overworld's data holds them.
     */
    final tremor.core.lair.LairClaims claims = new tremor.core.lair.LairClaims();

    static WorldLairData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    List<Lair> lairs() {
        return lairs;
    }

    Lair add(int x, int y, int z, long seed, tremor.core.lair.LairShape shape, int chambers, int sleepers, int sentries,
             int caches, long now) {
        Lair lair = new Lair();
        lair.id = ++lastId;
        lair.x = x;
        lair.y = y;
        lair.z = z;
        lair.seed = seed;
        lair.shape = shape;
        lair.chambers = chambers;
        lair.sleepers = sleepers;
        lair.sentries = sentries;
        lair.caches = caches;
        lair.since = now;
        lair.outline = WorldLairs.outline(shape);
        lair.gripRead = true;
        lair.wonKnown = true;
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
            t.putInt("chambers", l.chambers);
            t.putInt("sleepers", l.sleepers);
            t.putInt("sentries", l.sentries);
            t.putInt("caches", l.caches);
            t.putBoolean("formed", l.formed);
            t.putBoolean("natural", l.natural);
            t.putBoolean("spent", l.spent);
            t.putLong("cleansedUntil", l.cleansedUntil);
            t.putLong("wonAt", l.wonAt);
            t.putInt("failed", l.failed);
            t.putLong("since", l.since);
            t.putInt("gone", l.gone);
            t.putInt("crumbled", l.crumbled);
            if (l.nestDied != null && java.util.Arrays.stream(l.nestDied).anyMatch(d -> d != Long.MIN_VALUE)) {
                t.putLongArray("nestDied", l.nestDied);
            }
            t.putInt("hearts", l.hearts);
            t.putBoolean("gripRead", l.gripRead);
            if (l.outline != null) {
                t.putIntArray("outline", l.outline);
            }
            if (l.wonKnown) {
                t.putBoolean("won", l.won);
            }
            t.putBoolean("ajar", l.ajar);
            if (!l.scraped.isEmpty()) {
                t.putLongArray("scraped", l.scraped.toLongArray());
            }
            list.add(t);
        }
        tag.put("lairs", list);
        ListTag taken = new ListTag();
        claims.claims().forEach((player, claim) -> {
            CompoundTag t = new CompoundTag();
            t.putUUID("player", player);
            t.putInt("lair", claim.lair());
            t.putBoolean("carried", claim.carried());
            taken.add(t);
        });
        tag.put("caught", taken);
        ListTag due = new ListTag();
        claims.owed().forEach(player -> due.add(net.minecraft.nbt.NbtUtils.createUUID(player)));
        tag.put("owed", due);
        return tag;
    }

    private static WorldLairData load(CompoundTag tag, HolderLookup.Provider registries) {
        WorldLairData data = new WorldLairData();
        data.lastId = tag.getInt("lastId");
        for (Tag raw : tag.getList("lairs", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            if (!t.contains("chambers")) {
                continue; // of the first kind (one small cave): its blocks stay, the lair is forgotten
            }
            Lair l = new Lair();
            l.id = t.getInt("id");
            l.x = t.getInt("x");
            l.y = t.getInt("y");
            l.z = t.getInt("z");
            l.seed = t.getLong("seed");
            l.chambers = t.getInt("chambers");
            l.sleepers = t.getInt("sleepers");
            l.sentries = t.getInt("sentries");
            l.caches = t.getInt("caches");
            l.formed = t.getBoolean("formed");
            l.natural = t.getBoolean("natural");
            l.spent = t.getBoolean("spent");
            l.cleansedUntil = t.getLong("cleansedUntil");
            // Kept before it was: as its cleansed days were counted from it.
            l.wonAt = t.contains("wonAt") ? t.getLong("wonAt") : l.cleansedUntil
                    - (long) (tremor.config.TremorConfig.COMMON.worldLair.cleansedDays.get() * 24000);
            l.failed = t.getInt("failed");
            l.since = t.getLong("since");
            l.gone = t.getInt("gone");
            l.crumbled = t.getInt("crumbled");
            l.nestDied = t.contains("nestDied") ? t.getLongArray("nestDied") : null;
            l.hearts = t.getInt("hearts");
            l.gripRead = t.getBoolean("gripRead");
            int[] outline = t.getIntArray("outline");
            l.outline = outline.length == WorldLairs.OUTLINE ? outline : null;
            l.won = t.getBoolean("won");
            l.wonKnown = t.contains("won");
            l.ajar = t.getBoolean("ajar");
            for (long face : t.getLongArray("scraped")) {
                l.scraped.add(face);
            }
            data.lairs.add(l);
        }
        for (Tag raw : tag.getList("caught", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            // Kept without it for a day before the owner's «Только нёсшему»: those were all the node's carriers.
            data.claims.caught(t.getUUID("player"), t.getInt("lair"), !t.contains("carried") || t.getBoolean("carried"));
        }
        for (Tag raw : tag.getList("owed", Tag.TAG_INT_ARRAY)) {
            data.claims.owed().add(net.minecraft.nbt.NbtUtils.loadUUID(raw));
        }
        return data;
    }
}
