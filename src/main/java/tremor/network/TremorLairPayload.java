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
 * @param kind  {@link #STATE}, {@link #GONE}, {@link #SINK}, {@link #RELEASE}, {@link #HEART} or {@link #MEND}
 * @param id    the lair, so that a later word about it is about the same one
 * @param x     its middle (blocks); {@code y} about the height of the ground the player was taken from
 * @param stage 0 a pool, 1 and up a lair's stages
 * @param wet   how far from its middle (blocks of the stain's radius) its oil heaves in small blocks
 * @param flags {@link #DIGGING}: its ground is caving in now
 */
public record TremorLairPayload(int kind, int id, double x, double y, double z, long seed, float r0, long t0, float r1,
                                long t1, int stage, float wet, int flags) implements CustomPacketPayload {
    public static final int STATE = 0, GONE = 1, SINK = 2, RELEASE = 3;
    /** A block a world lair mends ({@link #mend}): its cell in {@code x, y, z}. */
    public static final int MEND = 5;
    public static final int DIGGING = 1;
    /** Of a lair in the world: the stain round its mouth (and what the seismograph points to). */
    public static final int WORLD = 2;
    /** A lair in the world itself, for the client that draws its veins and its heart ({@link #heart}). */
    public static final int HEART = 4;
    /** Of a {@link #HEART}: it was won, {@code t0} the game time it was ({@link #won}). */
    public static final int WON = 8;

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

    /**
     * A lair in the world (kind {@link #HEART}): its mouth at {@code x, y, z} (the first air over the ground there),
     * its seed and sizes (its shape follows from them, {@code tremor.core.lair.LairShape}), the heart's stage (-1: it
     * is gone), the game time of its next beat and the ticks between beats. In the stains' record, so that no packet
     * is added: {@code r0} carries the sizes, {@code t0} the next beat (once it is won, with no heart to beat, the game
     * time it was won, {@code won}: MIN_VALUE if it was not), {@code r1} the ticks between beats, {@code wet} the
     * closing's front while it comes on behind its runner (points of the way; 0: it is not closing), {@code t1} its
     * grip ({@link #grip}).
     */
    public static TremorLairPayload heart(int id, int x, int y, int z, long seed, int chambers, int sleepers,
                                          int sentries, int caches, int stage, long nextBeat, int period, float front,
                                          long grip, int more, long won) {
        boolean wasWon = won != Long.MIN_VALUE;
        return new TremorLairPayload(HEART, id, x, y, z, seed, chambers | sleepers << 4 | sentries << 8 | caches << 12
                | more << 16, wasWon ? won : nextBeat, period, grip, stage, front, wasWon ? WORLD | WON : WORLD);
    }

    /** Of a {@link #HEART}: the game time it was won (its web dries away from then), or MIN_VALUE: it was not. */
    public long won() {
        return (flags & WON) != 0 ? t0 : Long.MIN_VALUE;
    }

    /**
     * Of a {@link #HEART}: how many fingers its grip has besides its own (a lair whose raids failed:
     * {@code Grip.fingers(shape, seed, more)}). In {@code r0} over the sizes (a float holds it exactly).
     */
    public int more() {
        return (int) r0 >> 16 & 3;
    }

    /** Of a {@link #HEART}: its grip, each finger broken away or not and the looks of its points ({@code Grip.pack}). */
    public long grip() {
        return t1;
    }

    /** Of a {@link #HEART}: how many caves, sleepers round the heart, sleepers in each other cave, caches. */
    public int[] sizes() {
        int packed = (int) r0;
        return new int[]{packed & 15, packed >> 4 & 15, packed >> 8 & 15, packed >> 12 & 15};
    }

    /**
     * A block a world lair mends at {@code pos} ({@code tremor.lair.LairMend#regrow}), for the client that draws it: in
     * {@code id} 1 if by the experimental vine, 0 if it slides back in (the oil round its hole is drawn either way).
     */
    public static TremorLairPayload mend(net.minecraft.core.BlockPos pos, boolean vine) {
        return new TremorLairPayload(MEND, vine ? 1 : 0, pos.getX(), pos.getY(), pos.getZ(), 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** A word about lair {@code id} that needs nothing else: it is gone, or the player sinks or is let go. */
    public static TremorLairPayload of(int kind, int id) {
        return new TremorLairPayload(kind, id, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
