package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The belly's ending as its player's client needs it ({@code tremor.wasteland.BellyEnding}): on the shore, where the
 * light over the abyss hangs and since when; at home, the height the player rises to out of the oil (the client lifts
 * its own player: pushed from the server, it would jerk).
 *
 * @param phase {@link #NONE}, {@link #SHORE} or {@link #RISE}
 * @param x     the abyss's centre (SHORE); unused for RISE
 * @param y     the pool's surface (SHORE); the height the player's feet rise to (RISE)
 * @param time  the game time the light began (SHORE)
 */
public record TremorBellyPayload(int phase, double x, double y, double z, long time) implements CustomPacketPayload {
    public static final int NONE = 0, SHORE = 1, RISE = 2;
    public static final TremorBellyPayload INACTIVE = new TremorBellyPayload(NONE, 0, 0, 0, 0);

    public static final Type<TremorBellyPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "belly"));

    public static final StreamCodec<FriendlyByteBuf, TremorBellyPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeVarInt(p.phase);
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeLong(p.time);
            },
            buf -> new TremorBellyPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readLong()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
