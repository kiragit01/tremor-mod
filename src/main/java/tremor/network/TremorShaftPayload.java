package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The shaft its player climbs out by, for the client to paint the oil on its rock ({@code tremor.client.lair.ShaftBlots}):
 * the Depth's cave's way out, then the one it comes up in on the wasteland's shore; in the level the player is in.
 *
 * @param cells its open cells ({@code BlockPos.asLong}); none: no shaft
 * @param seed  the oil's own noise
 */
public record TremorShaftPayload(long[] cells, long seed) implements CustomPacketPayload {
    public static final Type<TremorShaftPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "shaft"));

    public static final StreamCodec<FriendlyByteBuf, TremorShaftPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeLongArray(p.cells);
                buf.writeLong(p.seed);
            },
            buf -> new TremorShaftPayload(buf.readLongArray(), buf.readLong()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
