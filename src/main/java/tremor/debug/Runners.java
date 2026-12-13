package tremor.debug;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Players who only make noise ({@code /tremor runner}): a second player running, for the checks of the pack
 * ({@code tremor.entity.Packs}) in an autotest of one client. Each is a NeoForge {@link FakePlayer} the server moves
 * back and forth between two points as it moves a real player ({@code Entity.move} as a player, then its landing
 * checked), so its steps, sprinting steps and landings are the game's own vibrations, heard through the ground and
 * told apart as a real player's are; it is in no player list, so nothing strikes or takes it, and a named armour stand
 * goes with it so that a film shows where it is. Nothing is saved: the stands go when the runners are cleared or the
 * server stops. Server thread only.
 */
public final class Runners {
    /** How a runner moves: standing still (silent), walking, sprinting, sprinting and jumping whenever it lands. */
    enum Pace {
        STILL(0), WALK(0.2158), RUN(0.2806), JUMP(0.2806);

        /** A player's speed on the ground at this pace (blocks a tick: vanilla's walk and sprint). */
        final double speed;

        Pace(double speed) {
            this.speed = speed;
        }
    }

    private static final class Runner {
        final FakePlayer body;
        final ArmorStand marker;
        final Vec3 from, to;
        Pace pace;
        boolean back;
        double vy;

        Runner(FakePlayer body, ArmorStand marker, Vec3 from, Vec3 to, Pace pace) {
            this.body = body;
            this.marker = marker;
            this.from = from;
            this.to = to;
            this.pace = pace;
        }
    }

    /** A runner turns back this near its end (blocks). */
    private static final double TURN = 0.6;
    /** Vanilla's gravity and drag on a player's fall, and a jump's push. */
    private static final double GRAVITY = 0.08, DRAG = 0.98, JUMP = 0.42;

    private static final Map<ServerLevel, Map<String, Runner>> RUNNERS = new HashMap<>();

    private Runners() {
    }

    /** One game tick of the level's runners. */
    public static void tick(ServerLevel level) {
        Map<String, Runner> runners = RUNNERS.get(level);
        if (runners == null) {
            return;
        }
        for (Runner r : runners.values()) {
            FakePlayer body = r.body;
            Vec3 goal = r.back ? r.from : r.to;
            double dx = goal.x - body.getX(), dz = goal.z - body.getZ(), d = Math.hypot(dx, dz);
            if (d < TURN) {
                r.back = !r.back;
            }
            double mx = d > 1e-6 ? dx / d * r.pace.speed : 0, mz = d > 1e-6 ? dz / d * r.pace.speed : 0;
            body.setSprinting(r.pace == Pace.RUN || r.pace == Pace.JUMP);
            if (r.pace == Pace.JUMP && body.onGround()) {
                r.vy = JUMP;
            }
            if (mx != 0 || mz != 0) {
                body.setYRot((float) Math.toDegrees(Math.atan2(-mx, mz)));
                body.setYHeadRot(body.getYRot());
            }
            double y = body.getY();
            body.move(MoverType.PLAYER, new Vec3(mx, r.vy, mz));
            // As the server does after a real player's move: the landing is checked (its hit_ground, heard).
            body.doCheckFallDamage(mx, body.getY() - y, mz, body.onGround());
            if (body.verticalCollisionBelow) {
                r.vy = 0;
            }
            r.vy = (r.vy - GRAVITY) * DRAG;
            r.marker.setPos(body.getX(), body.getY(), body.getZ());
            r.marker.setYRot(body.getYRot());
        }
    }

    /** {@code /tremor runner add <name> <from> <to> [pace] | pace <name> <pace> | clear}. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        var to = Commands.argument("to", Vec3Argument.vec3()).executes(ctx -> add(ctx, Pace.RUN));
        var pace = Commands.argument("name", StringArgumentType.word());
        for (Pace p : Pace.values()) {
            String id = p.name().toLowerCase(Locale.ROOT);
            to.then(Commands.literal(id).executes(ctx -> add(ctx, p)));
            pace.then(Commands.literal(id).executes(ctx -> pace(ctx, p)));
        }
        return Commands.literal("runner")
                .then(Commands.literal("add").then(Commands.argument("name", StringArgumentType.word())
                        .then(Commands.argument("from", Vec3Argument.vec3()).then(to))))
                .then(Commands.literal("pace").then(pace))
                .then(Commands.literal("clear").executes(Runners::clear));
    }

    private static int add(CommandContext<CommandSourceStack> ctx, Pace pace) {
        ServerLevel level = ctx.getSource().getLevel();
        String name = StringArgumentType.getString(ctx, "name");
        Vec3 from = Vec3Argument.getVec3(ctx, "from"), to = Vec3Argument.getVec3(ctx, "to");
        remove(level, name);
        FakePlayer body = new FakePlayer(level, new GameProfile(
                UUID.nameUUIDFromBytes(("tremor-runner:" + name).getBytes(StandardCharsets.UTF_8)), name));
        body.moveTo(from.x, from.y, from.z, 0, 0);
        ArmorStand marker = new ArmorStand(level, from.x, from.y, from.z);
        marker.setNoGravity(true);
        marker.setInvulnerable(true);
        marker.setSilent(true);
        marker.setCustomName(Component.literal(name));
        marker.setCustomNameVisible(true);
        marker.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.PLAYER_HEAD));
        marker.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        marker.addTag("tremor_runner");
        level.addFreshEntity(marker);
        RUNNERS.computeIfAbsent(level, l -> new HashMap<>()).put(name, new Runner(body, marker, from, to, pace));
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Runner %s %s between %.0f %.0f "
                + "and %.0f %.0f", name, pace.name().toLowerCase(Locale.ROOT), from.x, from.z, to.x, to.z)), false);
        return 1;
    }

    /** Whether {@code id} is a runner of {@code level} (a fake player: in no player list). */
    public static boolean runs(ServerLevel level, UUID id) {
        Map<String, Runner> runners = RUNNERS.get(level);
        return runners != null && runners.values().stream().anyMatch(r -> r.body.getUUID().equals(id));
    }

    private static int pace(CommandContext<CommandSourceStack> ctx, Pace pace) {
        String name = StringArgumentType.getString(ctx, "name");
        Map<String, Runner> runners = RUNNERS.get(ctx.getSource().getLevel());
        Runner runner = runners == null ? null : runners.get(name);
        if (runner == null) {
            ctx.getSource().sendFailure(Component.literal("No runner " + name + " here"));
            return 0;
        }
        runner.pace = pace;
        ctx.getSource().sendSuccess(() -> Component.literal("Runner " + name + " "
                + pace.name().toLowerCase(Locale.ROOT)), false);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        Map<String, Runner> runners = RUNNERS.remove(ctx.getSource().getLevel());
        int count = runners == null ? 0 : runners.size();
        if (runners != null) {
            runners.values().forEach(r -> r.marker.discard());
        }
        ctx.getSource().sendSuccess(() -> Component.literal(count + " runner(s) cleared"), false);
        return count;
    }

    private static void remove(ServerLevel level, String name) {
        Map<String, Runner> runners = RUNNERS.get(level);
        Runner old = runners == null ? null : runners.remove(name);
        if (old != null) {
            old.marker.discard();
        }
    }

    /** The server stops: every runner goes, its stand too (before the levels are saved for the last time). */
    public static void clearAll() {
        RUNNERS.values().forEach(runners -> runners.values().forEach(r -> r.marker.discard()));
        RUNNERS.clear();
    }
}
