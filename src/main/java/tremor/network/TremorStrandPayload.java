package tremor.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * A stroke at a strand across the hollow's way ({@code tremor.hollow.parts.HollowPart#cut}): the strand's part
 * ({@code id}, its entity's) and where along it the crosshair rested ({@code at}, 0..1 from its first end).
 */
public record TremorStrandPayload(int id, float at) implements TremorPayload {
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeFloat(at);
    }

    static TremorStrandPayload read(FriendlyByteBuf buf) {
        return new TremorStrandPayload(buf.readVarInt(), buf.readFloat());
    }
}
