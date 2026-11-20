package tremor.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A careful pull out of a cache ({@code tremor.hollow.CarefulPull}) for the player pulling: the block and its face, the
 * seam's seed, the stage (0..3) and the game time its cut starts at; {@code active} false: the pull is over;
 * {@code autopilot}: a test's own hand on the aim ({@code /tremor hollow caches careful autopilot}, for films).
 */
public record TremorCachePullPayload(boolean active, BlockPos pos, int face, long seed, int stage, long stageStart,
                                     boolean autopilot) implements CustomPacketPayload {

    public static final Type<TremorCachePullPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "cache_pull"));

    public static final StreamCodec<FriendlyByteBuf, TremorCachePullPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorCachePullPayload::write, TremorCachePullPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeBlockPos(pos);
        buf.writeVarInt(face);
        buf.writeLong(seed);
        buf.writeVarInt(stage);
        buf.writeVarLong(stageStart);
        buf.writeBoolean(autopilot);
    }

    private static TremorCachePullPayload read(FriendlyByteBuf buf) {
        return new TremorCachePullPayload(buf.readBoolean(), buf.readBlockPos(), Math.floorMod(buf.readVarInt(), 6),
                buf.readLong(), buf.readVarInt(), buf.readVarLong(), buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
