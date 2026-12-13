package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A strand of a world lair's main nest ({@code tremor.lair.MainNests}), told as it changes (and now and then while it
 * is out): the lair ({@code id}, as {@link TremorLairPayload#heart} tells it), its cave, which of the nest's strands
 * ({@code strand}, {@code tremor.core.lair.MainNest#STRANDS}), what the strand does
 * ({@code phase}), its tip {@code tip} blocks out at game time {@code at}, going out or back {@code rate} blocks a tick
 * from then; the sounds it was sent to, each {x, y, z, the sample of its way it set out from} (its way follows from
 * them and the lair's shape, worked out the same on the client); the part cut off it last, from {@code cut} to
 * {@code cutEnd} blocks out at {@code cutAt} (cut below 0: none); the player it holds ({@code held}, an entity id; -1:
 * none) since {@code holdAt} (its tip then {@code tip}; dragged to {@code hang} blocks out, where it hangs them),
 * its tentacles struck so far ({@code hits}, 8 bits each, the
 * strand hauling them the fourth) and when the last went through ({@code freeAt}; -1: not yet); where the hauling
 * strand was struck last ({@code haulAt}, blocks from the legs along it; below 0: not struck); how angry the nest is
 * now ({@code anger}, 0..1: {@code tremor.lair.MainNests#anger}); the last hit on the body it hangs ({@code swayAt},
 * Long.MIN_VALUE: none; its push {@code swayX, swayZ}, blocks of knockback the way the body goes: its clients swing it,
 * {@code tremor.core.lair.NestDrag#swing}); when it last squeezed the body it hangs ({@code squeezeAt}, Long.MIN_VALUE:
 * never: a blow at its heart by someone else, its tentacles tightening). Each sound is told as {@code MainNest.LEG}
 * numbers.
 */
public record TremorNestPayload(int id, int cave, int strand, int phase, float tip, long at, float rate, int[] legs,
                                float cut, float cutEnd, long cutAt, int held, long holdAt, float hang, int hits,
                                long freeAt, float haulAt, float anger, long swayAt, float swayX, float swayZ, long squeezeAt)
        implements CustomPacketPayload {
    /** No more legs than this are told (the server keeps fewer). */
    public static final int MOST = 64;

    public static final Type<TremorNestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest"));

    public static final StreamCodec<FriendlyByteBuf, TremorNestPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorNestPayload::write, TremorNestPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(cave);
        buf.writeVarInt(strand);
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
        buf.writeVarInt(held);
        buf.writeLong(holdAt);
        buf.writeFloat(hang);
        buf.writeInt(hits);
        buf.writeLong(freeAt);
        buf.writeFloat(haulAt);
        buf.writeFloat(anger);
        buf.writeLong(swayAt);
        buf.writeFloat(swayX);
        buf.writeFloat(swayZ);
        buf.writeLong(squeezeAt);
    }

    private static TremorNestPayload read(FriendlyByteBuf buf) {
        int id = buf.readVarInt(), cave = buf.readVarInt(), strand = buf.readVarInt(), phase = buf.readVarInt();
        float tip = buf.readFloat();
        long at = buf.readLong();
        float rate = buf.readFloat();
        int n = buf.readVarInt();
        if (n < 0 || n > tremor.core.lair.MainNest.LEG * MOST || n % tremor.core.lair.MainNest.LEG != 0) {
            throw new IllegalArgumentException("A main nest's strand: " + n + " numbers of its legs");
        }
        int[] legs = new int[n];
        for (int i = 0; i < n; i++) {
            legs[i] = buf.readInt();
        }
        return new TremorNestPayload(id, cave, strand, phase, tip, at, rate, legs, buf.readFloat(), buf.readFloat(),
                buf.readLong(), buf.readVarInt(), buf.readLong(), buf.readFloat(), buf.readInt(), buf.readLong(), buf.readFloat(),
                buf.readFloat(), buf.readLong(), buf.readFloat(), buf.readFloat(), buf.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
