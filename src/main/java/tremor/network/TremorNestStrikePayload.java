package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A stroke at a tentacle of a lair cave's main nest that holds someone ({@code tremor.lair.MainNests#strike}): the lair
 * as {@link TremorNestPayload} told it ({@code id}), its cave, which of the nest's strands, the tentacle the crosshair rested on (one of those that
 * hang them, or {@code tremor.core.lair.NestDrag#HAUL}: the strand hauling them), and for the hauling one where along
 * it ({@code at}, blocks from the legs).
 */
public record TremorNestStrikePayload(int id, int cave, int strand, int tentacle, float at) implements CustomPacketPayload {
    public static final Type<TremorNestStrikePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest_strike"));

    public static final StreamCodec<FriendlyByteBuf, TremorNestStrikePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorNestStrikePayload::write, TremorNestStrikePayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(cave);
        buf.writeVarInt(strand);
        buf.writeVarInt(tentacle);
        buf.writeFloat(at);
    }

    private static TremorNestStrikePayload read(FriendlyByteBuf buf) {
        return new TremorNestStrikePayload(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
