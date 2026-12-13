package tremor.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * The edge of a grown tremor's swallow, a band of its oil on the ground ({@code tremor.core.shape.SwallowRing}), drawn
 * by the client pixel by pixel ({@code tremor.client.awakening.SwallowRingPaint}). Sent again with the same id when it
 * starts drawing back.
 *
 * @param id     the ring, so that a later word about it is about the same one
 * @param x      the middle of the swallow (blocks); {@code y} the height of the ground there
 * @param edge   how far out the mud reaches (blocks)
 * @param start  the game time it starts running round
 * @param recede the game time it starts drawing back, or -1 while it holds
 */
public record TremorSwallowRingPayload(int id, double x, double y, double z, float edge, long start, long recede)
        implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(edge);
        buf.writeLong(start);
        buf.writeLong(recede);
    }

    static TremorSwallowRingPayload read(FriendlyByteBuf buf) {
        return new TremorSwallowRingPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readLong(), buf.readLong());
    }
}
