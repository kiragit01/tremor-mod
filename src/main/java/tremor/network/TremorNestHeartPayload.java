package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The heart of a world lair cave's main nest ({@code tremor.lair.MainNests}, {@code tremor.core.lair.NestHeart}), told as
 * it changes and now and then: the lair ({@code id}, as {@link TremorNestPayload} tells it), its cave, its life
 * {@code life} of {@code most} at game time {@code at}, healing {@code heals} a tick from then (0 while open or whole),
 * and when it was last struck ({@code struck}); its tulip's snakes ({@code tremor.core.lair.NestHeart}): when the tulip
 * opened ({@code opened}, Long.MIN_VALUE: shut), each snake's strikes taken so far ({@code snakeHits}, 8 bits each),
 * when its strike began and at whom ({@code snakeAt}, Long.MIN_VALUE: none; {@code snakeAim}, an entity id) and when it
 * last dodged ({@code snakeDodge}), when it was last parried ({@code snakeReel}) and cut through ({@code snakeCut}: it
 * grows back from then; Long.MIN_VALUE: never); when the nest died ({@code died}, Long.MIN_VALUE: it lives); till when
 * it flinches with its tulip held open, the one it held just cut free ({@code flinch}, Long.MIN_VALUE: not); its breath
 * ({@code tremor.core.lair.NestBreath#breath}): where it stood ({@code breath}) when the nest was last angered
 * ({@code angerAt}) and how angry it was then ({@code anger}); how it died ({@code death},
 * {@code tremor.core.lair.NestHeart#STRUCK}...); the hand at its heart ({@code tremor.core.lair.NestHand}): whose
 * ({@code hand}, an entity id; -1: nobody near), what it does ({@code handDoes}, with {@code NestHand.OFF} the off arm, with
 * {@code NestHand.KEPT} the heart torn out theirs to keep) since when ({@code handSince}), how far the petals holding it are
 * struck through ({@code pried}) and when last ({@code priedAt}, Long.MIN_VALUE: not).
 */
public record TremorNestHeartPayload(int id, int cave, float life, float most, float heals, long at, long struck, long opened,
                                     int snakeHits, long[] snakeAt, int[] snakeAim, long[] snakeDodge, long[] snakeReel,
                                     long[] snakeCut, long died, long flinch, float breath, long angerAt, float anger,
                                     int death, int hand, int handDoes, long handSince, int pried, long priedAt)
        implements CustomPacketPayload {
    public static final Type<TremorNestHeartPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest_heart"));

    public static final StreamCodec<FriendlyByteBuf, TremorNestHeartPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorNestHeartPayload::write, TremorNestHeartPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(cave);
        buf.writeFloat(life);
        buf.writeFloat(most);
        buf.writeFloat(heals);
        buf.writeLong(at);
        buf.writeLong(struck);
        buf.writeLong(opened);
        buf.writeInt(snakeHits);
        for (int i = 0; i < tremor.core.lair.NestSnake.SNAKES; i++) {
            buf.writeLong(snakeAt[i]);
            buf.writeVarInt(snakeAim[i]);
            buf.writeLong(snakeDodge[i]);
            buf.writeLong(snakeReel[i]);
            buf.writeLong(snakeCut[i]);
        }
        buf.writeLong(died);
        buf.writeLong(flinch);
        buf.writeFloat(breath);
        buf.writeLong(angerAt);
        buf.writeFloat(anger);
        buf.writeByte(death);
        buf.writeVarInt(hand + 1);
        buf.writeByte(handDoes);
        buf.writeLong(handSince);
        buf.writeVarInt(pried);
        buf.writeLong(priedAt);
    }

    private static TremorNestHeartPayload read(FriendlyByteBuf buf) {
        int id = buf.readVarInt(), cave = buf.readVarInt();
        float life = buf.readFloat(), most = buf.readFloat(), heals = buf.readFloat();
        long at = buf.readLong(), struck = buf.readLong(), opened = buf.readLong();
        int hits = buf.readInt(), n = tremor.core.lair.NestSnake.SNAKES;
        long[] snakeAt = new long[n], snakeDodge = new long[n], snakeReel = new long[n], snakeCut = new long[n];
        int[] snakeAim = new int[n];
        for (int i = 0; i < n; i++) {
            snakeAt[i] = buf.readLong();
            snakeAim[i] = buf.readVarInt();
            snakeDodge[i] = buf.readLong();
            snakeReel[i] = buf.readLong();
            snakeCut[i] = buf.readLong();
        }
        long died = buf.readLong();
        long flinch = buf.readLong();
        return new TremorNestHeartPayload(id, cave, life, most, heals, at, struck, opened, hits, snakeAt, snakeAim, snakeDodge,
                snakeReel, snakeCut, died, flinch, buf.readFloat(), buf.readLong(), buf.readFloat(), buf.readByte(),
                buf.readVarInt() - 1, buf.readByte(), buf.readLong(), buf.readVarInt(), buf.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
