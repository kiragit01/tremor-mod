package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * How far the hollow's dark has closed in on a loud player ({@code tremor.hollow.level.Hush}), 0 (as wide as the fog
 * goes) .. 1 (as close as it comes), for {@code tremor.client.hollow.HollowHush}. Sent as it changes.
 */
public record TremorHollowDarkPayload(float level) implements CustomPacketPayload {

    public static final Type<TremorHollowDarkPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "hollow_dark"));

    public static final StreamCodec<FriendlyByteBuf, TremorHollowDarkPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorHollowDarkPayload::write, TremorHollowDarkPayload::read);

    public TremorHollowDarkPayload {
        level = Float.isFinite(level) ? Math.max(0, Math.min(1, level)) : 0;
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeFloat(level);
    }

    private static TremorHollowDarkPayload read(FriendlyByteBuf buf) {
        return new TremorHollowDarkPayload(buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
