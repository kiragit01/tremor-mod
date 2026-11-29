package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * Screen blackout around a move into or out of the hollow (SPEC 9: the player is swallowed, the screen goes dark and
 * the player is moved; the dimension change and the copying of the terrain happen while it is dark).
 *
 * @param dark       true: fade to black and stay black (also over the vanilla loading screen of a dimension change);
 *                   false: fade back in
 * @param fadeTicks  length of the fade in client ticks (0 = at once)
 * @param colour     the cover's colour (RGB): 0 black; {@link #WHITE} the light of the way out over the edge of the
 *                   hollow (with a rush of air); any other the oil closing over the eyes in that colour (the shaft out
 *                   of the Depth's cave and the one it comes up in on the wasteland's shore, {@link #OIL}), drawn as
 *                   hard cells from the screen's edges in; only a fade out sets the colour, the fade back keeps it
 * @param level      how far the fade out goes, 0..1 (1 whole): the oil closing in step by step
 */
public record TremorBlackoutPayload(boolean dark, int fadeTicks, int colour, float level) implements CustomPacketPayload {
    public static final int WHITE = 0xFFFFFF;
    /** The oil's own near-black (oil_still's darkest), for the oil closing over the eyes. */
    public static final int OIL = 0x040406;

    public static final Type<TremorBlackoutPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "blackout"));

    public static final StreamCodec<FriendlyByteBuf, TremorBlackoutPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorBlackoutPayload::write, TremorBlackoutPayload::read);

    public TremorBlackoutPayload {
        fadeTicks = Math.max(0, fadeTicks);
        level = Math.max(0, Math.min(1, level));
    }

    /** A black one. */
    public TremorBlackoutPayload(boolean dark, int fadeTicks) {
        this(dark, fadeTicks, false);
    }

    /** A black one, or the white of the hollow's way out. */
    public TremorBlackoutPayload(boolean dark, int fadeTicks, boolean white) {
        this(dark, fadeTicks, white ? WHITE : 0, 1);
    }

    public boolean white() {
        return colour == WHITE;
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBoolean(dark);
        buf.writeVarInt(fadeTicks);
        buf.writeInt(colour);
        buf.writeFloat(level);
    }

    private static TremorBlackoutPayload read(FriendlyByteBuf buf) {
        return new TremorBlackoutPayload(buf.readBoolean(), buf.readVarInt(), buf.readInt(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
