package tremor.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;
import tremor.core.math.Vec3;

import java.util.List;

/**
 * State of the hollow (SPEC 9, phase 2) for the player inside it: the copy, how far it has closed, the node and the
 * heartbeat, and how deep the ground has pulled the player in. Sent to that player a few times a second while they
 * are inside, and with {@code active = false} when they leave.
 *
 * @param event       id of the hollow event (changes for every swallow)
 * @param active      false: the player is no longer in this hollow (drop the state)
 * @param center      centre of the copy in the hollow's coordinates (where the player was swallowed)
 * @param boxRadius   horizontal radius of the copy: its edge, which is the way out (SPEC 9 "Побег")
 * @param closeRadius horizontal radius the copy has closed down to so far (SPEC 9 "Смыкание"), {@code <= boxRadius}
 * @param nodes       positions of the hearts ({@code tremor:heart_node}) not yet broken, in the order they beat in;
 *                    empty while there is none
 * @param hearts      hearts the hollow has, the broken ones included (1, or up to 3 for merged tremors)
 * @param beatTicks   game ticks between two beats of the node (its pulse quickens as the hollow closes)
 * @param sink        how deep the soft ground has pulled the player in, 0 (free) .. 1 (fully pulled in)
 * @param breath      the time the player has left in the hollow, 1 (on arrival) .. 0 (run out: the defeat), as a
 *                    share of the time given: over 1 while a broken heart added more than was used; 1 for a hollow
 *                    without the limit
 * @param exit        how near the player is to the light at the end of the escape tunnel, while in it: 0 .. 1 (at it)
 * @param marks       the player's marks, this one counted ({@code tremor.hollow.Marks}); 0 with the marks off
 * @param gameTime    level game time of this state
 */
public record TremorHollowStatePayload(int event, boolean active, Vec3 center, float boxRadius, float closeRadius,
                                       java.util.List<BlockPos> nodes, int hearts, int beatTicks, float sink, float breath, float exit,
                                       int marks, long gameTime)
        implements CustomPacketPayload {

    public static final Type<TremorHollowStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "hollow_state"));

    public static final StreamCodec<FriendlyByteBuf, TremorHollowStatePayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorHollowStatePayload::write, TremorHollowStatePayload::read);

    /** The player has left the hollow of {@code event}. */
    public static TremorHollowStatePayload inactive(int event, long gameTime) {
        return new TremorHollowStatePayload(event, false, Vec3.ZERO, 0, 0, java.util.List.of(), 0, 0, 0, 1, 0, 0,
                gameTime);
    }

    /** The first heart not yet broken, or null while there is none. */
    public BlockPos node() {
        return nodes.isEmpty() ? null : nodes.get(0);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(event);
        buf.writeBoolean(active);
        buf.writeVarLong(gameTime);
        if (!active) {
            return;
        }
        buf.writeDouble(center.x());
        buf.writeDouble(center.y());
        buf.writeDouble(center.z());
        buf.writeFloat(boxRadius);
        buf.writeFloat(closeRadius);
        buf.writeVarInt(nodes.size());
        for (BlockPos node : nodes) {
            buf.writeBlockPos(node);
        }
        buf.writeVarInt(hearts);
        buf.writeVarInt(beatTicks);
        buf.writeFloat(sink);
        buf.writeFloat(breath);
        buf.writeFloat(exit);
        buf.writeVarInt(marks);
    }

    private static TremorHollowStatePayload read(FriendlyByteBuf buf) {
        int event = buf.readVarInt();
        boolean active = buf.readBoolean();
        long gameTime = buf.readVarLong();
        if (!active) {
            return inactive(event, gameTime);
        }
        Vec3 center = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        float boxRadius = buf.readFloat();
        float closeRadius = buf.readFloat();
        int count = Math.min(buf.readVarInt(), 16);
        java.util.List<BlockPos> nodes = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            nodes.add(buf.readBlockPos());
        }
        int hearts = buf.readVarInt();
        int beatTicks = buf.readVarInt();
        float sink = buf.readFloat();
        float breath = buf.readFloat();
        float exit = buf.readFloat();
        int marks = buf.readVarInt();
        return new TremorHollowStatePayload(event, true, center, boxRadius, closeRadius, List.copyOf(nodes), hearts,
                beatTicks, sink,
                breath, exit, marks, gameTime);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
