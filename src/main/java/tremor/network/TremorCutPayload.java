package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A blow a player strikes at a membrane of flesh ({@code tremor.hollow.cut.Membranes}, a mock), from their client, with
 * where the crosshair meets its plane (u, v in texels of the membrane).
 */
public record TremorCutPayload(int id, float u, float v) implements TremorPayload {

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeFloat(u);
        buf.writeFloat(v);
    }

    static TremorCutPayload read(FriendlyByteBuf buf) {
        return new TremorCutPayload(buf.readVarInt(), buf.readFloat(), buf.readFloat());
    }

}
