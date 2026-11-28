package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * How far the hollow's dark has closed in on a loud player ({@code tremor.hollow.level.Hush}), 0 (as wide as the fog
 * goes) .. 1 (as close as it comes), for {@code tremor.client.hollow.HollowHush}. Sent as it changes.
 */
public record TremorHollowDarkPayload(float level) implements TremorPayload {

    public TremorHollowDarkPayload {
        level = Float.isFinite(level) ? Math.max(0, Math.min(1, level)) : 0;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeFloat(level);
    }

    static TremorHollowDarkPayload read(FriendlyByteBuf buf) {
        return new TremorHollowDarkPayload(buf.readFloat());
    }

}
