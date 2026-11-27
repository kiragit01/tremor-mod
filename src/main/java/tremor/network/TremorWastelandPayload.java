package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The wasteland's event as its one player's client needs it ({@code tremor.wasteland.Wasteland}): the phase, and what
 * the client needs to draw the wave the same way the server measures it ({@link tremor.core.shape.FrontField}). Sent
 * on every change of phase; an inactive one ({@link #NONE}) at the end.
 *
 * @param phase     {@link #NONE}, {@link #CALM}, {@link #WAVE}, {@link #SINKING} or {@link #CAUGHT}
 * @param waveStart game time the wave started at; -1 before it starts
 * @param travelled how far the front has moved from its origin at game time {@code reportTime}, moving on at
 *                  {@code speed} blocks a second ({@link tremor.core.shape.FrontTrajectory}); reported every few ticks
 * @param holeX     where the hole is (its centre), for the drawing to know where the scene is
 * @param look      how the wave's body is drawn: {@link #LOOK_PLAIN}, {@link #LOOK_OIL} or {@link #LOOK_CHAOS}
 * @param chaosTicks in the chaos look, about how often each copy changes its block (ticks)
 * @param arriveX   where the player arrives in the run's region (the petals of arrival are blown there)
 * @param hillWoke  the game time each sleeping hill was woken at ({@link tremor.core.shape.WaveHills}), -1 while it
 *                  sleeps; empty before the wave
 * @param hillAims  where each strikes, x then z (its home until it strikes)
 * @param touched   the game time a sleeping hill last touched the player (-1: none yet): the client throws its own
 *                  player off the hill and holds its jumps a moment ({@code tremor.client.wasteland.WastelandGround})
 */
public record TremorWastelandPayload(int phase, long waveStart, double originX, double originZ, double dirX,
                                     double dirZ, double travelled, double speed, long reportTime, long seed, double holeX, double holeY, double holeZ,
                                     int look, int chaosTicks, double arriveX, double arriveZ, long[] hillWoke,
                                     double[] hillAims, long touched)
        implements CustomPacketPayload {
    /**
     * The wave's body all its own ground, or a crust of ground over the creature's oil, or every copy a random block
     * changing all the time.
     */
    public static final int LOOK_PLAIN = 0, LOOK_OIL = 1, LOOK_CHAOS = 2;
    public static final int NONE = 0;
    public static final int CALM = 1;
    public static final int WAVE = 2;
    public static final int SINKING = 3;
    public static final int CAUGHT = 4;

    public static final TremorWastelandPayload INACTIVE = new TremorWastelandPayload(NONE, -1, 0, 0, 0, 1, 0, 0, 0, 0, 0,
            0, 0, LOOK_CHAOS, 8, 0.5, 0.5, new long[0], new double[0], -1);

    public static final Type<TremorWastelandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "wasteland"));

    public static final StreamCodec<FriendlyByteBuf, TremorWastelandPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorWastelandPayload::write, TremorWastelandPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(phase);
        buf.writeLong(waveStart);
        buf.writeDouble(originX);
        buf.writeDouble(originZ);
        buf.writeDouble(dirX);
        buf.writeDouble(dirZ);
        buf.writeDouble(travelled);
        buf.writeDouble(speed);
        buf.writeLong(reportTime);
        buf.writeLong(seed);
        buf.writeDouble(holeX);
        buf.writeDouble(holeY);
        buf.writeDouble(holeZ);
        buf.writeVarInt(look);
        buf.writeVarInt(chaosTicks);
        buf.writeDouble(arriveX);
        buf.writeDouble(arriveZ);
        buf.writeVarInt(hillWoke.length);
        for (long woke : hillWoke) {
            buf.writeLong(woke);
        }
        buf.writeVarInt(hillAims.length);
        for (double aim : hillAims) {
            buf.writeDouble(aim);
        }
        buf.writeLong(touched);
    }

    private static TremorWastelandPayload read(FriendlyByteBuf buf) {
        return new TremorWastelandPayload(buf.readVarInt(), buf.readLong(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readLong(), buf.readLong(),
                buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(), buf.readDouble(),
                readLongs(buf), readDoubles(buf), buf.readLong());
    }

    /** A few per hill: a count past that is a broken packet, never trusted to size an array. */
    private static int count(FriendlyByteBuf buf, int most) {
        int n = buf.readVarInt();
        if (n < 0 || n > most) {
            throw new io.netty.handler.codec.DecoderException("wasteland payload: " + n + " values");
        }
        return n;
    }

    private static long[] readLongs(FriendlyByteBuf buf) {
        long[] out = new long[count(buf, 64)];
        for (int i = 0; i < out.length; i++) {
            out[i] = buf.readLong();
        }
        return out;
    }

    private static double[] readDoubles(FriendlyByteBuf buf) {
        double[] out = new double[count(buf, 128)];
        for (int i = 0; i < out.length; i++) {
            out[i] = buf.readDouble();
        }
        return out;
    }

    /** Whether the wave's field is to be built: from the arrival on, before the wave starts too. */
    public boolean waving() {
        return phase >= CALM;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
