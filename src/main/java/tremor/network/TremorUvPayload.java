package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * From the client in the Depth: whether the attack key is held with the ultraviolet lamp in hand, sent when that
 * changes ({@code tremor.depth.Depth} shines the ultraviolet while it is). Holding the attack key in the air sends the
 * server nothing of its own, so the client says it.
 */
public record TremorUvPayload(boolean held) implements CustomPacketPayload {
    public static final Type<TremorUvPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "uv"));

    public static final StreamCodec<FriendlyByteBuf, TremorUvPayload> STREAM_CODEC =
            StreamCodec.of((buf, p) -> buf.writeBoolean(p.held), buf -> new TremorUvPayload(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
