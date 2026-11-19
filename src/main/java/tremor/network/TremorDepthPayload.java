package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The Depth's scene for its one player's client ({@code tremor.depth.Depth}): the client plays the whole scene from
 * the time it started ({@link tremor.core.depth.DepthMotion}); sent when it starts and whenever a setting changes, and
 * an inactive one at the end.
 *
 * @param start      game time the scene started at (the player out of the black), before the world's first tick for a
 *                   scene moved on in a young world ({@code /tremor depth at}); {@link #NO_SCENE}: no scene
 * @param visibility how far one sees under water (blocks)
 * @param skin       the skin's family ({@link #FLESH}, {@link #EATEN}, ...) in its low four bits, and the look's
 *                   switches over it: {@link #VOXEL} (the old staircase skin instead of the smooth one),
 *                   {@link #GLINT}, {@link #SPECKS}, and from bit 8 the eye's look ({@link #eye})
 * @param x          where the player arrived, which the scene is laid out round
 * @param eye        the eye's width (blocks)
 * @param play       whether the scene goes on into play: the route ({@link tremor.core.depth.DepthRoute}) after the
 *                   first frame
 * @param seed       the route's seed
 * @param chase      game time the creature set off along the route after the player; -1: not yet
 * @param tunnels    game time the player swam into the hole, into the tunnels ({@link tremor.core.depth.DepthTunnels});
 *                   -1: not yet
 */
public record TremorDepthPayload(long start, int visibility, int skin, double x, double y, double z, double eye,
                                 boolean play, long seed, long chase, long tunnels)
        implements CustomPacketPayload {
    /** The skins' families: the two first ones, then the four dark ones in the order of {@code DEPTH_SKINS}. */
    public static final int EATEN = 0, FLESH = 1, SLICK = 2, BASALT = 3, HIDE = 4, GLASS = 5;
    public static final String[] SKIN_NAMES = {"eaten", "flesh", "slick", "basalt", "hide", "glass"};
    /**
     * The look's switches, packed over the skin's family: the old staircase skin, the lantern's glint on the dark
     * skins, their faint specks, and the head's maw as a maelstrom of blocks instead of teeth.
     */
    public static final int VOXEL = 1 << 4, GLINT = 1 << 5, SPECKS = 1 << 6, MAW_WHIRL = 1 << 7;
    /** The head's maw as its hide's plates parting (with {@link #MAW_WHIRL}: and the whirl inside them). */
    public static final int MAW_PLATES = 1 << 13;
    /** With {@link #MAW_WHIRL}: the ring of teeth stays round the whirl ({@code /tremor depth maw teeth-whirl}). */
    public static final int MAW_TEETH = 1 << 14;

    public static int family(int skin) {
        return skin & 15;
    }

    /** The eye's look ({@code tremor.core.depth.DepthLook#AMBER}...), packed from bit 8 over the skin. */
    public static int eye(int skin) {
        return skin >>> 8 & 31;
    }

    /** The tail of lagging blocks switched off ({@code /tremor depth tail off}), packed over the skin. */
    public static final int TAIL_OFF = 1 << 16;

    /** How many blocks a second the tail sheds ({@code /tremor depth tail <n>}), from bit 17; 0: the default. */
    public static int tailRate(int skin) {
        return skin >>> 17 & 0xFF;
    }

    /** No scene ({@link #start}): a start may be negative (a scene moved on before the world's first tick). */
    public static final long NO_SCENE = Long.MIN_VALUE;

    public static final TremorDepthPayload INACTIVE = new TremorDepthPayload(NO_SCENE, 48, EATEN, 0, 0, 0, 12, false, 0, -1, -1);

    public static final Type<TremorDepthPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth"));

    public static final StreamCodec<FriendlyByteBuf, TremorDepthPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorDepthPayload::write, TremorDepthPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeLong(start);
        buf.writeVarInt(visibility);
        buf.writeVarInt(skin);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeDouble(eye);
        buf.writeBoolean(play);
        buf.writeLong(seed);
        buf.writeLong(chase);
        buf.writeLong(tunnels);
    }

    private static TremorDepthPayload read(FriendlyByteBuf buf) {
        return new TremorDepthPayload(buf.readLong(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean(), buf.readLong(), buf.readLong(), buf.readLong());
    }

    public boolean active() {
        return start != NO_SCENE;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
