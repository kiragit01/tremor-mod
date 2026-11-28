package tremor.client.hollow;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import tremor.core.math.Vec3;
import tremor.core.shape.HollowField;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.SurfacePath;

/**
 * Where the hollow's ground keeps still (the owner, 2026-11-28: «там где стоят надрывы, капканы, плиты и тд - не будет
 * подниматься пол. короче всезде где события или объекты которые прислоняются к поверхностям пусть лучше не дышат, то
 * перекрывают вид»): round each piece of an event lying on the rock (a boil, a knot, an ear, a plate or a trap, what
 * shuts a way, a twin heart, a held heart, a membrane) the walls, the floor and the roof neither heave nor carry the
 * beat's rings ({@link HollowField#still}). Looked for once a tick near the player. Render thread.
 */
final class HollowStill {
    /** Round a piece's middle the rock is still this far (blocks); what shuts a way, half its section and this past it. */
    static final double STILL = 1.0, PAST = 0.5;
    /** Pieces are looked for this far off the player (blocks): past where the ground moves. */
    private static final double LOOK = 24;
    /** {x, y, z, r} of each patch near the player, as of the last tick looked. */
    private static double[] patches = new double[0];
    private static long looked = Long.MIN_VALUE;
    private static ClientLevel lookedIn;

    private HollowStill() {
    }

    /** The patches that may touch the ground moving within {@code reach} of {@code player} this frame ({x, y, z, r} each). */
    static double[] near(ClientLevel level, Vec3 player, double reach) {
        if (level == null) {
            return new double[0];
        }
        if (level.getGameTime() != looked || level != lookedIn) {
            looked = level.getGameTime();
            lookedIn = level;
            patches = look(level, player);
        }
        int n = 0;
        double[] near = new double[patches.length];
        for (int i = 0; i + 3 < patches.length; i += 4) {
            double far = reach + patches[i + 3] + HollowField.STILL_FADE, dx = patches[i] - player.x(),
                    dy = patches[i + 1] - player.y(), dz = patches[i + 2] - player.z();
            if (dx * dx + dy * dy + dz * dz < far * far) {
                System.arraycopy(patches, i, near, n, 4);
                n += 4;
            }
        }
        return java.util.Arrays.copyOf(near, n);
    }

    private static double[] look(ClientLevel level, Vec3 player) {
        java.util.List<double[]> found = new java.util.ArrayList<>();
        AABB box = new AABB(player.x(), player.y(), player.z(), player.x(), player.y(), player.z()).inflate(LOOK);
        for (HollowPart part : level.getEntitiesOfClass(HollowPart.class, box)) {
            CompoundTag geom = part.geom();
            switch (part.kind()) {
                case HollowPart.BUD, HollowPart.EAR, HollowPart.PLATE -> {
                    if (geom.contains("face")) {
                        double[] m = SurfacePath.middle(geom.getLong("face"));
                        found.add(new double[]{m[0], m[1], m[2], STILL});
                    }
                }
                case HollowPart.PLUG -> {
                    int[] cells = geom.getIntArray("cells");
                    double half = 0; // how far its section reaches from its middle, across or up, to the rock round it
                    for (int i = 0; i + 2 < cells.length; i += 3) {
                        half = Math.max(half, 0.5 + Math.max(Math.abs(cells[i + 1] + 0.5 - part.getY()), Math.max(
                                Math.abs(cells[i] + 0.5 - part.getX()), Math.abs(cells[i + 2] + 0.5 - part.getZ()))));
                    }
                    found.add(new double[]{part.getX(), part.getY(), part.getZ(), half + PAST});
                }
                case HollowPart.TWIN -> {
                    for (String heart : new String[]{"a", "b"}) {
                        if (geom.contains(heart)) {
                            BlockPos at = BlockPos.of(geom.getLong(heart));
                            found.add(new double[]{at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, STILL});
                        }
                    }
                }
                case HollowPart.HOLD -> {
                    BlockPos at = part.heart();
                    found.add(new double[]{at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, STILL});
                }
                default -> {
                }
            }
        }
        found.addAll(tremor.client.hollow.cut.MembraneClient.patches(level, PAST));
        double[] all = new double[4 * found.size()];
        for (int i = 0; i < found.size(); i++) {
            System.arraycopy(found.get(i), 0, all, 4 * i, 4);
        }
        return all;
    }

    /** Forgets what was looked for (the level changed). */
    static void reset() {
        patches = new double[0];
        looked = Long.MIN_VALUE;
        lookedIn = null;
    }
}
