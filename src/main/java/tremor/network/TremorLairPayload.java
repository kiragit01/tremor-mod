package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A pool of oil or a lair in the world ({@code tremor.lair.Lairs}), for the client that draws its black pixel by pixel
 * ({@code tremor.client.lair.LairPaint}): where it is, the shape's seed, and how far its stain reaches over time (it
 * spreads or draws back evenly from {@code r0} at game time {@code t0} to {@code r1} at {@code t1}). Sent to every
 * player near whenever any of it changes; the same record, of other kinds, says it is gone and tells the receiving
 * player to sink into its pool.
 *
 * @param kind  {@link #STATE}, {@link #GONE}, {@link #SINK} or {@link #RELEASE}
 * @param id    the lair, so that a later word about it is about the same one
 * @param x     its middle (blocks); {@code y} about the height of the ground the player was taken from
 * @param stage 0 a pool, 1 and up a lair's stages
 * @param wet   how far from its middle (blocks of the stain's radius) its oil heaves in small blocks
 * @param flags {@link #DIGGING}: its ground is caving in now
 */
public record TremorLairPayload(int kind, int id, double x, double y, double z, long seed, float r0, long t0, float r1,
                                long t1, int stage, float wet, int flags) implements CustomPacketPayload {
    public static final int STATE = 0, GONE = 1, SINK = 2, RELEASE = 3;
    public static final int DIGGING = 1;
    /** Of a lair in the world: the stain round its tunnel's hole (and what the seismograph points to). */
    public static final int WORLD = 2;

    public static final Type<TremorLairPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "lair"));

    public static final StreamCodec<FriendlyByteBuf, TremorLairPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeByte(p.kind);
                buf.writeVarInt(p.id);
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeLong(p.seed);
                buf.writeFloat(p.r0);
                buf.writeLong(p.t0);
                buf.writeFloat(p.r1);
                buf.writeLong(p.t1);
                buf.writeByte(p.stage);
                buf.writeFloat(p.wet);
                buf.writeByte(p.flags);
            },
            buf -> new TremorLairPayload(buf.readByte(), buf.readVarInt(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readLong(), buf.readFloat(), buf.readLong(), buf.readFloat(), buf.readLong(),
                    buf.readByte(), buf.readFloat(), buf.readByte()));

    /** A word about lair {@code id} that needs nothing else: it is gone, or the player sinks or is let go. */
    public static TremorLairPayload of(int kind, int id) {
        return new TremorLairPayload(kind, id, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
