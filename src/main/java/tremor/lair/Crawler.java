package tremor.lair;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * Something under a lair's floor that the server moves a little every tick or two (a small one crawling, a sleeper
 * creeping). A plain entity is set where the server's word puts it the moment the word comes, between two of the
 * client's ticks; drawn between its places at the last two ticks, it stood still for part of a tick and then jumped
 * (the owner saw a small one stutter). On the client it goes there over the next few ticks instead, as a living
 * thing does.
 */
abstract class Crawler extends Entity {
    private double lerpX, lerpY, lerpZ;
    private float lerpYRot;
    private int lerpSteps;

    Crawler(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpYRot = yRot;
        lerpSteps = steps;
    }

    @Override
    public double lerpTargetX() {
        return lerpSteps > 0 ? lerpX : getX();
    }

    @Override
    public double lerpTargetY() {
        return lerpSteps > 0 ? lerpY : getY();
    }

    @Override
    public double lerpTargetZ() {
        return lerpSteps > 0 ? lerpZ : getZ();
    }

    @Override
    public float lerpTargetYRot() {
        return lerpSteps > 0 ? lerpYRot : getYRot();
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && lerpSteps > 0) {
            lerpPositionAndRotationStep(lerpSteps, lerpX, lerpY, lerpZ, lerpYRot, getXRot());
            lerpSteps--;
        }
    }
}
