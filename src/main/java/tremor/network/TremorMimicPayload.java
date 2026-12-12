package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A sound the mimic plays back ({@code tremor.entity.Mimic}), for the client that plays it from under the ground,
 * muffled ({@code tremor.client.sound.MimicSounds}).
 *
 * @param sound  the sound event's id, as it was heard
 * @param x      where it is played from: under the ground by the hill
 * @param volume how loud, of the sound's own loudness
 * @param pitch  how high, of the sound's own pitch (lower than it was heard)
 */
public record TremorMimicPayload(ResourceLocation sound, double x, double y, double z, float volume, float pitch)
        implements CustomPacketPayload {
    public static final Type<TremorMimicPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "mimic"));

    public static final StreamCodec<FriendlyByteBuf, TremorMimicPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorMimicPayload::write, TremorMimicPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeResourceLocation(sound);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
    }

    private static TremorMimicPayload read(FriendlyByteBuf buf) {
        return new TremorMimicPayload(buf.readResourceLocation(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
