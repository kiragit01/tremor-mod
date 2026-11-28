package tremor.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * From the client in the Depth's first frame: the skip key held till its button was overgrown, the scene to be
 * skipped to its end ({@code tremor.depth.Depth#onSkip}: the owner, 2026-11-26).
 */
public record TremorDepthSkipPayload() implements TremorPayload {
    public static final TremorDepthSkipPayload INSTANCE = new TremorDepthSkipPayload();

    @Override
    public void write(FriendlyByteBuf buf) {
    }

    static TremorDepthSkipPayload read(FriendlyByteBuf buf) {
        return INSTANCE;
    }
}
