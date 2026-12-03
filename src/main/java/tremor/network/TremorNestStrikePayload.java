package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A stroke at a tentacle of a lair cave's main nest that hangs someone ({@code tremor.lair.MainNests#strike}): the lair
 * as {@link TremorNestPayload} told it ({@code id}), its cave, the tentacle the crosshair rested on.
 */
public record TremorNestStrikePayload(int id, int cave, int tentacle) implements CustomPacketPayload {
    public static final Type<TremorNestStrikePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest_strike"));

    public static final StreamCodec<FriendlyByteBuf, TremorNestStrikePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorNestStrikePayload::write, TremorNestStrikePayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(cave);
        buf.writeVarInt(tentacle);
    }

    private static TremorNestStrikePayload read(FriendlyByteBuf buf) {
        return new TremorNestStrikePayload(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
