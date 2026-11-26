package tremor.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * From the client in the Depth's first frame: the skip key held till its button was overgrown, the scene to be
 * skipped to its end ({@code tremor.depth.Depth#onSkip}: the owner, 2026-11-26).
 */
public record TremorDepthSkipPayload() implements CustomPacketPayload {
    public static final Type<TremorDepthSkipPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth_skip"));
    public static final TremorDepthSkipPayload INSTANCE = new TremorDepthSkipPayload();
    public static final StreamCodec<ByteBuf, TremorDepthSkipPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
