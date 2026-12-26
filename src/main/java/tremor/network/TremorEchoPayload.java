package tremor.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * For one who hears the world as the creature does ({@code tremor.hearing.Echolocation}): it begins, for {@code ticks}; or,
 * {@code ticks} 0, a noise at (x, y, z) that carries {@code reach} blocks, made by the entity {@code who} (-1: by none),
 * {@code creature}: by the creature itself.
 */
public record TremorEchoPayload(int ticks, double x, double y, double z, float reach, int who, boolean creature) implements CustomPacketPayload {
    public static final Type<TremorEchoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "echo"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TremorEchoPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeVarInt(p.ticks);
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeFloat(p.reach);
                buf.writeVarInt(p.who);
                buf.writeBoolean(p.creature);
            },
            buf -> new TremorEchoPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(),
                    buf.readVarInt(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
