package tremor.awakening;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.math.Vec3;
import tremor.hollow.HollowDimension;
import tremor.network.TremorPuddlePayload;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A player taken by the swallow's bog comes back out of the ground whatever the outcome that brings them back alive
 * (the owner: as if pulled out of a puddle): as they arrive in a level of the real world from the hollow (the edge's
 * way out, a defeat they survived, a command; a victory is the Awakening's own, {@link Awakening#victorArrived}), a
 * pit of quicksand opens where they arrive ({@link Quicksand#pit}) and they are put into it, the eyes under, under
 * the black (the hand-over, the only move the server makes); the players near are sent a puddle of the bog there
 * ({@link TremorPuddlePayload}), and the player's own client lifts them out once the screen comes back
 * ({@code tremor.client.awakening.ClientRise}). Once out the pit closes and the puddle draws back. Where no quicksand
 * can form they come back as before. Server thread only.
 */
final class BogReturn {
    /** The pit: as wide and deep as a victor's, the eyes put this far under its top. */
    private static final double PIT = 2.0, DEPTH = 2.4, UNDER = 2.0;
    /** Players near (blocks) are sent the puddle. */
    private static final double SEND = 96;
    /** One not out this long (ticks) is let go all the same (the pit closes, lifting them onto it). */
    private static final int LIMIT = 600;

    /**
     * The players the bog took who are not back yet. shortcut: kept in memory only, so after a restart they come back
     * the old way; upgrade by saving it with the player if the bog stays.
     */
    private static final Set<UUID> TAKEN = new HashSet<>();
    private static final List<BogReturn> ALL = new ArrayList<>();
    private static int nextId = 1;

    private final int id = nextId++;
    private final ServerLevel level;
    private final UUID player;
    private final Vec3 focus;
    private final Quicksand pit;
    private final long start;

    private BogReturn(ServerLevel level, UUID player, Vec3 focus, Quicksand pit, long start) {
        this.level = level;
        this.player = player;
        this.focus = focus;
        this.pit = pit;
        this.start = start;
    }

    /** The bog has taken {@code player} into the hollow. */
    static void taken(ServerPlayer player) {
        TAKEN.add(player.getUUID());
    }

    /** No return from under the ground for {@code player} (the victory's own, or dead). */
    static void forget(UUID player) {
        TAKEN.remove(player);
    }

    /**
     * The server stops (after {@link Quicksand#stopAll}, which has put the puddles' mud back): nothing is kept for the
     * next world, neither a puddle holding this one's level nor a player who would come out of one there.
     */
    static void clear() {
        TAKEN.clear();
        ALL.clear();
    }

    /** {@code player} has just arrived in a level: out of the hollow after the bog took them, into a puddle. */
    static void arrived(ServerPlayer player) {
        if (HollowDimension.is(player.level()) || !player.isAlive() || !TAKEN.remove(player.getUUID())) {
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 at = new Vec3(player.getX(), player.getY(), player.getZ());
        if (!Quicksand.fits(level, at, 1)) {
            Tremor.LOGGER.info("Bog return: no quicksand can form where {} comes back, the old way",
                    player.getGameProfile().getName());
            return;
        }
        Quicksand pit = new Quicksand(level, at, 1);
        pit.quiet = true;
        pit.pit(null, PIT, DEPTH);
        player.teleportTo(player.getX(), at.y() - UNDER, player.getZ());
        BogReturn back = new BogReturn(level, player.getUUID(), at, pit, level.getGameTime());
        ALL.add(back);
        back.send(Long.MAX_VALUE);
        Tremor.LOGGER.info("Bog return: {} comes back out of a puddle at {}", player.getGameProfile().getName(),
                Awakening.text(at));
    }

    /** Once a tick: a player out of their puddle (or gone, or too long in it) closes it, and it draws back. */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        for (BogReturn back : List.copyOf(ALL)) {
            if (back.level != level) {
                continue;
            }
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(back.player);
            boolean gone = player == null || player.level() != level || !player.isAlive();
            if (gone || player.getY() >= back.focus.y() - 0.1 || now - back.start > LIMIT) {
                back.pit.closePit(null);
                back.send(now);
                ALL.remove(back);
                Tremor.LOGGER.info("Bog return: {} after {} s", gone ? "gone" : "out of the puddle",
                        (now - back.start) / 20.0);
            }
        }
    }

    private void send(long end) {
        TremorPuddlePayload payload = new TremorPuddlePayload(id, player, focus.x(), focus.y(), focus.z(), start, end);
        for (ServerPlayer near : level.players()) {
            if (near.distanceToSqr(focus.x(), focus.y(), focus.z()) < SEND * SEND) {
                PacketDistributor.sendToPlayer(near, payload);
            }
        }
    }
}
