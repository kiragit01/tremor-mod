package tremor.hearing;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import tremor.config.TremorConfig;
import tremor.core.hearing.Hearing;
import tremor.core.math.Vec3;
import tremor.world.LevelVoxelView;
import tremor.world.LevelVoxelView.ConductivityClass;
import tremor.world.TremorTags;

/**
 * Where a vibration enters the ground and how well it gets in (SPEC 7.2, "insulation under the feet").
 *
 * @param point    centre of the voxel the vibration enters through
 * @param footing  conductivity of that voxel (the rustling factor on leaves), the water factor, or 0
 * @param note     for the debug view when the source is not on the ground ({@code climbing}, {@code airborne},
 *                 {@code in water}...) or on rustling leaves ({@code rustling}), or null
 * @param rustling the source rustles in the leaves it stands on ({@link #rustles}): they do not damp it on its way
 *                 ({@link Vibration#foliage})
 */
record Contact(Vec3 point, double footing, String note, boolean rustling) {
    /** How far below the feet the ground is looked for when the entity's supporting block is not known. */
    private static final int GROUND_DEPTH = 2;
    /** How far below a bell, a note block or a jukebox what it stands on (a hung bell: the ground) is looked for. */
    private static final int SOUNDING_DEPTH = 4;
    /**
     * A stored climbable farther than this from the entity's position is stale (NeoForge's full-bounding-box ladders
     * find one anywhere in a player's box, up to about 2 blocks from the feet).
     */
    private static final double CLIMB_REACH = 3;

    /** A contact through something that does not rustle. */
    Contact(Vec3 point, double footing, String note) {
        this(point, footing, note, false);
    }

    /**
     * Contact of an entity. On the ground (always for a landing, and for a minecart on rails): the block its collision
     * rests on ({@code mainSupportingBlockPos}: a carpet or snow layer rather than the block under it) if known, else
     * the first block with a collision shape from its feet down ({@value #GROUND_DEPTH} blocks: a carpet at the feet,
     * the ground below, the block under a rail), else the block below its feet; the footing is the conductivity of
     * that block, or {@code rustlingFactor} on a rustling one ({@link #onGround}). Off the ground: climbing a ladder,
     * vine or scaffolding, or wading in powder snow (vanilla posts {@code step} there with the entity in the air), see
     * {@link #ofClimbable}; else the water factor in water or in a boat, else 0 (in the air).
     */
    static Contact ofEntity(LevelVoxelView view, Entity entity, boolean landing) {
        BlockPos feet = entity.blockPosition();
        if (landing || entity.onGround() || entity.isOnRails()) {
            return onGround(view, entity.mainSupportingBlockPos.orElseGet(() -> groundBelow(view, feet)));
        }
        if (entity instanceof LivingEntity living) {
            Contact climbing = ofClimbable(view, living);
            if (climbing != null) {
                return climbing;
            }
        }
        if (entity.getVehicle() instanceof Boat) {
            return new Contact(center(feet), TremorConfig.COMMON.waterFactor.get(), "in a boat");
        }
        if (entity.isInWater()) {
            return new Contact(center(feet), TremorConfig.COMMON.waterFactor.get(), "in water");
        }
        return new Contact(center(feet), 0, "airborne");
    }

    /**
     * Contact of an entity off the ground that holds on to something: the climbable block it is on
     * ({@link LivingEntity#onClimbable}, which also covers a spider on a wall) or the powder snow it wades in, with the
     * conductivity of that block (a ladder or scaffolding is wooden, powder snow sandy). A climbable that is neither
     * tagged nor solid (vines, cave, weeping and twisting vines; the air next to a spider) passes the vibration on to
     * what it hangs on: the best conductor among its four horizontal neighbours if that is better than the block
     * itself. Null when the entity holds on to nothing.
     */
    static Contact ofClimbable(LevelVoxelView view, LivingEntity entity) {
        BlockPos pos;
        String note;
        if (entity.onClimbable()) {
            // onClimbable() has just stored the climbable it found; an override that does not (a spider on a wall)
            // may leave an old one, so only a block next to the entity is taken, else its own block.
            pos = entity.getLastClimbablePos().filter(p -> p.closerToCenterThan(entity.position(), CLIMB_REACH))
                    .orElseGet(entity::blockPosition);
            note = "climbing";
        } else {
            // The block at the feet, or the one just below them (vanilla's getOnPos) when the feet are on its top.
            pos = entity.blockPosition();
            if (!isPowderSnow(view, pos)) {
                pos = entity.getOnPos();
                if (!isPowderSnow(view, pos)) {
                    return null;
                }
            }
            note = "in powder snow";
        }
        BlockPos best = pos;
        float footing = view.conductivity(pos.getX(), pos.getY(), pos.getZ());
        BlockState state = view.stateAt(pos.getX(), pos.getY(), pos.getZ());
        if (state != null && hangs(state)) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos wall = pos.relative(side);
                float c = view.conductivity(wall.getX(), wall.getY(), wall.getZ());
                if (c > footing) {
                    best = wall;
                    footing = c;
                }
            }
        }
        return new Contact(center(best), footing, note);
    }

    /**
     * A block event (placed, broken, hit by a projectile, a door opened by redstone) at {@code pos}: that voxel, with
     * the conductivity of {@code state} (the affected block) if given, else of the block there; a door and the like
     * pass it on to what holds them ({@link #holder}).
     */
    static Contact ofBlock(LevelVoxelView view, net.minecraft.world.phys.Vec3 pos, BlockState state) {
        BlockPos voxel = BlockPos.containing(pos);
        BlockPos holder = holder(view, voxel, state != null ? state : view.stateAt(voxel.getX(), voxel.getY(),
                voxel.getZ()));
        double footing = holder.equals(voxel) && state != null ? LevelVoxelView.conductivity(state)
                : view.conductivity(holder.getX(), holder.getY(), holder.getZ());
        return new Contact(center(holder), footing, null);
    }

    /**
     * A bell, a note block or a jukebox sounded at {@code pos}: into what it stands on, or the ground under a bell
     * hung, the first block with a collision shape at most {@value #SOUNDING_DEPTH} below it, with that block's
     * conductivity (a jukebox on wool is hardly heard); else its own voxel. A block that stands out of the ground hands
     * it on to the one under it, at most 2 down: a village's bell stands on the rim of its well, and the way from there
     * ran through the air (a bell 40 blocks off came to 0.04, under the threshold).
     */
    static Contact ofSounding(LevelVoxelView view, net.minecraft.world.phys.Vec3 pos) {
        BlockPos voxel = BlockPos.containing(pos);
        BlockPos under = voxel.below();
        while (!solid(view, under) && voxel.getY() - under.getY() < SOUNDING_DEPTH) {
            under = under.below();
        }
        if (!solid(view, under)) {
            under = voxel;
        }
        BlockPos at = under;
        for (int i = 0; i < 2 && at != voxel && proud(view, at) && solid(view, at.below()); i++) {
            at = at.below();
        }
        return new Contact(center(at), view.conductivity(under.getX(), under.getY(), under.getZ()), null);
    }

    /** Whether the block at {@code pos} stands out of the ground: open on a side. */
    private static boolean proud(LevelVoxelView view, BlockPos pos) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (!solid(view, pos.relative(side))) {
                return true;
            }
        }
        return false;
    }

    private static boolean solid(LevelVoxelView view, BlockPos pos) {
        BlockState state = view.stateAt(pos.getX(), pos.getY(), pos.getZ());
        return state != null && !state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos).isEmpty();
    }

    /**
     * What a door, trapdoor, fence gate or fence at {@code pos} ({@code state}) passes a vibration on to: the first
     * block under it that is none of these, if that has a collision shape; else, and for any other block, {@code pos}
     * (the user stood on a pillar of doors and blocks unheard: the doors, wooden, damped their steps).
     */
    private static BlockPos holder(LevelVoxelView view, BlockPos pos, BlockState state) {
        if (!hinged(state)) {
            return pos;
        }
        BlockPos p = pos.below();
        for (int i = 0; i < 2 && hinged(view.stateAt(p.getX(), p.getY(), p.getZ())); i++) {
            p = p.below();
        }
        BlockState under = view.stateAt(p.getX(), p.getY(), p.getZ());
        return under != null && !hinged(under) && !under.getCollisionShape(EmptyBlockGetter.INSTANCE, p).isEmpty()
                ? p : pos;
    }

    private static boolean hinged(BlockState state) {
        return state != null && (state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.FENCES));
    }

    /**
     * An explosion: of the voxel at its centre and the one below it, the better conductor (the blast of a TNT or a
     * creeper standing on the ground goes into that ground); in the air at least {@link Hearing#AIRBORNE}, it falls
     * to the ground through the air.
     */
    static Contact ofBlast(LevelVoxelView view, net.minecraft.world.phys.Vec3 pos) {
        BlockPos voxel = BlockPos.containing(pos);
        BlockPos below = voxel.below();
        float here = view.conductivity(voxel.getX(), voxel.getY(), voxel.getZ());
        float under = view.conductivity(below.getX(), below.getY(), below.getZ());
        return under > here ? new Contact(center(below), Math.max(under, Hearing.AIRBORNE), null)
                : new Contact(center(voxel), Math.max(here, Hearing.AIRBORNE), null);
    }

    /**
     * Whether the block at the position rustles: of {@code #tremor:rustling} (leaves); false where the view has no
     * block (not loaded, out of the world).
     */
    static boolean rustles(LevelVoxelView view, int x, int y, int z) {
        BlockState state = view.stateAt(x, y, z);
        return state != null && state.is(TremorTags.RUSTLING);
    }

    /**
     * Contact through the block a source stands or lands on: its conductivity, except that a block of
     * {@code #tremor:rustling} (leaves) rustles, louder than stone ({@link SoundRules#footing}, note
     * {@code rustling}); the leaves it rustles in do not damp it on its way, leaves farther on still conduct as their
     * class ({@link Vibration#foliage}). A door and the like pass it on to what holds them ({@link #holder}).
     */
    private static Contact onGround(LevelVoxelView view, BlockPos ground) {
        BlockPos at = holder(view, ground, view.stateAt(ground.getX(), ground.getY(), ground.getZ()));
        float conductivity = view.conductivity(at.getX(), at.getY(), at.getZ());
        boolean rustling = rustles(view, ground.getX(), ground.getY(), ground.getZ());
        return new Contact(center(at), SoundRules.footing(conductivity, rustling,
                TremorConfig.COMMON.rustlingFactor.getAsDouble()), rustling ? "rustling" : null, rustling);
    }

    private static boolean isPowderSnow(LevelVoxelView view, BlockPos pos) {
        BlockState state = view.stateAt(pos.getX(), pos.getY(), pos.getZ());
        return state != null && state.is(Blocks.POWDER_SNOW);
    }

    /** Untagged and without a collision shape: what conducts is whatever it is attached to. */
    private static boolean hangs(BlockState state) {
        ConductivityClass c = ConductivityClass.of(state);
        return c == ConductivityClass.AIR || c == ConductivityClass.FLUID;
    }

    private static BlockPos groundBelow(LevelVoxelView view, BlockPos feet) {
        for (int dy = 0; dy >= -GROUND_DEPTH; dy--) {
            BlockPos pos = feet.offset(0, dy, 0);
            BlockState state = view.stateAt(pos.getX(), pos.getY(), pos.getZ());
            if (state != null && !state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos).isEmpty()) {
                return pos;
            }
        }
        return feet.below();
    }

    private static Vec3 center(BlockPos pos) {
        return Vec3.voxelCenter(pos.getX(), pos.getY(), pos.getZ());
    }
}
