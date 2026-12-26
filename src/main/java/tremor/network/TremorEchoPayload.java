package tremor.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * For one who hears the world as the creature does ({@code tremor.hearing.Echolocation}): it begins, for {@code ticks}; or,
 * {@code ticks} 0, a noise at (x, y, z) that carries {@code reach} blocks, made by the entity {@code who} (-1: by none),
 * {@code creature}: by the creature itself.
 */
public record TremorEchoPayload(int ticks, double x, double y, double z, float reach, int who, boolean creature) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(ticks);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(reach);
        buf.writeVarInt(who);
        buf.writeBoolean(creature);
    }

    static TremorEchoPayload read(FriendlyByteBuf buf) {
        return new TremorEchoPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(),
                buf.readVarInt(), buf.readBoolean());
    }
}
