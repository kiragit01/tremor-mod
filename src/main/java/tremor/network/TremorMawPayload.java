package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A mock ({@code /tremor maw}; the owner, 2026-12-20, of the kills the lead offered him: «пасть из земли звучит
 * интересно, и я думаю её можно попробовать»): the ground's maw closes over whoever stands at {@code x, y, z} (their
 * feet) from game time {@code start}; drawn by {@code tremor.client.awakening.MawMock}. Nothing but the look.
 */
public record TremorMawPayload(double x, double y, double z, long start) implements CustomPacketPayload {
    public static final Type<TremorMawPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "maw"));

    public static final StreamCodec<FriendlyByteBuf, TremorMawPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorMawPayload::write, TremorMawPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeVarLong(start);
    }

    private static TremorMawPayload read(FriendlyByteBuf buf) {
        return new TremorMawPayload(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
