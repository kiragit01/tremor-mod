package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A player at a membrane of flesh ({@code tremor.hollow.cut.Membranes}, a mock), from their client: a blow at it
 * ({@link #BLOW}), a tick of attack held on it ({@link #HELD}) or attack let go of ({@link #LET_GO}), with where the
 * crosshair meets its plane (u, v in texels of the membrane, maybe off it).
 */
public record TremorCutPayload(int id, int act, float u, float v) implements CustomPacketPayload {
    public static final int BLOW = 0, HELD = 1, LET_GO = 2;

    public static final Type<TremorCutPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "cut"));

    public static final StreamCodec<FriendlyByteBuf, TremorCutPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorCutPayload::write, TremorCutPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeByte(act);
        buf.writeFloat(u);
        buf.writeFloat(v);
    }

    private static TremorCutPayload read(FriendlyByteBuf buf) {
        return new TremorCutPayload(buf.readVarInt(), buf.readByte(), buf.readFloat(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
