package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The stillness of the shards' ritual ({@code tremor.entity.Ritual}): while {@code still}, every sound of the world
 * fades out on the player's client ({@code tremor.client.sound.WorldSilence}), and comes back as the multitude rises.
 */
public record TremorRitualPayload(boolean still) implements TremorPayload {

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(still());
    }

    static TremorRitualPayload read(FriendlyByteBuf buf) {
        return new TremorRitualPayload(buf.readBoolean());
    }
}
