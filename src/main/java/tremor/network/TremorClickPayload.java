package tremor.network;

import net.minecraft.network.FriendlyByteBuf;

/** From the client: the echo helmet's key pressed ({@code tremor.hearing.Echolocation#click}; the owner, 2026-12-26). */
public record TremorClickPayload() implements TremorPayload {
    public static final TremorClickPayload INSTANCE = new TremorClickPayload();

    @Override
    public void write(FriendlyByteBuf buf) {
    }

    static TremorClickPayload read(FriendlyByteBuf buf) {
        return INSTANCE;
    }
}
