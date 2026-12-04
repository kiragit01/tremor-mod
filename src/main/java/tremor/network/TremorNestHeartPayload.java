package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The heart of a world lair cave's main nest ({@code tremor.lair.MainNests}, {@code tremor.core.lair.NestHeart}), told as
 * it changes and now and then: the lair ({@code id}, as {@link TremorNestPayload} tells it), its cave, its life
 * {@code life} of {@code most} at game time {@code at}, healing {@code heals} a tick from then (0 while open or whole),
 * and when it was last struck ({@code struck}).
 */
public record TremorNestHeartPayload(int id, int cave, float life, float most, float heals, long at, long struck)
        implements CustomPacketPayload {
    public static final Type<TremorNestHeartPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest_heart"));

    public static final StreamCodec<FriendlyByteBuf, TremorNestHeartPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorNestHeartPayload::write, TremorNestHeartPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeVarInt(cave);
        buf.writeFloat(life);
        buf.writeFloat(most);
        buf.writeFloat(heals);
        buf.writeLong(at);
        buf.writeLong(struck);
    }

    private static TremorNestHeartPayload read(FriendlyByteBuf buf) {
        return new TremorNestHeartPayload(buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readLong(), buf.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
