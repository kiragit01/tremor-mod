package tremor.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * Where the sleuths near a player are ({@code tremor.entity.SleuthLook}): the clients draw each as the ground bulging
 * in texel cuboids ({@code tremor.client.render.SleuthRenderer}), moving smoothly between these. One word to a player
 * a tick for all of them (the owner, 2026-11-28: a word for each, ten times a second, came to about 60 KB/s for each
 * player near), packed small ({@link Compact}): each one a step from the id before it, its point in 1/128 block from
 * the player's block.
 *
 * @param gameTime the level's game time of the snapshot
 * @param x        the block the points are told from (the player's)
 * @param ids      the sleuths there now (none on the ticks between)
 * @param points   their points, three to each, on the face of the ground each is on (a floor, a wall, a roof)
 * @param gone     the sleuths gone (went off, their time up): their mounds sink away
 */
public record TremorSleuthPayload(long gameTime, int x, int y, int z, int[] ids, double[] points, int[] gone)
        implements CustomPacketPayload {
    public static final Type<TremorSleuthPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "sleuth"));

    public static final StreamCodec<FriendlyByteBuf, TremorSleuthPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorSleuthPayload::write, TremorSleuthPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarLong(gameTime);
        buf.writeVarInt(Compact.zig(x));
        buf.writeVarInt(Compact.zig(y));
        buf.writeVarInt(Compact.zig(z));
        buf.writeVarInt(ids.length);
        int last = 0;
        for (int i = 0; i < ids.length; i++) {
            buf.writeVarInt(Compact.zig(ids[i] - last));
            last = ids[i];
            buf.writeVarInt(Compact.zig(Compact.steps(points[3 * i], x)));
            buf.writeVarInt(Compact.zig(Compact.steps(points[3 * i + 1], y)));
            buf.writeVarInt(Compact.zig(Compact.steps(points[3 * i + 2], z)));
        }
        buf.writeVarInt(gone.length);
        last = 0;
        for (int id : gone) {
            buf.writeVarInt(Compact.zig(id - last));
            last = id;
        }
    }

    private static TremorSleuthPayload read(FriendlyByteBuf buf) {
        long gameTime = buf.readVarLong();
        int x = Compact.unzig(buf.readVarInt()), y = Compact.unzig(buf.readVarInt()), z = Compact.unzig(buf.readVarInt());
        int[] ids = new int[count(buf)];
        double[] points = new double[ids.length * 3];
        int last = 0;
        for (int i = 0; i < ids.length; i++) {
            ids[i] = last += Compact.unzig(buf.readVarInt());
            points[3 * i] = Compact.point(Compact.unzig(buf.readVarInt()), x);
            points[3 * i + 1] = Compact.point(Compact.unzig(buf.readVarInt()), y);
            points[3 * i + 2] = Compact.point(Compact.unzig(buf.readVarInt()), z);
        }
        int[] gone = new int[count(buf)];
        last = 0;
        for (int i = 0; i < gone.length; i++) {
            gone[i] = last += Compact.unzig(buf.readVarInt());
        }
        return new TremorSleuthPayload(gameTime, x, y, z, ids, points, gone);
    }

    /** How many follow: each takes a byte at least, so never more than the bytes left. */
    private static int count(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > buf.readableBytes()) {
            throw new DecoderException("A sleuths' word tells " + n + " of them in " + buf.readableBytes() + " bytes");
        }
        return n;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
