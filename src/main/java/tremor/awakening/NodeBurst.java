package tremor.awakening;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import tremor.Tremor;
import tremor.advancement.TremorTriggers;
import tremor.block.NodeBlock;
import tremor.block.NodeBlockEntity;
import tremor.block.TremorBlocks;
import tremor.core.behavior.TrapRules;
import tremor.core.burst.NineWaves;
import tremor.core.burst.Visit;
import tremor.entity.Traps;
import tremor.network.TremorBurstPayload;
import tremor.network.TremorNetwork;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * An overfull node bursts (the owner, 2026-12-22 to 25): it draws its oil in, falls silent and beats nine times
 * ({@link NineWaves}), one of those it holds let go with every beat; with the ninth the ground is torn into its rift. Under
 * an open sky that sky lights up then, and the big creature's rings come down out of it to every player near
 * ({@link Visit}). Once the light is gone, all it held come up beside the rift, angry. What is seen of it is the clients'
 * ({@code tremor.client.render.BurstRenderer}). A node whose world is left before the ninth beat keeps what it holds and
 * begins anew ({@link NodeBlockEntity}); after it, those still to come are let out before the world is saved. Server thread
 * only.
 */
public final class NodeBurst {
    /** The rift's crack runs this long before the ground opens (ticks): {@code Craters}' own. */
    private static final int CRACKS = 24;
    private static final int NINTH = ticks(NineWaves.NINTH);
    /** Its rift is this deep or deeper where the node was (blocks). */
    private static final int LEAST_DEPTH = 32;
    /** Those it held come up this long after the ninth beat: as the last of the light goes; where there is no sky, sooner. */
    private static final int LIGHT_GONE = ticks(NineWaves.FAILS + NineWaves.LIGHT_GOES), SOON = 40;

    private static final List<Running> RUNNING = new ArrayList<>();

    private static final class Running {
        final ServerLevel level;
        final BlockPos at;
        final int held;
        final NineWaves.Scene scene;
        /** Its rift is being torn. */
        boolean torn;

        Running(ServerLevel level, BlockPos at, int held, NineWaves.Scene scene) {
            this.level = level;
            this.at = at;
            this.held = held;
            this.scene = scene;
        }

        long age() {
            return level.getGameTime() - scene.from();
        }
    }

    private NodeBurst() {
    }

    /** Whether the big creature can come down here: out of the sky of a world, not of a place of the mod's own. */
    public static boolean underSky(Level level) {
        return level.dimensionType().hasSkyLight() && !level.dimension().location().getNamespace().equals(Tremor.MODID);
    }

    /** The rift of the scene: the same on both sides. */
    public static RiftShape rift(NineWaves.Scene s) {
        return new RiftShape(s.length(), s.yaw(), s.seed(), TrapRules.RIFT_WIDE);
    }

    /** The node took one too many. */
    public static void begin(ServerLevel level, NodeBlockEntity node) {
        BlockPos at = node.getBlockPos().immutable();
        start(level, at, node.held(), 0);
        node.bursts();
        for (ServerPlayer player : near(level, at)) { // nothing but its own is heard
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(null, SoundSource.MUSIC));
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(null, SoundSource.AMBIENT));
        }
        node.drawIn(level, 24);
        sound(level, at, TremorSounds.PULL.get(), 2, 0.6f);
        sound(level, at, TremorSounds.SIGH.get(), 1.4f, 0.55f);
    }

    /**
     * What held {@code held}, more than a node has places for, is gone from {@code at} (blown up as it was beating, or
     * carried by one who died): it is torn open at once, without its first eight beats. Nothing if it is being torn already.
     */
    public static void atOnce(ServerLevel level, BlockPos at, int held) {
        for (Running it : RUNNING) {
            if (it.torn && it.level == level && it.at.equals(at)) {
                return;
            }
        }
        RUNNING.removeIf(it -> it.level == level && it.at.equals(at));
        start(level, at.immutable(), held, NINTH - CRACKS);
    }

    private static void start(ServerLevel level, BlockPos at, int held, int age) {
        int length = TrapRules.riftLength(held, NodeBlock.capacity());
        float yaw = across(level, at);
        long seed = at.asLong() ^ level.getSeed();
        while (new RiftShape(length, yaw, seed, TrapRules.RIFT_WIDE).depth() < LEAST_DEPTH) {
            seed++;
        }
        NineWaves.Scene scene = new NineWaves.Scene(at.getX(), at.getY(), at.getZ(), length, yaw, seed, level.getGameTime() - age);
        RUNNING.add(new Running(level, at, held, scene));
        Tremor.LOGGER.info("An overfull node bursts at {} in {}: it held {}, a rift {} long", at.toShortString(),
                level.dimension().location(), held, scene.length());
        send(level, at, scene);
    }

    /**
     * The way its rift runs: across the way to whoever stands nearest, a little aslant, so that it opens before them, not
     * along the line they stand on (as in the film the owner chose, 2026-12-23).
     */
    private static float across(ServerLevel level, BlockPos at) {
        Vec3 node = Vec3.atCenterOf(at);
        return near(level, at).stream().map(ServerPlayer::position).min(Comparator.comparingDouble(node::distanceToSqr))
                .map(p -> (float) Math.toDegrees(Math.atan2(node.x - p.x, p.z - node.z)) + (level.random.nextBoolean() ? 78 : 102))
                .orElseGet(() -> level.random.nextFloat() * 360);
    }

    private static void send(ServerLevel level, BlockPos at, NineWaves.Scene s) {
        for (ServerPlayer player : near(level, at)) {
            TremorNetwork.sendToPlayer(player, new TremorBurstPayload(s));
        }
    }

    /** Whoever is as near as such a rift is long. */
    private static List<ServerPlayer> near(ServerLevel level, BlockPos at) {
        return level.getPlayers(player -> player.blockPosition().closerThan(at, TrapRules.RIFT_MOST));
    }

    private static int ticks(double seconds) {
        return (int) Math.round(seconds * 20);
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (Running it : List.copyOf(RUNNING)) {
            if (over(it)) {
                RUNNING.remove(it);
            }
        }
    }

    private static boolean over(Running it) {
        ServerLevel level = it.level;
        BlockPos at = it.at;
        long t = it.age();
        if (t < NINTH) {
            if (!it.torn && !level.isLoaded(at)) {
                return true; // it begins anew as its chunk comes back
            }
            NodeBlockEntity node = level.getBlockEntity(at) instanceof NodeBlockEntity n && n.bursting() ? n : null;
            if (node == null && !it.torn && t < NINTH - CRACKS) { // taken away by a command: nothing comes of it
                send(level, at, new NineWaves.Scene(it.scene.x(), it.scene.y(), it.scene.z(), 0, 0, 0, 0));
                return true;
            }
            for (int k = 0; k < NineWaves.WAVES - 1; k++) {
                if (node != null && t == ticks(NineWaves.beat(k))) {
                    node.letsGo();
                    sound(level, at, TremorSounds.NODE_BEAT.get(), 2 + 0.3f * k, 0.95f - 0.05f * k);
                    sound(level, at, TremorSounds.THUMP.get(), 1 + 0.3f * k, 0.8f - 0.05f * k);
                }
            }
            if (t >= NINTH - CRACKS && !it.torn) {
                it.torn = true;
                Craters.tear(level, at.above(), rift(it.scene), "an overfull node bursts");
            }
            return false;
        }
        boolean sky = underSky(level);
        if (t == NINTH) {
            if (level.getBlockEntity(at) instanceof NodeBlockEntity node) {
                node.clearContent(); // they are let go here, not by its breaking
                level.destroyBlock(at, false);
            }
            sound(level, at, TremorSounds.NODE_BEAT.get(), 5, 0.5f);
            sound(level, at, TremorSounds.CRACK.get(), 4, 0.6f);
            sound(level, at, TremorSounds.RAGE.get(), 4, 0.6f);
            sound(level, at, SoundEvents.GENERIC_EXPLODE, 4, 0.5f);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.NODE.get().defaultBlockState()),
                    at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 60, 1.2, 0.6, 1.2, 0.4);
            for (ServerPlayer player : near(level, at)) {
                TremorTriggers.fire(TremorTriggers.BURST, player);
            }
        }
        if (sky) {
            visit(it, t);
        }
        if (t < NINTH + (sky ? LIGHT_GONE : SOON)) {
            return false;
        }
        Traps.release(level, at, it.held, 0, rift(it.scene));
        return true;
    }

    /** What is heard of the light and of the creature: at every player's own ears, the sky is everywhere. */
    private static void visit(Running it, long t) {
        double flash = NineWaves.NINTH + NineWaves.FLASH;
        if (t == ticks(flash)) {
            everywhere(it, SoundEvents.BEACON_ACTIVATE, 1.5f, 0.5f);
            everywhere(it, TremorSounds.HUM.get(), 1.2f, 0.7f);
        }
        if (t == ticks(flash + Visit.LOW - 1.5)) {
            everywhere(it, SoundEvents.TRIDENT_RIPTIDE_3, 1, 0.5f);
        }
        if (t == ticks(flash + Visit.LOW)) {
            everywhere(it, TremorSounds.SIGH.get(), 1.4f, 0.5f);
        }
        if (t == ticks(flash + Visit.SNAPS)) {
            everywhere(it, TremorSounds.PULL.get(), 1.5f, 0.8f);
            everywhere(it, TremorSounds.THUMP.get(), 1.2f, 0.6f);
        }
        if (t == ticks(flash + Visit.GONE)) {
            everywhere(it, SoundEvents.BEACON_DEACTIVATE, 1.2f, 0.5f);
        }
    }

    private static void everywhere(Running it, SoundEvent sound, float volume, float pitch) {
        for (ServerPlayer player : near(it.level, it.at)) {
            player.playNotifySound(sound, SoundSource.HOSTILE, volume, pitch);
        }
    }

    private static void sound(ServerLevel level, BlockPos at, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, at, sound, SoundSource.HOSTILE, volume, pitch);
    }

    /** Those of a torn one come out before the world is saved; one whose node still stands keeps them. */
    public static void onServerStopping(ServerStoppingEvent event) {
        for (Running it : RUNNING) {
            if (it.age() >= NINTH || !(it.level.getBlockEntity(it.at) instanceof NodeBlockEntity)) {
                Traps.release(it.level, it.at, it.held, 0, rift(it.scene));
            }
        }
        RUNNING.clear();
    }
}
