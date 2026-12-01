package tremor.lair;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * Something under a lair's floor that the server moves a little every tick or two (a small one crawling, a sleeper
 * creeping). A plain entity is set where the server's word puts it the moment the word comes, between two of the
 * client's ticks; drawn between its places at the last two ticks, it stood still for part of a tick and then jumped
 * (the owner saw a small one stutter). Gone there over the next three ticks instead (the game's way for mobs), it
 * still went by when the words came: they come a tick early or late (two in one tick, then none), and the crawl went
 * fast and slow by turns (one tick in five half again as fast or slow as the last), and a step of the floor up or
 * down, a block in one of the server's ticks, was a third of a block a tick and a dead stop. On the client it follows
 * the place the server last told as a living thing does instead: it gathers pace, keeps it, and eases off as it comes
 * there, whenever the words come (a spring at its critical damping, a tick at a time).
 */
abstract class Crawler extends Entity {
    /**
     * How much of its pace and of the way still to go it keeps from one client tick to the next: the double root of
     * the spring's damping (0..1; higher is smoother and further behind: a crawl at a steady pace is drawn some three
     * ticks behind, a step of the floor taken over some six).
     */
    static final double FOLLOW = 0.55;
    /** Farther than this from its told place (blocks), it is there at once (a leap no crawl makes). */
    static final double FAR = 3;
    private double lerpX, lerpY, lerpZ, paceX, paceY, paceZ;
    private float lerpYRot;
    private int lerpSteps;
    /** Whether the server has told this client its place yet (until then it stands where it came into being). */
    private boolean told;

    Crawler(EntityType<?> type, Level level) {
        super(type, level);
        // In the rock: occlusion mods (EntityCulling) would neither draw nor tick it (the owner, 2026-11-29, on Forge).
        noCulling = true;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps, boolean teleport) {
        // 1.20.1 tells a turn with no move as a place where the client has it now (1.21.1 asks lerpTargetX/Y/Z, the
        // place last told, which 1.20.1's Entity lacks): the told place stands. Taken, a small one turning as it came
        // up after a move stayed where it was drawn a few ticks behind, in the rock after a dig: unseen for its bite.
        if (!told || teleport || x != getX() || y != getY() || z != getZ()) {
            lerpX = x;
            lerpY = y;
            lerpZ = z;
        }
        lerpYRot = yRot;
        lerpSteps = steps;
        told = true;
        if (MotionTrace.ON && this instanceof MiniTremor mini) {
            MotionTrace.line("U", mini, 0, x, y, z, Integer.toString(steps));
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && told) {
            double ex = lerpX - getX(), ey = lerpY - getY(), ez = lerpZ - getZ();
            if (ex * ex + ey * ey + ez * ez > FAR * FAR) {
                setPos(lerpX, lerpY, lerpZ);
                paceX = paceY = paceZ = 0;
            } else {
                double keep = FOLLOW * FOLLOW, pull = (1 - FOLLOW) * (1 - FOLLOW);
                paceX = keep * paceX + pull * ex;
                paceY = keep * paceY + pull * ey;
                paceZ = keep * paceZ + pull * ez;
                setPos(getX() + paceX, getY() + paceY, getZ() + paceZ);
            }
            if (lerpSteps > 0) {
                setYRot(Mth.rotLerp(1F / lerpSteps, getYRot(), lerpYRot));
                lerpSteps--;
            }
        }
        if (MotionTrace.ON && this instanceof MiniTremor mini) {
            MotionTrace.line(level().isClientSide ? "T" : "S", mini, 0, getX(), getY(), getZ(), Integer.toString(lerpSteps));
        }
    }
}
