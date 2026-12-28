package tremor.lair;

import java.util.Locale;
import java.util.UUID;

import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import tremor.Tremor;
import tremor.awakening.Root;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestDrag;
import tremor.core.lair.NestHand;
import tremor.core.lair.NestHeart;
import tremor.core.math.Vec3;
import tremor.core.path.PathMap;
import tremor.lair.WorldLairData.Lair;
import tremor.sound.TremorSounds;

/**
 * A hand down a main nest's mouth for its heart as the server keeps it ({@link NestHand}): one hand a nest, told by
 * its owner's client as the key goes down, while it is held and as it is let go ({@link #told}); torn out, the nest
 * dies ({@link NestHeart#THRUST}); caught, the player is held at the bud by their own client ({@link Root#grip}), squeezed,
 * struck free by anyone ({@link #struck}), or, {@link NestHand#HOLDS} ticks gone, taken by the legs by a strand that has
 * crept out past their feet meanwhile ({@link MainNests#grab}: the hanging as ever; in a raid and in the lair's closing its
 * strands take nobody: the petals let go by themselves). Whatever else ends it (dead, gone,
 * another level, the raid begun, the nest killed) lets go: no state is kept with the player but the grip's own modifiers,
 * which are never saved. Its clients draw it all from the few times told with the heart. Server thread only.
 */
final class NestHands {
    /** A hand stays in while its owner is this near the nest's middle (blocks: across; up or down). */
    private static final double NEAR = 1.9, LEVEL = 1.5;
    /** Caught, its strand sets off this soon (ticks), to a spot this far past where it will hang them (blocks). */
    private static final int SENDS = 6;
    private static final double PAST = 0.8;

    /** The hand at a nest's heart, kept with the nest's first strand: whose, what it does, since when, last heard of. */
    static final class Hand {
        UUID who;
        int does = NestHand.NONE;
        /** It is their off arm: the main hand held something as it went in, and holds it on. */
        boolean off;
        /** Torn out, the heart is theirs to keep: a nest's first ({@link NestHand#KEPT}). */
        boolean kept;
        long since, heard;
        /** Caught: how far the petals are struck through and when last; which strand of the nest comes for their legs. */
        int pried, strand = -1;
        long priedAt = Long.MIN_VALUE;
    }

    private NestHands() {
    }

    /** What {@code player}'s client tells of the key at the heart of cave {@code cave}'s nest: 2 pressed (3: the off arm goes), 1 held on, 0 let go. */
    static void told(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, ServerPlayer player, int key, long now) {
        int c = cave * MainNest.STRANDS;
        MainNests.Nest first = live.nests[c];
        Hand h = first.hand;
        if (h.does == NestHand.PULLS && player.getUUID().equals(h.who)) {
            if (key > 0) {
                h.heard = now;
            } else {
                leave(level, lair, first, player, now, "lets go of");
                MainNests.tellHeart(level, lair, first, first.heartTold, now);
            }
            return;
        }
        double[] at = MainNests.heartAt(lair, first, false);
        double reach = player.entityInteractionRange() + 0.5; // as far as a blow at a mob, a little more for the time the word takes to come
        if (key < 2 || player.isSpectator() || !player.isAlive() || h.does == NestHand.PULLS || h.does == NestHand.CAUGHT || !first.alive
                || live.phase == WorldLairs.Phase.SPENT || !there(lair, first, player, NestHand.RIM + 0.1) || MainNests.holds(level, player)
                || player.getEyePosition().distanceToSqr(at[0], at[1], at[2]) > reach * reach
                || !NestHeart.bare(MainNests.breath(first, now), MainNests.anger(first, now), MainNests.holding(live.nests, c))) {
            return;
        }
        h.who = player.getUUID();
        h.off = key == 3 || !player.getMainHandItem().isEmpty();
        h.pried = 0;
        h.priedAt = Long.MIN_VALUE;
        h.strand = -1;
        h.kept = false;
        does(first, NestHand.PULLS, now);
        h.heard = now;
        MainNests.tellHeart(level, lair, first, first.heartTold, now);
        Tremor.LOGGER.info("Lair #{}: {} reaches down the mouth of cave {}'s main nest for its heart with the {} hand, {} of its breath gone",
                lair.id, player.getGameProfile().getName(), cave + 1, h.off ? "off" : "main", String.format(Locale.ROOT, "%.2f", MainNests.breath(first, now)));
        WorldLairs.status(level, "worldlair: NEST HAND IN");
    }

    /** Each tick of a living nest: the hand at its heart as it goes. Whether its clients must be told. */
    static boolean tick(ServerLevel level, Lair lair, WorldLairs.Live live, int c, boolean asleep, long now) {
        MainNests.Nest first = live.nests[c];
        Hand h = first.hand;
        if (h.does != NestHand.PULLS && h.does != NestHand.CAUGHT) {
            return false;
        }
        ServerPlayer player = player(level, h);
        boolean taken = player != null && MainNests.taken(live, player);
        boolean there = player != null && player.level() == level && player.isAlive() && !player.isSpectator()
                && there(lair, first, player, NEAR);
        long t = now - h.since;
        if (h.does == NestHand.CAUGHT) {
            return caught(level, lair, live, c, player, there, taken, asleep, t, now);
        }
        switch (NestHand.next(t, MainNests.breath(first, now), first.angerAt > h.since,
                there && !taken && now - h.heard <= NestHand.SILENT && (h.off || player.getMainHandItem().isEmpty()))) {
            case NestHand.LEAVES -> leave(level, lair, first, player, now, "takes the hand off");
            case NestHand.TORN -> torn(level, lair, live, first, player, now);
            case NestHand.CAUGHT -> clench(level, lair, first, player, now);
            default -> {
                if (t == NestHand.REACH) {
                    sound(level, lair, first, TremorSounds.GRIP_TEAR.get(), 0.35F, 1.5F);
                }
                for (int j = 0; j < NestHand.JERKS.length; j++) {
                    if (t == NestHand.JERKS[j]) {
                        sound(level, lair, first, TremorSounds.PULL.get(), 0.45F + 0.15F * j, 1.5F - 0.15F * j);
                        sound(level, lair, first, TremorSounds.GRIP_TEAR.get(), 0.4F + 0.1F * j, 1.3F - 0.1F * j);
                    }
                }
                return false;
            }
        }
        return true;
    }

    /** Let go of, or gone: the heart sinks back; a hand that had hold of it leaves the nest a little angrier. */
    private static void leave(ServerLevel level, Lair lair, MainNests.Nest first, ServerPlayer player, long now, String how) {
        long held = now - first.hand.since;
        does(first, NestHand.LEAVES, now);
        if (held >= NestHand.REACH) {
            MainNests.anger(first, NestHand.LET_GO_ANGER, now);
            sound(level, lair, first, TremorSounds.CRAWLER_CREEP.get(), 0.5F, 1.2F);
        }
        Tremor.LOGGER.info("Lair #{}: {} {} the heart of cave {}'s main nest after {} ticks", lair.id,
                player == null ? "the one gone" : player.getGameProfile().getName(), how, first.cave + 1, held);
        WorldLairs.status(level, "worldlair: NEST HAND LETS GO");
    }

    private static void torn(ServerLevel level, Lair lair, WorldLairs.Live live, MainNests.Nest first, ServerPlayer player, long now) {
        does(first, NestHand.TORN, now);
        sound(level, lair, first, TremorSounds.GRIP_TEAR.get(), 1.0F, 0.6F);
        sound(level, lair, first, TremorSounds.GRIP_SPLIT.get(), 0.6F, 1.2F);
        Tremor.LOGGER.info("Lair #{}: {} tears the heart of cave {}'s main nest out after {} ticks", lair.id,
                player.getGameProfile().getName(), first.cave + 1, NestHand.TEARS);
        WorldLairs.status(level, "worldlair: NEST HEART TORN OUT");
        // Only a nest's first heart is theirs: one lair is not to give all the helmet asks for (the owner, 2026-12-28).
        first.hand.kept = lair.firstHeart(first.cave);
        ItemStack left = first.hand.kept ? new ItemStack(tremor.item.TremorItems.NEST_HEART.get()) : ItemStack.EMPTY;
        MainNests.die(level, lair, live, first.cave, now, player.getGameProfile().getName(), NestHeart.THRUST);
        // As it crumbles in the hand or is taken away, they hear the world as the creature does.
        tremor.hearing.Echolocation.begin(player, NestHand.GONE, tremor.hearing.Echolocation.HEART, left);
    }

    /** The petals clench round the arm first: held by their own client's feet, the nest deaf to the rest while it holds them. */
    private static void clench(ServerLevel level, Lair lair, MainNests.Nest first, ServerPlayer player, long now) {
        Tremor.LOGGER.info("Lair #{}: cave {}'s main nest catches {}'s hand {} ticks after it went in ({} of its breath gone, {} anger)",
                lair.id, first.cave + 1, player.getGameProfile().getName(), now - first.hand.since,
                String.format(Locale.ROOT, "%.2f", MainNests.breath(first, now)), String.format(Locale.ROOT, "%.2f", MainNests.anger(first, now)));
        does(first, NestHand.CAUGHT, now);
        MainNests.anger(first, NestHand.CAUGHT_ANGER, now);
        first.deafUntil = Math.max(first.deafUntil, now + NestHand.HOLDS);
        first.spared.remove(player.getUUID());
        Root.grip(player, true);
        sound(level, lair, first, TremorSounds.THUMP.get(), 0.9F, 0.7F);
        sound(level, lair, first, TremorSounds.CRAWLER_CRACKLE.get(), 0.7F, 0.8F);
        WorldLairs.status(level, "worldlair: NEST CATCHES THE HAND");
    }

    private static boolean caught(ServerLevel level, Lair lair, WorldLairs.Live live, int c, ServerPlayer player, boolean there,
                                  boolean taken, boolean asleep, long t, long now) {
        MainNests.Nest first = live.nests[c];
        Hand h = first.hand;
        // No strand takes one in creative, nor anyone in a raid or in its lair's closing.
        if (!there || taken || t >= NestHand.HELD_MOST || t >= NestHand.HOLDS && (player.isCreative() || !asleep)) {
            release(player, taken);
            does(first, NestHand.LEAVES, now);
            Tremor.LOGGER.info("Lair #{}: cave {}'s main nest lets go of {}'s hand after {} ticks", lair.id, first.cave + 1,
                    player == null ? "the one gone" : player.getGameProfile().getName(), t);
            WorldLairs.status(level, "worldlair: NEST LETS THE HAND GO");
            return true;
        }
        if (NestHand.squeezes(t)) {
            float was = player.getHealth();
            player.hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(MainNests.LASH)),
                    MainNests.SQUEEZE);
            sound(level, lair, first, TremorSounds.GRIP_TEAR.get(), 0.6F, 0.6F);
            Tremor.LOGGER.info("Lair #{}: cave {}'s main nest squeezes {}'s arm ({} health before, {} after)", lair.id, first.cave + 1,
                    player.getGameProfile().getName(), String.format(Locale.ROOT, "%.1f", was), String.format(Locale.ROOT, "%.1f", player.getHealth()));
            WorldLairs.status(level, "worldlair: NEST SQUEEZES THE HAND");
        }
        MainNests.Nest strand = h.strand < 0 ? null : live.nests[c + h.strand];
        boolean out = strand != null && (strand.phase == MainNest.OUT || strand.phase == MainNest.LIE);
        if (asleep && !out && t >= SENDS && (t - SENDS) % 20 == 0) { // cut on its way, another is sent
            send(level, lair, live, c, player, now);
        } else if (out && t >= NestHand.HOLDS && player.isAlive()) {
            double hang = NestDrag.hangArc(strand.way, strand.at, strand.tip);
            if (strand.phase == MainNest.LIE || hang < strand.tip || t >= NestHand.HOLDS + 40 && strand.tip > 0.6) {
                does(first, NestHand.LEAVES, now); // the petals open as the strand takes them: its cup, the hanging as ever
                WorldLairs.status(level, "worldlair: NEST GIVES THE HAND TO ITS STRAND");
                MainNests.grab(level, lair, live, strand, player, now);
                return true;
            }
        }
        return false;
    }

    /**
     * A strand sent out past the feet of the one caught, on over the floor behind them to where the nest hangs whom it
     * takes, at a pace to be there as {@link NestHand#HOLDS} is over: they see their time go by its creeping. A wall
     * behind them nearer, as far as it goes.
     */
    private static void send(ServerLevel level, Lair lair, WorldLairs.Live live, int c, ServerPlayer player, long now) {
        MainNests.Nest first = live.nests[c];
        double mx = first.at[0] + 0.5, mz = first.at[2] + 0.5, dx = player.getX() - lair.x - mx, dz = player.getZ() - lair.z - mz;
        double d = Math.max(1e-3, Math.hypot(dx, dz)), far = d;
        PathMap.Cells ground = NestGround.of(level, live.shape, lair.x, lair.y, lair.z);
        int feet = (int) Math.floor(player.getY() + 0.1) - lair.y;
        for (double r = d; r <= NestDrag.HANG_OFF + PAST; r += 0.25) {
            int x = (int) Math.floor(mx + dx / d * r), z = (int) Math.floor(mz + dz / d * r);
            if (!ground.open(x, feet, z)) {
                break;
            }
            far = r;
        }
        MainNests.send(level, lair, live, live.nests, c, new Vec3(lair.x + mx + dx / d * far, player.getY(), lair.z + mz + dz / d * far),
                0, now, "the hand it holds");
        for (int k = 0; k < MainNest.STRANDS; k++) {
            MainNests.Nest strand = live.nests[c + k];
            if (strand.phase == MainNest.OUT && strand.since == now) {
                first.hand.strand = k;
                double over = 0.8 * NestHand.HOLDS - (now - first.hand.since); // a little sooner: it stops and starts on its way
                strand.rate = Math.min(MainNest.OUT_SPEED, (strand.way.length() - strand.tip) / Math.max(10, over));
                MainNests.tell(level, lair, strand, now);
            }
        }
    }

    /**
     * A blow of {@code player} (the one caught or anyone else) on the petals holding a hand: it takes the blow's damage of
     * their life ({@link NestHand#LIFE}, a hand's and shears' blows by their own counts); through, they let go.
     */
    static void struck(ServerLevel level, Lair lair, MainNests.Nest first, ServerPlayer player, long now) {
        Hand h = first.hand;
        first.struckAt.put(player.getUUID(), now);
        ItemStack hand = player.getMainHandItem();
        double damage = tremor.item.Blows.struck(player, NestHand.LIFE, NestHand.HAND, NestHand.SHEARS);
        h.pried = NestDrag.strike(h.pried, damage, NestHand.LIFE);
        h.priedAt = now;
        boolean through = h.pried >= NestDrag.THROUGH;
        ServerPlayer held = player(level, h);
        sound(level, lair, first, TremorSounds.GRIP_TEAR.get(), through ? 1.0F : 0.6F,
                through ? 0.8F : 1.1F + 0.2F * level.random.nextFloat());
        Tremor.LOGGER.info("Lair #{}: {} strikes the petals of cave {}'s main nest holding {}'s hand with {} ({} damage): {} of {}{}",
                lair.id, player.getGameProfile().getName(), first.cave + 1, held == null ? "nobody" : held.getGameProfile().getName(),
                hand.isEmpty() ? "a bare hand" : hand.getItem(), String.format(Locale.ROOT, "%.1f", damage), h.pried, NestDrag.THROUGH,
                through ? ": they let go" : "");
        tremor.item.ToolWear.strike(player); // worn as by a blow at a mob (read for the stroke first)
        if (through) {
            release(held, false);
            does(first, NestHand.FREED, now);
            MainNests.anger(first, MainNests.ANGER_FREE, now);
            first.deafUntil = Math.max(first.deafUntil, now + MainNests.CUT_DEAF); // let them get away, as after a strand is cut
            if (h.who != null) {
                first.spared.put(h.who, now + MainNests.CUT_DEAF);
            }
        }
        WorldLairs.status(level, through ? "worldlair: NEST HAND FREE" : "worldlair: NEST HAND PRIED");
        MainNests.tellHeart(level, lair, first, first.heartTold, now);
    }

    /** Whatever the hand at {@code first}'s nest did is over (the raid begun, nobody near, the nest killed, a test): it lets go. */
    static void drop(ServerLevel level, MainNests.Nest first, long now) {
        Hand h = first.hand;
        if (h.does == NestHand.CAUGHT) {
            release(player(level, h), false);
        }
        if (h.does == NestHand.CAUGHT || h.does == NestHand.PULLS) {
            does(first, NestHand.LEAVES, now);
        }
    }

    /** Whether a nest of {@code live} has {@code player}'s hand caught now. */
    static boolean caught(WorldLairs.Live live, ServerPlayer player) {
        for (int c = 0; live.nests != null && c < live.nests.length; c += MainNest.STRANDS) {
            if (live.nests[c] != null && live.nests[c].hand.does == NestHand.CAUGHT && player.getUUID().equals(live.nests[c].hand.who)) {
                return true;
            }
        }
        return false;
    }

    /** The entity id of whose hand it is, near enough to be drawn (-1: none). */
    static int id(ServerLevel level, Hand h) {
        return h.who != null && level.getPlayerByUUID(h.who) instanceof ServerPlayer p ? p.getId() : -1;
    }

    private static void does(MainNests.Nest first, int does, long now) {
        first.hand.does = does;
        first.hand.since = now;
    }

    /** The one caught walks again; {@code taken} by a strand, its hold goes on (the same grip). */
    private static void release(ServerPlayer player, boolean taken) {
        if (player != null && !taken) {
            Root.grip(player, false);
        }
    }

    /** Whose hand it is, in whatever level they are now (null: gone from the game). */
    private static ServerPlayer player(ServerLevel level, Hand h) {
        return h.who == null ? null : level.getServer().getPlayerList().getPlayer(h.who);
    }

    private static boolean there(Lair lair, MainNests.Nest first, ServerPlayer player, double near) {
        return Math.hypot(player.getX() - lair.x - first.at[0] - 0.5, player.getZ() - lair.z - first.at[2] - 0.5) <= near
                && Math.abs(player.getY() - lair.y - first.at[1]) <= LEVEL;
    }

    private static void sound(ServerLevel level, Lair lair, MainNests.Nest first, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, lair.x + first.at[0] + 0.5, lair.y + first.at[1] + 0.4, lair.z + first.at[2] + 0.5, sound,
                SoundSource.HOSTILE, volume, pitch);
    }
}
