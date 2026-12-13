package tremor.entity;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.core.behavior.Herd;
import tremor.core.behavior.Stage;
import net.minecraftforge.event.TickEvent;

/**
 * Animals sense it first (the owner, 2026-12-10: «За несколько секунд до неё животные бросают пастись и бегут прочь,
 * из пещеры вылетают летучие мыши. Бегущее стадо само шумит: она может погнаться за ним, а может прийти вместе с ним к
 * тебе. Правило одно на всех животных»). One rule for every animal ({@link Animal}): once a tremor that hunts or is at
 * its peak comes within {@value Herd#SENSE} blocks of it (farther than a player hears it), it leaves what it does and
 * runs away from it for {@value Herd#FLEE_TICKS} ticks, at {@value #SPEED} times its pace, as it runs from anything
 * (vanilla's own flight: a way away from the tremor, its path or its walk target); then it settles, and runs from it
 * again only {@value Herd#AGAIN_TICKS} ticks after it ran ({@link Herd#flees}). Its running is heard as any mob's
 * steps are. Bats near it take off. Not an animal a player rides or leads on a lead, nor a tamed one (it keeps by its
 * owner). Looked at every {@value #EVERY} ticks; per level in memory; server thread only, ticked by
 * {@link #onLevelTick}, registered by {@link Tremor}.
 */
public final class Herds {
    /** How often (ticks) the animals near the tremors are looked at. */
    static final int EVERY = 5;
    /** Their pace running (of their own walking pace, as vanilla's panic: a cow 2, a pig or a sheep 1.25). */
    static final double SPEED = 1.6;
    /** How far (blocks) and how high a way away they look for. */
    private static final int AWAY = 16, AWAY_HIGH = 7;
    /**
     * At most this many are sent on their way in one look, the nearest first: each finds a path, and forty at once held
     * the server up for 45 ms; so the herd starts raggedly, from its near side on.
     */
    private static final int TURNS = 6;
    /** The server's cost is logged this often (ticks) while any animal is near a tremor that hunts. */
    private static final int LOG_TICKS = 600;

    /** Per level: when each animal near (by its id) last began to run. */
    private static final Map<ServerLevel, Int2LongOpenHashMap> RAN = new WeakHashMap<>();
    /** The cost since the last log: nanoseconds, the looks that found animals, the animals seen, the runs begun. */
    private static long nanos, looks, seen, runs, worst, loggedAt;

    private Herds() {
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level) || level.getGameTime() % EVERY != 0) {
            return;
        }
        long start = System.nanoTime();
        long now = level.getGameTime();
        int near = 0, turned = 0;
        Int2LongOpenHashMap ran = null;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity == null || entity.leaving() || entity.absorbed()
                    || entity.stage() != Stage.HUNTING && entity.stage() != Stage.AWAKENING) {
                continue;
            }
            tremor.core.math.Vec3 c = entity.crawler().position();
            Vec3 at = new Vec3(c.x(), c.y(), c.z());
            AABB box = new AABB(at, at).inflate(Herd.SENSE);
            if (ran == null) {
                ran = RAN.computeIfAbsent(level, l -> new Int2LongOpenHashMap());
            }
            List<Animal> animals = level.getEntitiesOfClass(Animal.class, box, Herds::free);
            animals.sort(Comparator.comparingDouble(a -> a.distanceToSqr(at)));
            near += animals.size();
            for (Animal animal : animals) {
                if (turned >= TURNS) {
                    break; // the rest at the next look: the nearest first, not all in one tick
                }
                long since = ran.containsKey(animal.getId()) ? now - ran.get(animal.getId()) : Long.MAX_VALUE;
                if (Herd.flees(Math.sqrt(animal.distanceToSqr(at)), since)) {
                    ran.put(animal.getId(), now);
                    runs++;
                } else if (!Herd.running(since) || (now / EVERY + animal.getId()) % 4 != 0 || away(animal, at)) {
                    // Settled, or on its way. Else its own mind turned it (grazing, strolling) or it stands in a pen:
                    // away again, each once in four looks, so that those in a pen do not hold up the rest.
                    continue;
                }
                turned++;
                run(animal, at);
            }
            for (Bat bat : level.getEntitiesOfClass(Bat.class, box, Bat::isResting)) {
                if (bat.position().distanceTo(at) <= Herd.SENSE) {
                    bat.setResting(false); // as a bat a player comes near
                    level.levelEvent(null, 1025, bat.blockPosition(), 0);
                }
            }
        }
        if (ran != null) {
            ran.values().removeIf(t -> !Herd.remembered(now - t));
        }
        if (near > 0) {
            long spent = System.nanoTime() - start;
            nanos += spent;
            looks++;
            seen += near;
            worst = Math.max(worst, spent);
        }
        if (looks > 0 && now - loggedAt >= LOG_TICKS) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Herds: %d animals near tremors that hunt (%.0f a look on "
                            + "average), %d began to run; the server spent %.4f ms a tick on it on average, %.3f ms at "
                            + "worst in a tick it looked", seen, seen / (double) looks, runs,
                    nanos / 1e6 / Math.max(1, now - loggedAt), worst / 1e6));
            nanos = looks = seen = runs = worst = 0;
            loggedAt = now;
        } else if (looks == 0) {
            loggedAt = now;
        }
    }

    /** An animal free to run: alive, ridden by nobody, on no lead, not tamed, not being pulled under. */
    private static boolean free(Animal animal) {
        return animal.isAlive() && !animal.isVehicle() && !animal.isLeashed() && !animal.isNoAi()
                && !(animal instanceof TamableAnimal tamed && tamed.isTame()) && !animal.getTags().contains(Devour.TAG);
    }

    /** Whether {@code animal} is on its way somewhere farther from {@code from} than it is. */
    private static boolean away(Animal animal, Vec3 from) {
        net.minecraft.core.BlockPos to = animal.getNavigation().isDone() ? null : animal.getNavigation().getTargetPos();
        return to != null && to.distToCenterSqr(from) > animal.distanceToSqr(from);
    }

    /** {@code animal} runs on away from {@code from}: a way there for its path, and for its walk target if it has one. */
    private static void run(Animal animal, Vec3 from) {
        Vec3 away = DefaultRandomPos.getPosAway(animal, AWAY, AWAY_HIGH, from);
        if (away == null) {
            return;
        }
        animal.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(away, (float) SPEED, 0));
        animal.getNavigation().moveTo(away.x, away.y, away.z, SPEED);
    }
}
