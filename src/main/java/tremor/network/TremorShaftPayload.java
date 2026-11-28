package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The shaft its player climbs out by, for the client to paint the oil on its rock ({@code tremor.client.lair.ShaftBlots}):
 * the Depth's cave's way out, then the one it comes up in on the wasteland's shore; in the level the player is in.
 *
 * @param cells its open cells ({@code BlockPos.asLong}); none: no shaft
 * @param seed  the oil's own noise
 */
public record TremorShaftPayload(long[] cells, long seed) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeLongArray(cells);
        buf.writeLong(seed);
    }

    static TremorShaftPayload read(FriendlyByteBuf buf) {
        return new TremorShaftPayload(buf.readLongArray(), buf.readLong());
    }
}
