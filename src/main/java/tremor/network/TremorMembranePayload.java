package tremor.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A membrane of flesh across a tunnel and the cut in it as it is now ({@code tremor.hollow.cut.Membranes}, a mock),
 * for the players near it: where it stands ({@code corner} its least corner, {@code alongX}: it runs along x, else
 * along z; {@code wide} by {@code high} blocks, {@code cells} those of them it fills), what it is ({@code seed},
 * {@code way}, {@code look}), the game time it was laid at (its own times are ticks since), and the cut
 * ({@code tremor.hollow.cut.Membrane#sync}: the texels cut, when each was cut and heals, the tear, the vein's cut, the
 * last slip and blow). {@code gone}: it is no more.
 */
public record TremorMembranePayload(int id, boolean gone, BlockPos corner, boolean alongX, int wide, int high,
                                    long cells, long seed, int way, int look, long born, float tornAt, float head,
                                    boolean fromEnd, float slipAt, float stuckUntil, float dentU, float dentV,
                                    float dentAt, int dentPush, int[] cuts, float[] cutAts, float[] healAts)
        implements CustomPacketPayload {
    /** No membrane is wider or higher than this (blocks), nor has more texels cut than it has. */
    private static final int MAX_SIDE = 8;

    public static final Type<TremorMembranePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "membrane"));

    public static final StreamCodec<FriendlyByteBuf, TremorMembranePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorMembranePayload::write, TremorMembranePayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeBoolean(gone);
        buf.writeBlockPos(corner);
        buf.writeBoolean(alongX);
        buf.writeByte(wide);
        buf.writeByte(high);
        buf.writeLong(cells);
        buf.writeLong(seed);
        buf.writeByte(way);
        buf.writeByte(look);
        buf.writeVarLong(born);
        buf.writeFloat(tornAt);
        buf.writeFloat(head);
        buf.writeBoolean(fromEnd);
        buf.writeFloat(slipAt);
        buf.writeFloat(stuckUntil);
        buf.writeFloat(dentU);
        buf.writeFloat(dentV);
        buf.writeFloat(dentAt);
        buf.writeByte(dentPush);
        buf.writeVarInt(cuts.length);
        for (int k = 0; k < cuts.length; k++) {
            buf.writeVarInt(cuts[k]);
            buf.writeFloat(cutAts[k]);
            buf.writeFloat(healAts[k]);
        }
    }

    private static TremorMembranePayload read(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        boolean gone = buf.readBoolean();
        BlockPos corner = buf.readBlockPos();
        boolean alongX = buf.readBoolean();
        int wide = Math.max(1, Math.min(MAX_SIDE, buf.readByte())), high = Math.max(1, Math.min(MAX_SIDE, buf.readByte()));
        long cells = buf.readLong(), seed = buf.readLong();
        int way = buf.readByte(), look = buf.readByte();
        long born = buf.readVarLong();
        float tornAt = buf.readFloat(), head = buf.readFloat();
        boolean fromEnd = buf.readBoolean();
        float slipAt = buf.readFloat(), stuckUntil = buf.readFloat(), dentU = buf.readFloat(), dentV = buf.readFloat(),
                dentAt = buf.readFloat();
        int dentPush = buf.readByte();
        int count = Math.max(0, Math.min(wide * high * 256, buf.readVarInt()));
        int[] cuts = new int[count];
        float[] cutAts = new float[count], healAts = new float[count];
        for (int k = 0; k < count; k++) {
            cuts[k] = buf.readVarInt();
            cutAts[k] = buf.readFloat();
            healAts[k] = buf.readFloat();
        }
        return new TremorMembranePayload(id, gone, corner, alongX, wide, high, cells, seed, way, look, born, tornAt,
                head, fromEnd, slipAt, stuckUntil, dentU, dentV, dentAt, dentPush, cuts, cutAts, healAts);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
