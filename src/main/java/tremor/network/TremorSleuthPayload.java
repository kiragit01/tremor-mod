package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * Where a pixel sleuth is ({@code tremor.entity.SleuthLook}, the look {@code pixel}): the clients draw it as the floor
 * bulging in texel cuboids ({@code tremor.client.render.SleuthRenderer}), moving smoothly between these.
 *
 * @param id       which sleuth
 * @param present  false: it is gone, its mound sinks away
 * @param gameTime the level's game time of the snapshot
 * @param floor    the floor block it is on (its y)
 * @param heading  the way it heads, radians from +x toward +z
 * @param seed     its own
 * @param unit     how many texels across its mini blocks are
 */
public record TremorSleuthPayload(int id, boolean present, long gameTime, float x, float z, int floor, float heading,
                                  long seed, int unit) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeBoolean(present);
        buf.writeVarLong(gameTime);
        buf.writeFloat(x);
        buf.writeFloat(z);
        buf.writeVarInt(floor);
        buf.writeFloat(heading);
        buf.writeLong(seed);
        buf.writeVarInt(unit);
    }

    static TremorSleuthPayload read(FriendlyByteBuf buf) {
        return new TremorSleuthPayload(buf.readVarInt(), buf.readBoolean(), buf.readVarLong(), buf.readFloat(),
                buf.readFloat(), buf.readVarInt(), buf.readFloat(), buf.readLong(), buf.readVarInt());
    }

}
