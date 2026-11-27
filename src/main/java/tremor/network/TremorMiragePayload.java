package tremor.network;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The pieces of the player's own world cut for the wasteland's mirage ({@code tremor.wasteland.Mirage}), drawn by the
 * client far off as the avalanche comes ({@code tremor.client.render.MirageRenderer}). Sent once the player is in the
 * wasteland; none: no mirage.
 */
public record TremorMiragePayload(List<Piece> pieces) implements CustomPacketPayload {
    /**
     * One whole chunk cut out of the world, 16 by 16 columns and {@code height} blocks high: its cells x first, then z,
     * then y, each 0 for air or one more than its place in {@code palette} (block state ids).
     *
     * @param ground  how high in the piece its ground lies, about (blocks from its bottom)
     * @param grass   the colour of its grass where it was cut, and of its leaves
     */
    public record Piece(int height, int ground, int grass, int foliage, int[] palette, byte[] cells) {
        public int at(int x, int y, int z) {
            return cells[(y * 16 + z) * 16 + x] & 0xFF;
        }
    }

    public static final TremorMiragePayload NONE = new TremorMiragePayload(List.of());

    public static final Type<TremorMiragePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "mirage"));

    public static final StreamCodec<FriendlyByteBuf, TremorMiragePayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeVarInt(p.pieces.size());
                for (Piece piece : p.pieces) {
                    buf.writeVarInt(piece.height);
                    buf.writeVarInt(piece.ground);
                    buf.writeInt(piece.grass);
                    buf.writeInt(piece.foliage);
                    buf.writeVarIntArray(piece.palette);
                    buf.writeByteArray(piece.cells);
                }
            },
            buf -> {
                int n = buf.readVarInt();
                List<Piece> pieces = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    pieces.add(new Piece(buf.readVarInt(), buf.readVarInt(), buf.readInt(), buf.readInt(),
                            buf.readVarIntArray(), buf.readByteArray()));
                }
                return new TremorMiragePayload(pieces);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
