package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The Depth's creature as a model to look at whole ({@code /tremor depth model}, {@link tremor.core.depth.DepthModel}),
 * for the client of the player who asked: shown in the level they are in, or put away.
 *
 * @param scale  the model is the body at 1:{@code scale}
 * @param skin   the skin's family ({@link TremorDepthPayload#SLICK}...)
 * @param form   the body's shape, by its index in {@code tremor.core.depth.DepthForm.NAMES}
 * @param x      the middle of the model's length, on its axis
 * @param facing the way its eye looks, a horizontal direction's 2D data value (its head lies to the left of one who
 *               looks into the eye)
 * @param maw    the maw: its kind ({@code maw >> 1}: 0 teeth, 1 plates, 2 plates with the whirl inside) and whether
 *               it is told open ({@code maw & 1}; see {@link tremor.core.depth.DepthMaw})
 * @param swim   how fast it glides along its axis head first, model blocks a second (0: it lies still), from the
 *               moment this arrives
 */
public record TremorDepthModelPayload(boolean on, double scale, int skin, int form, double x, double y, double z,
                                      int facing, int maw, double swim)
        implements CustomPacketPayload {
    public static final Type<TremorDepthModelPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth_model"));

    public static final StreamCodec<FriendlyByteBuf, TremorDepthModelPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorDepthModelPayload::write, TremorDepthModelPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeBoolean(on);
        buf.writeDouble(scale);
        buf.writeVarInt(skin);
        buf.writeVarInt(form);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeVarInt(facing);
        buf.writeVarInt(maw);
        buf.writeDouble(swim);
    }

    private static TremorDepthModelPayload read(FriendlyByteBuf buf) {
        return new TremorDepthModelPayload(buf.readBoolean(), buf.readDouble(), buf.readVarInt(), buf.readVarInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarInt(), buf.readVarInt(), buf.readDouble());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
