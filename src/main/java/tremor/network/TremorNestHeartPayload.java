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
 * grows back from then; Long.MIN_VALUE: never); when the nest died ({@code died}, Long.MIN_VALUE: it lives); whether its
 * tulip's roots stand loose ({@code loose}, {@code tremor.core.lair.NestRoots}), each root's state ({@code rootState}: in
 * the rock, pulled out, tied) and when that last changed ({@code rootAt}, Long.MIN_VALUE: never), how far it is drawn out
 * of the floor ({@code rootPull}, lumps), the way it is drawn out toward ({@code rootYaw}, radians round from +x) and when
 * it last jerked back ({@code rootJerk}, Long.MIN_VALUE: never), how far the lair's vine is wound round it ({@code rootTie},
 * 0..1); when its last root was tied, the tulip dying from then ({@code strangled}, Long.MIN_VALUE: not); till when it
 * flinches with its tulip held open, the one it held just cut free or a horn or a bell by it ({@code flinch},
 * Long.MIN_VALUE: not); its breath ({@code tremor.core.lair.NestRoots#breath}): where it stood ({@code breath}) when the
 * nest was last angered ({@code angerAt}) and how angry it was then ({@code anger}); how it died ({@code death},
 * {@code tremor.core.lair.NestHeart#STRUCK}...); when a horn or a bell last flared its tulip open ({@code flared},
 * Long.MIN_VALUE: never).
 */
public record TremorNestHeartPayload(int id, int cave, float life, float most, float heals, long at, long struck, long opened,
                                     int snakeHits, long[] snakeAt, int[] snakeAim, long[] snakeDodge, long[] snakeReel,
                                     long[] snakeCut, long died, boolean loose, int[] rootState, long[] rootAt,
                                     float[] rootPull, float[] rootYaw, long[] rootJerk, float[] rootTie, long strangled,
                                     long flinch, float breath, long angerAt, float anger, int death, long flared)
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
        buf.writeBoolean(loose);
        for (int i = 0; i < tremor.core.lair.NestRoots.MOST; i++) {
            buf.writeByte(rootState[i]);
            buf.writeLong(rootAt[i]);
            buf.writeFloat(rootPull[i]);
            buf.writeFloat(rootYaw[i]);
            buf.writeLong(rootJerk[i]);
            buf.writeFloat(rootTie[i]);
        }
        buf.writeLong(strangled);
        buf.writeLong(flinch);
        buf.writeFloat(breath);
        buf.writeLong(angerAt);
        buf.writeFloat(anger);
        buf.writeByte(death);
        buf.writeLong(flared);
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
        boolean loose = buf.readBoolean();
        int[] rootState = new int[tremor.core.lair.NestRoots.MOST];
        long[] rootAt = new long[tremor.core.lair.NestRoots.MOST], rootJerk = new long[tremor.core.lair.NestRoots.MOST];
        float[] rootPull = new float[tremor.core.lair.NestRoots.MOST], rootYaw = new float[tremor.core.lair.NestRoots.MOST],
                rootTie = new float[tremor.core.lair.NestRoots.MOST];
        for (int i = 0; i < rootState.length; i++) {
            rootState[i] = buf.readByte();
            rootAt[i] = buf.readLong();
            rootPull[i] = buf.readFloat();
            rootYaw[i] = buf.readFloat();
            rootJerk[i] = buf.readLong();
            rootTie[i] = buf.readFloat();
        }
        long strangled = buf.readLong(), flinch = buf.readLong();
        return new TremorNestHeartPayload(id, cave, life, most, heals, at, struck, opened, hits, snakeAt, snakeAim, snakeDodge,
                snakeReel, snakeCut, died, loose, rootState, rootAt, rootPull, rootYaw, rootJerk, rootTie, strangled, flinch,
                buf.readFloat(), buf.readLong(), buf.readFloat(), buf.readByte(), buf.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
