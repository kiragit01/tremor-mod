package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

import java.util.UUID;

/**
 * A puddle of the bog a player taken by it comes back out of ({@code tremor.awakening.BogReturn}): where it lies (the
 * ground's top), the player it is for, the game time it starts spreading at and the one it starts drawing back at
 * ({@link Long#MAX_VALUE} while the player is still in it). Sent again with the end once they are out.
 */
public record TremorPuddlePayload(int id, UUID target, double x, double y, double z, long start, long end)
        implements TremorPayload {

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeUUID(target);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeVarLong(start);
        buf.writeVarLong(end);
    }

    static TremorPuddlePayload read(FriendlyByteBuf buf) {
        return new TremorPuddlePayload(buf.readVarInt(), buf.readUUID(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readVarLong(), buf.readVarLong());
    }

}
