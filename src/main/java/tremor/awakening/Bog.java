package tremor.awakening;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.math.Vec3;
import tremor.network.TremorBellyStainPayload;

/**
 * The oil bog that holds a player for the shards' ritual ({@code tremor.entity.Ritual}; the owner, 2026-11-13: the
 * event must feel inevitable, perhaps an oil bog after the shards that will not let the player move). Wherever the
 * player stands when it opens, the oil wells up round their feet (one continuous stain on the world's pixel grid, the
 * swallow's, drawn by the clients: {@link TremorBellyStainPayload}), the ground under them gives way a little
 * ({@link Quicksand}: real blocks that soften and hold, drawn as they were) so that they stand in it to the knees, and
 * they can neither walk nor jump ({@link Root#grip}: the root's synced modifiers, which the player's own client obeys,
 * {@code tremor.client.awakening.ClientRoot}).
 * <p>
 * Nothing here moves the player's view or body: they sink by their own weight, their client stops their walking, and
 * they look round freely. So nothing puts them back either; what an ordinary player can still do is covered instead:
 * flight and gliding are switched off, a rider is taken off their mount, and a player who does get away from where
 * the bog holds (thrown by a pearl, a piston, a current, a fall) has it form again under their feet as soon as they
 * stand ({@link #tick}). Where the ground cannot turn to mud (bedrock, a floor one block thick, a slab) the stain
 * and the grip hold alone.
 * <p>
 * At the taking the mud gives way all through and the player goes under ({@code taking}); every changed block is put
 * back when the bog closes, at once if the player is gone and else as they step out of it. Server thread only.
 */
public final class Bog {
    /** The held player sinks this deep (blocks): to the knees, and low enough to step out of once let go. */
    static final double HOLD_DEPTH = 0.58;
    /** The ground gives way this fast while it takes hold (blocks a tick). */
    static final double HOLD_RATE = 0.035;
    /** At the end of the taking it has given way this deep (blocks): the whole of a standing player is under. */
    static final double UNDER_DEPTH = 1.9;
    /** A player this far (blocks) from where the bog holds, sideways or up, is out of it: it forms again under them. */
    static final double OUT = 1.3, OUT_UP = 0.7;
    /** ...or this far below (a fall; they sink a good two blocks in it at the taking). */
    static final double OUT_DOWN = 3.2;
    /** The stain draws back over this long once the bog lets go or moves (game ticks). */
    static final int RECEDE_TICKS = 50;
    /** The clients this near are told of the stain (blocks). */
    static final double TOLD = 96;

    private static int nextStain = -1;

    private final ServerLevel level;
    /** Where it holds: the player's feet on the ground as it opened there; null while the player is in the air. */
    private Vec3 at;
    private Quicksand mud;
    private int stain;
    private long stainStart;
    private double depth;

    private Bog(ServerLevel level) {
        this.level = level;
    }

    /** A bog for {@code player}: it takes hold with the first {@link #tick}. */
    public static Bog open(ServerPlayer player) {
        return new Bog(player.serverLevel());
    }

    /**
     * Only the stain of a bog, at {@code place}, holding nobody: for a film of the ritual closing on a place, with the
     * player a camera aside ({@code /tremor ritual at}).
     */
    public static Bog show(ServerLevel level, net.minecraft.world.phys.Vec3 place) {
        Bog bog = new Bog(level);
        bog.at = new Vec3(place.x, place.y, place.z);
        bog.stain = nextStain--;
        bog.stainStart = level.getGameTime();
        bog.tell(-1);
        return bog;
    }

    /** Where it holds now (the feet of the held player on the ground), or null while they are in the air. */
    public net.minecraft.world.phys.Vec3 at() {
        return at == null ? null : new net.minecraft.world.phys.Vec3(at.x(), at.y(), at.z());
    }

    /**
     * Once a tick while it holds {@code player}; {@code under} (0..1): how far the taking has come, the mud giving
     * way with it until the whole of the player is under at 1 (0: it only holds).
     */
    public void tick(ServerPlayer player, double under) {
        Root.grip(player, true);
        if (player.getAbilities().flying) {
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
        if (player.isFallFlying()) {
            player.stopFallFlying();
        }
        if (player.isPassenger()) {
            player.stopRiding(); // the oil has the rider, not the mount
        }
        player.resetFallDistance();
        boolean inMud = mud != null && mud.owns(player.blockPosition());
        if (at != null) {
            double side = Math.hypot(player.getX() - at.x(), player.getZ() - at.z()), up = player.getY() - at.y();
            if (side > OUT || up > OUT_UP || up < -OUT_DOWN) {
                Tremor.LOGGER.info("Bog: {} is {} blocks from where it held; it lets go there", name(player),
                        String.format(java.util.Locale.ROOT, "%.1f", Math.max(side, Math.abs(up))));
                letGo();
            }
        }
        if (at == null && (player.onGround() || inMud)) {
            at = new Vec3(player.getX(), player.getY(), player.getZ());
            mud = new Quicksand(level, at, 0);
            mud.quiet = true;
            depth = 0;
            stain = nextStain--;
            stainStart = level.getGameTime();
            tell(-1);
            level.playSound(null, at.x(), at.y(), at.z(), tremor.sound.TremorSounds.PULL.get(), SoundSource.HOSTILE,
                    1.6F, 0.7F);
            tremor.sound.TrialCues.grip(level, at.x(), at.y(), at.z());
            Tremor.LOGGER.info("Bog: it holds {} at {} {} {}", name(player), (int) Math.floor(at.x()),
                    (int) Math.floor(at.y()), (int) Math.floor(at.z()));
        }
        if (mud != null) {
            // Never back up: what has given way stays so (the mud only softens).
            depth = Math.max(depth, Math.min(depth + HOLD_RATE, HOLD_DEPTH)
                    + (UNDER_DEPTH - HOLD_DEPTH) * Math.max(0, Math.min(1, under)));
            mud.hold(player, depth);
        }
    }

    /**
     * The bog is over for {@code player} (null: gone): the grip goes, the stain draws back and the ground comes back
     * as it was, the blocks the player still stands in once they have stepped out.
     */
    public void close(ServerPlayer player) {
        if (player != null) {
            Root.grip(player, false);
        }
        letGo();
    }

    /** The stain where it held draws back and the mud there goes back to ground. */
    private void letGo() {
        if (at == null) {
            return;
        }
        tell(level.getGameTime());
        if (mud != null) {
            mud.close();
        }
        mud = null;
        at = null;

    }

    /** Tells the clients near of the stain, holding ({@code recede} -1) or drawing back from {@code recede}. */
    private void tell(long recede) {
        PacketDistributor.sendToPlayersNear(level, null, at.x(), at.y(), at.z(), TOLD,
                new TremorBellyStainPayload(stain, at.x(), at.y(), at.z(), stainStart, recede, RECEDE_TICKS, 0));
    }

    private static String name(ServerPlayer player) {
        return player.getGameProfile().getName();
    }
}
