package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The Depth's creature as the server moves it in play ({@link tremor.core.depth.DepthHunt}), every tick while it hunts
 * or lunges: where its head is and which way it faces (the client draws it between the last two), when it ate each
 * shelter; and, sent as soon as they are known, the way the first frame's creature swims up and the route laid when
 * the chase began.
 *
 * @param on      whether the server moves it now; if not, its pose means nothing
 * @param eaten   game tick each shelter was eaten at, by its number on the route (0 unused); -1: not yet
 * @param lunge   game tick it began to rise from below at a player out of bounds; -1: not
 * @param rx      where the route was laid from ({@code ry}, {@code rz} too), its set-off yaw and its first leg; a first
 *                leg of nothing: not laid yet
 * @param wx      the way the first frame's creature swims (level, unit, with {@code wz}); {@code opening} 0 the old
 *                first frame (along the world's x), 1 the creature swimming up
 * @param pilot   the first act's autopilot, a script's tool ({@code /tremor depth autopilot}): 0 off, 1 a flawless
 *                player, 2 a slow one
 * @param legs    the difficulty the route was laid on, which sets its legs ({@link tremor.core.depth.DepthRoute#legs})
 */
public record TremorHuntPayload(boolean on, double x, double y, double z, float fx, float fy, float fz, long[] eaten,
                                long lunge, double rx, double ry, double rz, float yaw, float first, float wx, float wz,
                                int opening, int pilot, int legs)
        implements CustomPacketPayload {
    public static final TremorHuntPayload NONE = new TremorHuntPayload(false, 0, 0, 0, 1, 0, 0, new long[0], -1, 0, 0, 0,
            0, 0, 1, 0, 1, 0, 3);

    public static final Type<TremorHuntPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth_hunt"));

    public static final StreamCodec<FriendlyByteBuf, TremorHuntPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorHuntPayload::write, TremorHuntPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeBoolean(on);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(fx);
        buf.writeFloat(fy);
        buf.writeFloat(fz);
        buf.writeLongArray(eaten);
        buf.writeLong(lunge);
        buf.writeDouble(rx);
        buf.writeDouble(ry);
        buf.writeDouble(rz);
        buf.writeFloat(yaw);
        buf.writeFloat(first);
        buf.writeFloat(wx);
        buf.writeFloat(wz);
        buf.writeVarInt(opening);
        buf.writeVarInt(pilot);
        buf.writeVarInt(legs);
    }

    private static TremorHuntPayload read(FriendlyByteBuf buf) {
        return new TremorHuntPayload(buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readLongArray(), buf.readLong(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    /** Whether the route has been laid. */
    public boolean laid() {
        return first > 0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
