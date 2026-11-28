package tremor.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * The mock of the draught toward the escape tunnel of the hollow: the first cells of the tunnel at the player's feet,
 * from its mouth inward, so the client lets the dust drift into it. Sent with the state of the hollow while the
 * player is inside and the tunnel exists.
 *
 * @param event id of the hollow event
 * @param cells feet cells of the tunnel from the mouth inward (a few)
 */
public record TremorHollowDraughtPayload(int event, List<BlockPos> cells) implements TremorPayload {
    /** At most this many cells come in one message. */
    private static final int MAX_CELLS = 16;

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(event);
        buf.writeCollection(cells, FriendlyByteBuf::writeBlockPos);
    }

    static TremorHollowDraughtPayload read(FriendlyByteBuf buf) {
        int event = buf.readVarInt();
        return new TremorHollowDraughtPayload(event, buf.readCollection(n -> {
            if (n > MAX_CELLS) {
                throw new io.netty.handler.codec.DecoderException(n + " cells, at most " + MAX_CELLS);
            }
            return new ArrayList<>(n);
        }, FriendlyByteBuf::readBlockPos));
    }
}
