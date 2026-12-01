package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The faces of a won world lair's web the shears took off ({@code tremor.lair.VineScrape}), all of them, told with every
 * word of the lair ({@link TremorLairPayload#heart}, the same {@code id}) and as one is taken: each the block's
 * {@code tremor.core.lair.LairShape#key} (from the lair's mouth) shifted left by 3, its side in the low bits. The client
 * thins the web out there ({@code tremor.client.lair.WorldLairClient#acceptScraped}).
 */
public record TremorVinePayload(int id, long[] faces) implements CustomPacketPayload {
    /** No more are kept of a lair (a won lair's mouth has some hundreds of faces of web). */
    public static final int MOST = 4096;

    public static final Type<TremorVinePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "vine"));

    public static final StreamCodec<FriendlyByteBuf, TremorVinePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorVinePayload::write, TremorVinePayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(faces.length);
        for (long face : faces) {
            buf.writeLong(face);
        }
    }

    private static TremorVinePayload read(FriendlyByteBuf buf) {
        int id = buf.readVarInt(), n = buf.readVarInt();
        if (n < 0 || n > MOST) {
            throw new IllegalArgumentException("A lair's scraped vine: " + n + " faces");
        }
        long[] faces = new long[n];
        for (int i = 0; i < n; i++) {
            faces[i] = buf.readLong();
        }
        return new TremorVinePayload(id, faces);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
