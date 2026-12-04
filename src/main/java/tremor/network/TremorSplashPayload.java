package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The oil splashes round the living lairs near a player ({@code tremor.core.lair.OilSplash}), for the client that draws
 * them: the lairs (their heart's x, z and their splashes' seed, three longs each) and the spots broken clean in the
 * chunks round the player ({@link net.minecraft.core.BlockPos#asLong}). Sent when either changes.
 */
public record TremorSplashPayload(long[] lairs, long[] cleaned) implements CustomPacketPayload {
    public static final Type<TremorSplashPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "splash"));

    public static final StreamCodec<FriendlyByteBuf, TremorSplashPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeLongArray(p.lairs);
                buf.writeLongArray(p.cleaned);
            },
            buf -> new TremorSplashPayload(buf.readLongArray(), buf.readLongArray()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
