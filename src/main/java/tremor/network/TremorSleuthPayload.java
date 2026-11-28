package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * Where a sleuth is ({@code tremor.entity.SleuthLook}): the clients draw it as the ground bulging in texel cuboids
 * ({@code tremor.client.render.SleuthRenderer}), moving smoothly between these.
 *
 * @param id       which sleuth
 * @param present  false: it is gone, its mound sinks away
 * @param gameTime the level's game time of the snapshot
 * @param x        its point, on the face of the ground it is on (a floor, a wall, a roof)
 * @param heading  the way it heads, radians along its face's axes
 * @param seed     its own
 * @param unit     how many texels across its mini blocks are
 */
public record TremorSleuthPayload(int id, boolean present, long gameTime, float x, float y, float z, float heading,
                                  long seed, int unit) implements CustomPacketPayload {
    public static final Type<TremorSleuthPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "sleuth"));

    public static final StreamCodec<FriendlyByteBuf, TremorSleuthPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorSleuthPayload::write, TremorSleuthPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeBoolean(present);
        buf.writeVarLong(gameTime);
        buf.writeFloat(x);
        buf.writeFloat(y);
        buf.writeFloat(z);
        buf.writeFloat(heading);
        buf.writeLong(seed);
        buf.writeVarInt(unit);
    }

    private static TremorSleuthPayload read(FriendlyByteBuf buf) {
        return new TremorSleuthPayload(buf.readVarInt(), buf.readBoolean(), buf.readVarLong(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readLong(), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
