package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;
import tremor.core.burst.NineWaves;

/**
 * An overfull node bursts ({@code tremor.awakening.NodeBurst}), drawn by {@code tremor.client.render.BurstRenderer}. The same
 * place told again: it is at another moment of it now; its rift 0 long: nothing comes of it.
 */
public record TremorBurstPayload(NineWaves.Scene scene) implements CustomPacketPayload {
    public static final Type<TremorBurstPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "burst"));

    public static final StreamCodec<FriendlyByteBuf, TremorBurstPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                NineWaves.Scene s = p.scene;
                buf.writeInt(s.x());
                buf.writeInt(s.y());
                buf.writeInt(s.z());
                buf.writeVarInt(s.length());
                buf.writeFloat(s.yaw());
                buf.writeLong(s.seed());
                buf.writeLong(s.from());
            },
            buf -> new TremorBurstPayload(new NineWaves.Scene(buf.readInt(), buf.readInt(), buf.readInt(), buf.readVarInt(),
                    buf.readFloat(), buf.readLong(), buf.readLong())));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
