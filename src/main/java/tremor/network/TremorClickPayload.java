package tremor.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/** From the client: the resonant helmet's key pressed ({@code tremor.hearing.Echolocation#click}; the owner, 2026-12-26). */
public record TremorClickPayload() implements CustomPacketPayload {
    public static final Type<TremorClickPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "click"));
    public static final TremorClickPayload INSTANCE = new TremorClickPayload();
    public static final StreamCodec<ByteBuf, TremorClickPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
