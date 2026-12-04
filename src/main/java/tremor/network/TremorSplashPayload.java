package tremor.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * The oil splashes round the living lairs near a player ({@code tremor.core.lair.OilSplash}), for the client that draws
 * them: the lairs (their heart's x, z and their splashes' seed, three longs each) and the spots broken clean in the
 * chunks round the player ({@link net.minecraft.core.BlockPos#asLong}). Sent when either changes.
 */
public record TremorSplashPayload(long[] lairs, long[] cleaned) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeLongArray(lairs);
        buf.writeLongArray(cleaned);
    }

    static TremorSplashPayload read(FriendlyByteBuf buf) {
        return new TremorSplashPayload(buf.readLongArray(), buf.readLongArray());
    }
}
