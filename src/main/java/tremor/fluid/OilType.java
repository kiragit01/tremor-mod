package tremor.fluid;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.fluids.FluidType;

/**
 * The oil's type: bodies move through it as through water (vanilla's water branch of {@code LivingEntity.travel}),
 * but heavier: the motion keeps only {@value #DRAG} of itself each tick, sideways and up and down alike (water keeps
 * 0.8, lava 0.5), and nothing helps in it: no Depth Strider, no Dolphin's Grace, no faster swimming while sprinting.
 * Things sink under gravity as in water. A jump from the bottom of shallow oil is still an ordinary jump: that is
 * decided before the move, by how deep the body stands in the fluid.
 */
public class OilType extends FluidType {
    /** How much of its motion a body keeps each tick in the oil. */
    public static final float DRAG = 0.6F;
    /** How hard a body pushes itself through the oil each tick (water's base). */
    private static final float PUSH = 0.02F;

    public OilType(Properties properties) {
        super(properties);
    }

    /** Called on the client only: its looks ({@code tremor.client.OilClient}; NeoForge registers them by an event). */
    @Override
    public void initializeClient(java.util.function.Consumer<IClientFluidTypeExtensions> consumer) {
        consumer.accept(tremor.client.OilClient.extensions());
    }

    @Override
    public boolean move(FluidState state, LivingEntity entity, Vec3 movementVector, double gravity) {
        boolean falling = entity.getDeltaMovement().y <= 0;
        double y = entity.getY();
        entity.moveRelative(PUSH, movementVector);
        entity.move(MoverType.SELF, entity.getDeltaMovement());
        Vec3 motion = entity.getDeltaMovement();
        if (entity.horizontalCollision && entity.onClimbable()) {
            motion = new Vec3(motion.x, 0.2, motion.z);
        }
        motion = entity.getFluidFallingAdjustedMovement(gravity, falling, motion.scale(DRAG));
        entity.setDeltaMovement(motion);
        if (entity.horizontalCollision && entity.isFree(motion.x, motion.y + 0.6 - entity.getY() + y, motion.z)) {
            entity.setDeltaMovement(motion.x, 0.3, motion.z);
        }
        return true;
    }
}
