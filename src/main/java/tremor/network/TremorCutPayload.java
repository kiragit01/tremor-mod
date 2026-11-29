package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A blow a player strikes at a membrane of flesh ({@code tremor.hollow.cut.Membranes}, a mock), from their client, with
 * where the crosshair meets its plane (u, v in texels of the membrane).
 */
public record TremorCutPayload(int id, float u, float v) implements CustomPacketPayload {

    public static final Type<TremorCutPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "cut"));

    public static final StreamCodec<FriendlyByteBuf, TremorCutPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorCutPayload::write, TremorCutPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeFloat(u);
        buf.writeFloat(v);
    }

    private static TremorCutPayload read(FriendlyByteBuf buf) {
        return new TremorCutPayload(buf.readVarInt(), buf.readFloat(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
