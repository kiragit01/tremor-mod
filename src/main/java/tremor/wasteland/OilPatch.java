package tremor.wasteland;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import tremor.block.TremorBlocks;
import tremor.block.WastelandLayerBlock;
import tremor.core.shape.BellyLayout;

/**
 * Real oil in the ground for a while, in any level, where a body must pass through it (the player rising at home): the
 * column's top block turned (to the oil's bed) and deepened to real oil, then put back exactly. What is seen of the oil
 * on the ground is the client's stain ({@code tremor.client.wasteland.BellyStainPaint}); this is only the hole under it,
 * as small as it takes. The cells come from {@link BellyLayout#blots}. Only plain columns are taken (a full block on top with all four sides closed, no block entity, nothing over it but air, plants
 * or layers), so the oil never runs anywhere; written without neighbour updates, so nothing round it changes or drops.
 */
final class OilPatch {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Black specks: an ink cloud right by the camera would fill the view with soft squares. */
    private static final BlockParticleOption SPECK = new BlockParticleOption(ParticleTypes.FALLING_DUST,
            Blocks.BLACK_CONCRETE.defaultBlockState());
    /** The bed's top over its block (it is 13/16 high). */
    static final double BED_TOP = 13 / 16.0;

    /** A column of the patch: its top block, what was there (the top, then up to two over it), and its moments. */
    static final class Cell {
        final BlockPos top;
        final BlockState[] old;
        final int tick;
        boolean on;
        /** The blocks under the top made oil, and what they were (lowest first); empty if not deepened. */
        BlockState[] under = new BlockState[0];

        Cell(BlockPos top, BlockState[] old, int tick) {
            this.top = top;
            this.old = old;
            this.tick = tick;
        }

        /** Where something standing on the bed stands. */
        double bedTop() {
            return top.getY() + BED_TOP;
        }
    }

    private final ServerLevel level;
    private final List<Cell> cells = new ArrayList<>();

    /**
     * @param near a block at about the height of the ground at the centre column (the top is looked for two blocks up
     *             and down from it)
     */
    OilPatch(ServerLevel level, BlockPos near, long seed, double radius, int spreadTicks) {
        this.level = level;
        for (int[] b : BellyLayout.blots(seed, radius, spreadTicks)) {
            Cell cell = column(near.getX() + b[0], near.getY(), near.getZ() + b[1], b[2]);
            if (cell != null) {
                cells.add(cell);
            }
        }
        cells.sort(Comparator.comparingInt(c -> c.tick));
    }

    /** The plain column at (x, z) round height y, or null if it is not one the oil may take. */
    private Cell column(int x, int y, int z, int tick) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int top = y + 2; top >= y - 2; top--) {
            BlockState state = level.getBlockState(pos.set(x, top, z));
            if (clearable(state)) {
                continue;
            }
            if (!solid(pos) || level.getBlockEntity(pos) != null || !clearable(level.getBlockState(pos.set(x, top + 1, z)))
                    || !clearable(level.getBlockState(pos.set(x, top + 2, z)))
                    || !level.getBlockState(pos.set(x, top + 3, z)).getFluidState().isEmpty()) {
                return null;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!solid(pos.set(x, top, z).move(side))) {
                    return null;
                }
            }
            return new Cell(new BlockPos(x, top, z), new BlockState[]{level.getBlockState(pos.set(x, top, z)),
                    level.getBlockState(pos.set(x, top + 1, z)), level.getBlockState(pos.set(x, top + 2, z))}, tick);
        }
        return null;
    }

    /** Air, a plant, a layer or anything else a column of the oil may clear off its top (no fluid). */
    private static boolean clearable(BlockState state) {
        return state.getFluidState().isEmpty() && (state.isAir() || state.canBeReplaced()
                || state.getBlock() instanceof WastelandLayerBlock || state.is(Blocks.SNOW));
    }

    private boolean solid(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isCollisionShapeFullBlock(level, pos) && state.getFluidState().isEmpty()
                && !state.is(TremorBlocks.OIL_BED.get());
    }

    /**
     * Black specks round a point, falling, to every player but one whose eyes are close by (a speck at the eye
     * fills the view with a black blot).
     */
    static void specks(ServerLevel level, double x, double y, double z, int count, double spread, double high) {
        for (var player : level.players()) {
            if (player.getEyePosition().distanceToSqr(x, y, z) > 2.5 * 2.5) {
                level.sendParticles(player, SPECK, false, x, y, z, count, spread, high, spread, 0);
            }
        }
    }

    List<Cell> cells() {
        return cells;
    }

    /** The cell at column (x, z), or null. */
    Cell at(int x, int z) {
        for (Cell c : cells) {
            if (c.top.getX() == x && c.top.getZ() == z) {
                return c;
            }
        }
        return null;
    }

    /** Turns {@code cell} now, ahead of its time. */
    void turn(Cell cell) {
        if (cell.on) {
            return;
        }
        cell.on = true;
        BlockPos.MutableBlockPos pos = cell.top.mutable();
        level.setBlock(pos.setY(cell.top.getY() + 2), Blocks.AIR.defaultBlockState(), FLAGS);
        level.setBlock(pos.setY(cell.top.getY() + 1), Blocks.AIR.defaultBlockState(), FLAGS);
        level.setBlock(cell.top, TremorBlocks.OIL_BED.get().defaultBlockState(), FLAGS);
        specks(level, cell.top.getX() + 0.5, cell.bedTop() + 0.35, cell.top.getZ() + 0.5, 2, 0.3, 0.1);
    }

    /**
     * Makes the top and up to {@code depth - 1} blocks under it real oil (each lower one only where its sides are
     * closed too), turning the cell first if it was not; returns how many blocks deep the oil now is.
     */
    int deepen(Cell cell, int depth) {
        turn(cell);
        List<BlockState> under = new ArrayList<>();
        BlockPos.MutableBlockPos pos = cell.top.mutable();
        int d = 1;
        for (; d < depth; d++) {
            pos.set(cell.top.getX(), cell.top.getY() - d, cell.top.getZ());
            boolean closed = solid(pos) && level.getBlockEntity(pos) == null;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                closed &= solid(pos.set(cell.top.getX(), cell.top.getY() - d, cell.top.getZ()).move(side));
            }
            if (!closed) {
                break;
            }
            under.add(0, level.getBlockState(pos.set(cell.top.getX(), cell.top.getY() - d, cell.top.getZ())));
        }
        cell.under = under.toArray(new BlockState[0]);
        BlockState oil = TremorBlocks.OIL.get().defaultBlockState();
        for (int i = 0; i < cell.under.length; i++) {
            level.setBlock(pos.set(cell.top.getX(), cell.top.getY() - cell.under.length + i, cell.top.getZ()), oil, FLAGS);
        }
        level.setBlock(cell.top, oil, FLAGS);
        return cell.under.length + 1;
    }

    /** A deepened cell made shallow again: the blocks under it as they were, the bed on top. */
    void fill(Cell cell) {
        BlockPos.MutableBlockPos pos = cell.top.mutable();
        for (int i = 0; i < cell.under.length; i++) {
            level.setBlock(pos.set(cell.top.getX(), cell.top.getY() - cell.under.length + i, cell.top.getZ()),
                    cell.under[i], FLAGS);
        }
        cell.under = new BlockState[0];
        if (cell.on) {
            level.setBlock(cell.top, TremorBlocks.OIL_BED.get().defaultBlockState(), FLAGS);
        }
    }

    private void back(Cell c) {
        fill(c);
        c.on = false;
        // Whatever stands on the bed is lifted onto the ground as it comes back, as vanilla does on farmland.
        Block.pushEntitiesUp(TremorBlocks.OIL_BED.get().defaultBlockState(), c.old[0], level, c.top);
        BlockPos.MutableBlockPos pos = c.top.mutable();
        level.setBlock(c.top, c.old[0], FLAGS);
        level.setBlock(pos.setY(c.top.getY() + 1), c.old[1], FLAGS);
        level.setBlock(pos.setY(c.top.getY() + 2), c.old[2], FLAGS);
        if (level.random.nextInt(2) == 0) {
            specks(level, c.top.getX() + 0.5, c.top.getY() + 1.2, c.top.getZ() + 0.5, 1, 0.3, 0.05);
        }
    }

    /** Everything as it was (the player risen out of it, the server stopping, the player gone). */
    void restoreNow() {
        for (Cell c : cells) {
            if (c.on) {
                back(c);
            }
        }
    }
}
