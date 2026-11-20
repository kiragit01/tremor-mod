package tremor.client.hollow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import tremor.config.TremorConfig;
import tremor.core.math.Vec3;
import tremor.core.shape.RippleParams;
import tremor.network.TremorHollowStatePayload;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The mock of the pulse that leads to the node: how far each cell of the hollow the local player is in lies from each
 * node along its open ways ({@link PathMap}, one per node), walked over the client's own copy of the blocks. The
 * node's rings run by it instead of straight out through the rock ({@link HollowGround}, {@link HollowWake}), so at
 * the player's feet a ring comes along the passage from the side of the way to its node; and they run slower
 * ({@link #ring}), so the way one runs is seen in a passage a block or two wide. Walked again every
 * {@value #REWALK_TICKS} ticks, as the closing fills the ways. Off with {@code hollowSigns} off. Main thread only.
 * <p>
 * Kept for several nodes (the hearts of a merged tremor to come); the state of the hollow names one now
 * ({@link #nodes}).
 */
public final class HollowPaths {
    /** Ticks between two walks: the closing changes the ways slowly. */
    static final int REWALK_TICKS = 40;
    /** Speed of a ring along the ways (blocks per second): slower than the rings straight out (10). */
    static final double SPEED = 6;
    /** How long a ring along the ways runs (seconds): far enough along the longest ways at {@link #SPEED}. */
    static final double DURATION = 20;

    private static ClientLevel owner;
    private static final Map<BlockPos, PathMap> maps = new HashMap<>();
    private static int event;
    private static int age;
    private static int walks;

    private HollowPaths() {
    }

    public static void onClientTick(ClientTickEvent.Post tick) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        TremorHollowStatePayload state = ClientHollow.state();
        List<BlockPos> nodes = state == null ? List.of() : nodes(state);
        if (level != owner || nodes.isEmpty() || !on()) {
            owner = level;
            maps.clear();
            return;
        }
        if (state.event() == event && maps.keySet().equals(Set.copyOf(nodes)) && ++age < REWALK_TICKS) {
            return;
        }
        boolean first = state.event() != event || maps.isEmpty();
        event = state.event();
        age = 0;
        long started = System.nanoTime();
        int r = (int) Math.ceil(state.boxRadius());
        int cx = (int) Math.floor(state.center().x()), cy = (int) Math.floor(state.center().y());
        int cz = (int) Math.floor(state.center().z());
        int below = TremorConfig.COMMON.hollow.below.get(), above = TremorConfig.COMMON.hollow.above.get();
        int minY = Math.max(level.getMinBuildHeight(), cy - below);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, cy + above);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PathMap.Cells cells = (x, y, z) -> {
            pos.set(x, y, z);
            return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
        };
        maps.clear();
        for (BlockPos node : nodes) {
            maps.put(node, PathMap.walk(cells, cx - r, minY, cz - r, cx + r, maxY, cz + r, node.getX(), node.getY(),
                    node.getZ()));
        }
        double ms = (System.nanoTime() - started) / 1e6;
        if (first || ++walks % 15 == 0) {
            tremor.Tremor.LOGGER.info("Hollow paths walked from {} node(s) in {} ms", nodes.size(),
                    String.format(Locale.ROOT, "%.1f", ms));
        }
    }

    /** The nodes whose rings run along the ways: one now (the state names one); a list for the hearts to come. */
    static List<BlockPos> nodes(TremorHollowStatePayload state) {
        return state.node() == null ? List.of() : List.of(state.node());
    }

    /** Whether the signs of the way are on (the client config {@code hollowSigns}). */
    public static boolean on() {
        return TremorConfig.CLIENT.hollowSigns.get();
    }

    /** Whether the rings run along the ways now: on, and walked for the current nodes. */
    public static boolean ready() {
        return !maps.isEmpty();
    }

    /** A ring of a node as it runs along the ways when they are walked ({@link #SPEED}, {@link #DURATION}). */
    public static RippleParams ring(RippleParams ring) {
        return ready() ? new RippleParams(ring.amplitude(), SPEED, ring.wavelength(), ring.waves(), DURATION,
                ring.fadePower()) : ring;
    }

    /**
     * Distance in blocks along the open ways from the node whose centre is {@code node} to the cell at {@code x, y,
     * z}; NaN if not known.
     */
    public static double at(Vec3 node, double x, double y, double z) {
        PathMap m = maps.get(BlockPos.containing(node.x(), node.y(), node.z()));
        return m == null ? Double.NaN : m.at(x, y, z);
    }
}
