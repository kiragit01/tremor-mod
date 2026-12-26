package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import tremor.core.burst.NineWaves;

/**
 * An overfull node bursts ({@code tremor.awakening.NodeBurst}), drawn by {@code tremor.client.render.BurstRenderer}. The same
 * place told again: it is at another moment of it now; its rift 0 long: nothing comes of it.
 */
public record TremorBurstPayload(NineWaves.Scene scene) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeInt(scene.x());
        buf.writeInt(scene.y());
        buf.writeInt(scene.z());
        buf.writeVarInt(scene.length());
        buf.writeFloat(scene.yaw());
        buf.writeLong(scene.seed());
        buf.writeLong(scene.from());
    }

    static TremorBurstPayload read(FriendlyByteBuf buf) {
        return new TremorBurstPayload(new NineWaves.Scene(buf.readInt(), buf.readInt(), buf.readInt(), buf.readVarInt(),
                buf.readFloat(), buf.readLong(), buf.readLong()));
    }
}
