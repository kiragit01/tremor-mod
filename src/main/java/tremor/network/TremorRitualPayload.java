package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The stillness of the shards' ritual ({@code tremor.entity.Ritual}): while {@code still}, every sound of the world
 * fades out on the player's client ({@code tremor.client.sound.WorldSilence}), and comes back as the multitude rises.
 */
public record TremorRitualPayload(boolean still) implements CustomPacketPayload {

    public static final Type<TremorRitualPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "ritual"));

    public static final StreamCodec<FriendlyByteBuf, TremorRitualPayload> STREAM_CODEC =
            StreamCodec.ofMember((payload, buf) -> buf.writeBoolean(payload.still()),
                    buf -> new TremorRitualPayload(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
