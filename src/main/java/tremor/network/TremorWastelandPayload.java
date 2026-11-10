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
 */
public record TremorWastelandPayload(int phase, long waveStart, double originX, double originZ, double dirX,
                                     double dirZ, double travelled, double speed, long reportTime, long seed, double holeX, double holeY, double holeZ)
        implements CustomPacketPayload {
    public static final int NONE = 0;
    public static final int CALM = 1;
    public static final int WAVE = 2;
    public static final int SINKING = 3;
    public static final int CAUGHT = 4;

    public static final TremorWastelandPayload INACTIVE = new TremorWastelandPayload(NONE, -1, 0, 0, 0, 1, 0, 0, 0, 0, 0,
            0, 0);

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
    }

    private static TremorWastelandPayload read(FriendlyByteBuf buf) {
        return new TremorWastelandPayload(buf.readVarInt(), buf.readLong(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readLong(), buf.readLong(),
                buf.readDouble(),
                buf.readDouble(), buf.readDouble());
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
