package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A word from the server about the trial's sounds ({@code tremor.sound.TrialCues}), for the client that plays them
 * ({@code tremor.client.sound.TrialSounds}): a cue to play, or what {@code /tremor sound} asks of the client that
 * typed it (which variant of a cue it plays, how loud, a cue played on the spot).
 *
 * @param op     {@link #AT} the cue from a place; {@link #OWN} the cue all round the listener; {@link #PICK} the
 *               listener plays variant {@code arg} of the cue from now on; {@link #TRIM} and {@code volume} times as
 *               loud; {@link #TRY} the cue once on the spot, in variant {@code arg} (-1: the picked one); {@link #HUSH}
 *               whatever was tried is let go; {@link #LIST} the listener is told its picks
 * @param cue    the cue's ordinal in {@code tremor.sound.TrialCue}
 * @param x      where it is played from ({@link #AT})
 * @param volume its loudness as a share of the cue's own; {@link #TRIM}: the share kept from now on
 * @param arg    a variant's place among the cue's variants ({@link #PICK}, {@link #TRY}); for {@link #AT} and
 *               {@link #OWN}, after how many ticks it is let go (0: played out)
 */
public record TremorCuePayload(int op, int cue, double x, double y, double z, float volume, float pitch, int arg)
        implements CustomPacketPayload {
    public static final int AT = 0, OWN = 1, PICK = 2, TRIM = 3, TRY = 4, HUSH = 5, LIST = 6;

    public static final Type<TremorCuePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "cue"));

    public static final StreamCodec<FriendlyByteBuf, TremorCuePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorCuePayload::write, TremorCuePayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeByte(op);
        buf.writeVarInt(cue);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
        buf.writeVarInt(arg);
    }

    private static TremorCuePayload read(FriendlyByteBuf buf) {
        return new TremorCuePayload(buf.readByte(), buf.readVarInt(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readFloat(), buf.readFloat(), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
