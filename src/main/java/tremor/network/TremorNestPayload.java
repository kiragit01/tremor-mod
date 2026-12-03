package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The strand of a world lair's main nest ({@code tremor.lair.MainNests}), told as it changes (and now and then while it
 * is out): the lair ({@code id}, as {@link TremorLairPayload#heart} tells it), its cave, what the strand does
 * ({@code phase}), its tip {@code tip} blocks out at game time {@code at}, going out or back {@code rate} blocks a tick
 * from then; the sounds it was sent to, each {x, y, z, the sample of its way it set out from} (its way follows from
 * them and the lair's shape, worked out the same on the client); the part cut off it last, from {@code cut} to
 * {@code cutEnd} blocks out at {@code cutAt} (cut below 0: none).
 */
public record TremorNestPayload(int id, int cave, int phase, float tip, long at, float rate, int[] legs, float cut,
                                float cutEnd, long cutAt) implements CustomPacketPayload {
    /** No more legs than this are told (the server keeps fewer). */
    public static final int MOST = 64;

    public static final Type<TremorNestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest"));

    public static final StreamCodec<FriendlyByteBuf, TremorNestPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorNestPayload::write, TremorNestPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(cave);
        buf.writeVarInt(phase);
        buf.writeFloat(tip);
        buf.writeLong(at);
        buf.writeFloat(rate);
        buf.writeVarInt(legs.length);
        for (int v : legs) {
            buf.writeInt(v);
        }
        buf.writeFloat(cut);
        buf.writeFloat(cutEnd);
        buf.writeLong(cutAt);
    }

    private static TremorNestPayload read(FriendlyByteBuf buf) {
        int id = buf.readVarInt(), cave = buf.readVarInt(), phase = buf.readVarInt();
        float tip = buf.readFloat();
        long at = buf.readLong();
        float rate = buf.readFloat();
        int n = buf.readVarInt();
        if (n < 0 || n > 4 * MOST || n % 4 != 0) {
            throw new IllegalArgumentException("A main nest's strand: " + n + " numbers of its legs");
        }
        int[] legs = new int[n];
        for (int i = 0; i < n; i++) {
            legs[i] = buf.readInt();
        }
        return new TremorNestPayload(id, cave, phase, tip, at, rate, legs, buf.readFloat(), buf.readFloat(), buf.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
