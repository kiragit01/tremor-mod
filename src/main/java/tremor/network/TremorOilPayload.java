package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The oil creature in the Depth's tunnels ({@code tremor.core.depth.DepthOil}) as its player's client needs it, sent
 * every tick while the player is in the tunnels: the server owns the creature, the client draws its flowing front, its
 * eyes, the lantern's ultraviolet and its charge, and the tunnel's mouth falling in.
 *
 * @param on       whether the creature is on its way (its head is somewhere in the tunnels)
 * @param x        where its head is (world)
 * @param inRock   whether its head is inside what was rock (its eyes are not seen)
 * @param uv       whether the lantern is on ultraviolet
 * @param held     whether the ultraviolet holds it now
 * @param charge   what is left of the ultraviolet's charge, 0..1
 * @param collapse game time the tunnel's mouth began to fall in behind the player in the cave; -1: not yet
 * @param body     the blocks its body fills ({@link net.minecraft.core.BlockPos#asLong}), the head's last
 * @param pilot    whether the client swims the player through the tunnels itself (a film's tool, never in play)
 * @param glow     whether the oil fluoresces faintly under the ultraviolet ({@code /tremor depth glow}, to compare)
 * @param stains   rock the stain is coming to, in pairs: its place (packed) and the game tick it goes black at
 * @param fullFill whether the stain inks every texel of a block before it turns ({@code /tremor depth oil fill full},
 *                 the default) or lands loose, in big splats ({@code loose})
 * @param slow     whether the pilot plays a slow player (60% of the swim, breathing twice as long as needed)
 * @param searAt   the block of oil the ultraviolet sears now ({@link net.minecraft.core.BlockPos#asLong}), for its hiss and
 *                 wisps; {@code Long.MIN_VALUE} if none
 * @param look     which eyes and which glint it is drawn with ({@link tremor.core.depth.DepthOilLook#pack}; {@code
 *                 /tremor depth oil eyes|glint}, for the owner to compare)
 * @param falter   how much the plain lamp's beam is dimmed this tick as the oil closes in, 0..1
 *                 ({@link tremor.core.depth.DepthLampFalter}): its lens flickers and its sputter sounds by it
 * @param same     whether the body and the stains are as last told (the server sends them only when they change, with
 *                 a word of the scene and once a second besides): {@code body} and {@code stains} come empty and the
 *                 client keeps its last ({@link #withPartsOf})
 */
public record TremorOilPayload(boolean on, double x, double y, double z, boolean inRock, boolean uv, boolean held,
                               float charge, long collapse, long[] body, boolean pilot,
                               boolean glow, long[] stains, boolean fullFill, boolean slow, long searAt, byte look,
                               float falter, boolean same)
        implements CustomPacketPayload {
    public static final TremorOilPayload NONE = new TremorOilPayload(false, 0, 0, 0, false, false, false, 1, -1,
            new long[0], false, true, new long[0], true, false, Long.MIN_VALUE,
            tremor.core.depth.DepthOilLook.pack(tremor.core.depth.DepthOilLook.DEFAULT_EYES, tremor.core.depth.DepthOilLook.DEFAULT_GLINT), 0f,
            false);

    /** This word with the body and the stains of {@code last}, the word before it, in place of its own (empty, same). */
    public TremorOilPayload withPartsOf(TremorOilPayload last) {
        return new TremorOilPayload(on, x, y, z, inRock, uv, held, charge, collapse, last.body, pilot, glow, last.stains,
                fullFill, slow, searAt, look, falter, false);
    }

    public static final Type<TremorOilPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth_oil"));

    public static final StreamCodec<FriendlyByteBuf, TremorOilPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorOilPayload::write, TremorOilPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeBoolean(on);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeBoolean(inRock);
        buf.writeBoolean(uv);
        buf.writeBoolean(held);
        buf.writeFloat(charge);
        buf.writeLong(collapse);
        buf.writeLongArray(body);
        buf.writeBoolean(pilot);
        buf.writeBoolean(glow);
        buf.writeLongArray(stains);
        buf.writeBoolean(fullFill);
        buf.writeBoolean(slow);
        buf.writeLong(searAt);
        buf.writeByte(look);
        buf.writeFloat(falter);
        buf.writeBoolean(same);
    }

    private static TremorOilPayload read(FriendlyByteBuf buf) {
        return new TremorOilPayload(buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readFloat(), buf.readLong(), buf.readLongArray(),
                buf.readBoolean(), buf.readBoolean(), buf.readLongArray(), buf.readBoolean(), buf.readBoolean(), buf.readLong(),
                buf.readByte(), buf.readFloat(), buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
