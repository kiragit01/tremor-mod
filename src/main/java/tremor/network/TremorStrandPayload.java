package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A stroke at a strand across the hollow's way ({@code tremor.hollow.parts.HollowPart#cut}): the strand's part
 * ({@code id}, its entity's) and where along it the crosshair rested ({@code at}, 0..1 from its first end).
 */
public record TremorStrandPayload(int id, float at) implements CustomPacketPayload {
    public static final Type<TremorStrandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "strand_strike"));

    public static final StreamCodec<FriendlyByteBuf, TremorStrandPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorStrandPayload::write, TremorStrandPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeFloat(at);
    }

    private static TremorStrandPayload read(FriendlyByteBuf buf) {
        return new TremorStrandPayload(buf.readVarInt(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
