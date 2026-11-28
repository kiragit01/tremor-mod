package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * From the client in the Depth: whether the attack key is held with the ultraviolet lamp in hand, sent when that
 * changes ({@code tremor.depth.Depth} shines the ultraviolet while it is). Holding the attack key in the air sends the
 * server nothing of its own, so the client says it.
 */
public record TremorUvPayload(boolean held) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(held);
    }

    static TremorUvPayload read(FriendlyByteBuf buf) {
        return new TremorUvPayload(buf.readBoolean());
    }
}
