package tremor.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

import java.util.List;

/**
 * The mock of the draught toward the escape tunnel of the hollow: the first cells of the tunnel at the player's feet,
 * from its mouth inward, so the client lets the dust drift into it. Sent with the state of the hollow while the
 * player is inside and the tunnel exists.
 *
 * @param event id of the hollow event
 * @param cells feet cells of the tunnel from the mouth inward (a few)
 */
public record TremorHollowDraughtPayload(int event, List<BlockPos> cells) implements CustomPacketPayload {
    public static final Type<TremorHollowDraughtPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "hollow_draught"));

    public static final StreamCodec<ByteBuf, TremorHollowDraughtPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TremorHollowDraughtPayload::event,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(16)), TremorHollowDraughtPayload::cells,
            TremorHollowDraughtPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
