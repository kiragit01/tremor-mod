package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;

/**
 * Compact state of the entity in the receiver's dimension (SPEC 6.3), sent several times a second to nearby players;
 * the client interpolates between these snapshots. {@code present = false} means there is no entity (then only
 * {@code instance} and {@code gameTime} are meaningful). About 80 bytes on the wire.
 *
 * @param instance  changes whenever the entity is (re)spawned, so the client can drop stale snapshots
 * @param gameTime  level game time the snapshot was taken at
 * @param forward   unit direction of travel (kept while standing)
 * @param phase     animation clock in seconds
 * @param stage     aggression stage (SPEC 8)
 * @param rippleAge game ticks since the latest ground ripple started (SPEC 8, ALERT), at the time of the snapshot;
 *                  {@link #NO_RIPPLE} if there is none (or it is older than that). Sent as an unsigned short.
 * @param lurk      how far the bump has gone into lying in wait, 0..1 ({@link tremor.core.behavior.Ambush}): flat,
 *                  wide and breathing at 1
 * @param leap      the leap across open air the entity is in or comes to, or has just made; null if none
 * @param stretch   how far its hill's near side is drawn out toward {@code prey} ({@code tremor.core.behavior.Growth
 *                  #stretch}): 1 for not at all
 * @param prey      the network id of the player it is drawn out toward, -1 for none
 * @param next      the ticks its states come apart now, or soon (a calm tremor's: {@code TremorRuntime#SLOW_INTERVAL}),
 *                  so the client's playback eases into the wait in time; 0 for not told (it measures them)
 */
public record TremorStatePayload(int instance, boolean present, long gameTime, Vec3 position, Vec3 normal,
                                 Vec3 forward, Vec3 velocity, float amplitude, float phase, Stage stage,
                                 int rippleAge, float lurk, Leap leap, float stretch, int prey, int next)
        implements CustomPacketPayload {

    /** A state whose spacing is not told: every bump but a tremor's own. */
    public TremorStatePayload(int instance, boolean present, long gameTime, Vec3 position, Vec3 normal, Vec3 forward,
                              Vec3 velocity, float amplitude, float phase, Stage stage, int rippleAge, float lurk,
                              Leap leap, float stretch, int prey) {
        this(instance, present, gameTime, position, normal, forward, velocity, amplitude, phase, stage, rippleAge, lurk,
                leap, stretch, prey, 0);
    }

    /** A state whose hill is drawn out toward nobody: every bump but a grown tremor's reaching for its prey. */
    public TremorStatePayload(int instance, boolean present, long gameTime, Vec3 position, Vec3 normal, Vec3 forward,
                              Vec3 velocity, float amplitude, float phase, Stage stage, int rippleAge, float lurk,
                              Leap leap) {
        this(instance, present, gameTime, position, normal, forward, velocity, amplitude, phase, stage, rippleAge, lurk,
                leap, 1, -1);
    }

    /**
     * A leap across a gap of open air: where the entity leaves the ground and where it lands, with the surface normals
     * there. The clients pour the hill over from one to the other as it goes across.
     */
    public record Leap(Vec3 from, Vec3 fromNormal, Vec3 to, Vec3 toNormal) {
    }

    /** {@link #rippleAge} when there is no ripple; also the largest age that is sent. */
    public static final int NO_RIPPLE = 0xFFFF;

    /**
     * The instances of the stalactite crawlers ({@link tremor.entity.StalactiteCrawlers}): from this one down, this
     * many; apart from the tremors (counted up from 1), the drawn-out parts of their leaps (small negative ones) and
     * the shard mounds (from {@link Integer#MIN_VALUE} up).
     */
    public static final int CRAWLER_BASE = -1_000_000_000;
    public static final int CRAWLER_RANGE = 1 << 28;

    /** The second half of that range: the pulses of the resonance arrows (a small ring of copies, no bump). */
    public static final int PULSE_BASE = CRAWLER_BASE - CRAWLER_RANGE / 2;

    /** Whether {@code instance} is a resonance arrow's pulse ({@link #PULSE_BASE}). */
    public static boolean pulse(int instance) {
        return instance <= PULSE_BASE && instance > CRAWLER_BASE - CRAWLER_RANGE;
    }

    /** The last quarter of that range: the rings of tremors' calls, drawn as pulses with {@code RippleParams.call}. */
    public static final int CALL_BASE = PULSE_BASE - CRAWLER_RANGE / 4;

    /** Whether {@code instance} is the ring of a tremor's call ({@link #CALL_BASE}); a {@link #pulse} too. */
    public static boolean call(int instance) {
        return instance <= CALL_BASE && pulse(instance);
    }

    /** Whether {@code instance} is a small creature's (or a pulse's), not a tremor's. */
    public static boolean crawler(int instance) {
        return instance <= CRAWLER_BASE && instance > CRAWLER_BASE - CRAWLER_RANGE;
    }

    public static final Type<TremorStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "state"));

    public static final StreamCodec<FriendlyByteBuf, TremorStatePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorStatePayload::write, TremorStatePayload::read);

    public static TremorStatePayload absent(int instance, long gameTime) {
        return new TremorStatePayload(instance, false, gameTime, Vec3.ZERO, Vec3.UNIT_Y, Vec3.UNIT_X, Vec3.ZERO, 0, 0,
                Stage.DORMANT, NO_RIPPLE, 0, null);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(instance);
        buf.writeBoolean(present);
        buf.writeVarLong(gameTime);
        if (!present) {
            return;
        }
        buf.writeDouble(position.x());
        buf.writeDouble(position.y());
        buf.writeDouble(position.z());
        writeVec(buf, normal);
        writeVec(buf, forward);
        writeVec(buf, velocity);
        buf.writeFloat(amplitude);
        buf.writeFloat(phase);
        buf.writeEnum(stage);
        buf.writeShort(Math.max(0, Math.min(NO_RIPPLE, rippleAge)));
        buf.writeFloat(lurk);
        buf.writeBoolean(leap != null);
        if (leap != null) {
            buf.writeDouble(leap.from().x());
            buf.writeDouble(leap.from().y());
            buf.writeDouble(leap.from().z());
            writeVec(buf, leap.fromNormal());
            buf.writeDouble(leap.to().x());
            buf.writeDouble(leap.to().y());
            buf.writeDouble(leap.to().z());
            writeVec(buf, leap.toNormal());
        }
        buf.writeFloat(stretch);
        buf.writeVarInt(prey);
        buf.writeByte(Math.max(0, Math.min(255, next)));
    }

    private static TremorStatePayload read(FriendlyByteBuf buf) {
        int instance = buf.readVarInt();
        boolean present = buf.readBoolean();
        long gameTime = buf.readVarLong();
        if (!present) {
            return absent(instance, gameTime);
        }
        Vec3 position = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        Vec3 normal = readVec(buf);
        Vec3 forward = readVec(buf);
        Vec3 velocity = readVec(buf);
        float amplitude = buf.readFloat();
        float phase = buf.readFloat();
        Stage stage = buf.readEnum(Stage.class);
        int rippleAge = buf.readUnsignedShort();
        float lurk = buf.readFloat();
        Leap leap = null;
        if (buf.readBoolean()) {
            Vec3 from = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3 fromNormal = readVec(buf);
            Vec3 to = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            leap = new Leap(from, fromNormal, to, readVec(buf));
        }
        float stretch = buf.readFloat();
        int prey = buf.readVarInt();
        int next = buf.readUnsignedByte();
        return new TremorStatePayload(instance, true, gameTime, position, normal, forward, velocity, amplitude, phase,
                stage, rippleAge, lurk, leap, stretch, prey, next);
    }

    static void writeVec(FriendlyByteBuf buf, Vec3 v) {
        buf.writeFloat((float) v.x());
        buf.writeFloat((float) v.y());
        buf.writeFloat((float) v.z());
    }

    static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
