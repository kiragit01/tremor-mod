package tremor.hollow.parts;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.core.shape.SwallowBlots;
import tremor.hollow.HollowDimension;
import tremor.hollow.HollowEntities;
import tremor.hollow.HollowEvent;
import tremor.hollow.HollowManager;
import tremor.hollow.level.HollowLevels;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A mock of the look of the parts the hollow's new events are made of (the owner, 2026-11-27: he liked the pool of
 * events and asked how it would look), to choose a family of the look from in the game; not the game's rules. Laid by
 * command in the hollow the player is in, on the walk to its nearest heart: a plug across the way, a thick cord from it
 * along the wall to a boil a few steps before it; strike the boil three times with the hand and it bursts, the slack
 * runs along the cord and the plug withers open.
 * <ul>
 *   <li>{@code /tremor hollow parts lay <web|flesh|skin>}: lays it ahead of the player (what was laid before goes);</li>
 *   <li>{@code parts family <web|flesh|skin>}: the same parts in another family, where they lie;</li>
 *   <li>{@code parts go <bud|plug> [back]}: stands the player that many steps of the walk before the part, facing it;
 *   {@code parts view [back]}: that many steps before the boil, facing between it and its plug (both in one frame);</li>
 *   <li>{@code parts light <on|off>}: lights the way round the parts as lamps would (stills in plain light);</li>
 *   <li>{@code parts strike}, {@code parts burst}: a stroke at the boil, or all of them at once; {@code parts mend}:
 *   everything whole again (a film's next take); {@code parts clear}: all of it gone.</li>
 * </ul>
 * One demo at a time, kept while the server runs. Server thread.
 */
public final class HollowParts {
    public static final String[] FAMILIES = {"web", "flesh", "skin"};
    /** The plug is laid this many steps of the walk ahead at least, the boil this many before the plug. */
    private static final int AHEAD = 9, BUD_BACK = 4;
    /** A way's section wider or higher than this is no place for a plug (cells): it is a cave. */
    private static final int SECTION_MOST = 12;

    /** What is laid: the walk it lies on, each part by name and the step of the walk it is at. */
    private static List<BlockPos> walk = List.of();
    private static final Map<String, HollowPart> PARTS = new HashMap<>();
    private static final Map<String, Integer> STEPS = new HashMap<>();

    private HollowParts() {
    }

    /** {@code /tremor hollow parts ...} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        LiteralArgumentBuilder<CommandSourceStack> lay = Commands.literal("lay"), family = Commands.literal("family");
        for (int f = 0; f < FAMILIES.length; f++) {
            int which = f;
            lay.then(Commands.literal(FAMILIES[f]).executes(ctx -> say(ctx, lay(ctx.getSource().getPlayerOrException(), which))));
            family.then(Commands.literal(FAMILIES[f]).executes(ctx -> {
                PARTS.values().forEach(part -> part.getEntityData().set(HollowPart.FAMILY, which));
                return say(ctx, PARTS.isEmpty() ? "Nothing is laid" : "The parts in the family " + FAMILIES[which]);
            }));
        }
        LiteralArgumentBuilder<CommandSourceStack> go = Commands.literal("go");
        for (String name : new String[]{"bud", "plug"}) {
            go.then(Commands.literal(name).executes(ctx -> say(ctx, go(ctx.getSource().getPlayerOrException(), name, 5)))
                    .then(Commands.argument("back", IntegerArgumentType.integer(0, 30)).executes(ctx -> say(ctx,
                            go(ctx.getSource().getPlayerOrException(), name, IntegerArgumentType.getInteger(ctx, "back"))))));
        }
        return Commands.literal("parts").then(lay).then(family).then(go)
                .then(Commands.literal("view").executes(ctx -> say(ctx, view(ctx.getSource().getPlayerOrException(), 3)))
                        .then(Commands.argument("back", IntegerArgumentType.integer(0, 30)).executes(ctx -> say(ctx,
                                view(ctx.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(ctx, "back"))))))
                .then(Commands.literal("light")
                        .then(Commands.literal("on").executes(ctx -> say(ctx, light(ctx.getSource().getLevel(), true))))
                        .then(Commands.literal("off").executes(ctx -> say(ctx, light(ctx.getSource().getLevel(), false)))))
                .then(Commands.literal("strike").executes(ctx -> say(ctx, strike(1))))
                .then(Commands.literal("burst").executes(ctx -> say(ctx, strike(PartRules.BURST_HITS))))
                .then(Commands.literal("mend").executes(ctx -> {
                    PARTS.values().forEach(HollowPart::mend);
                    return say(ctx, "The parts are whole again");
                }))
                .then(Commands.literal("clear").executes(ctx -> {
                    clear();
                    return say(ctx, "The parts are gone");
                }));
    }

    private static int say(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /** Where {@code parts light on} put its lights. */
    private static final List<BlockPos> LIGHTS = new ArrayList<>();

    /** Lights over the walk from a few steps before the first part to a few past the last, or takes them away. */
    private static String light(ServerLevel level, boolean on) {
        for (BlockPos at : LIGHTS) {
            if (level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.LIGHT)) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            }
        }
        LIGHTS.clear();
        if (!on || STEPS.isEmpty()) {
            return "The lights are off";
        }
        int from = STEPS.values().stream().mapToInt(Integer::intValue).min().getAsInt() - 7;
        int to = STEPS.values().stream().mapToInt(Integer::intValue).max().getAsInt() + 3;
        for (int i = Math.max(0, from); i <= Math.min(walk.size() - 1, to); i += 2) {
            BlockPos at = walk.get(i).above(2);
            if (level.getBlockState(at).isAir()) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.LightBlock.LEVEL, 13), 2);
                LIGHTS.add(at);
            }
        }
        return LIGHTS.size() + " lights over the walk";
    }

    /** Stands {@code player} {@code back} steps before the boil, facing between it and its plug. */
    private static String view(ServerPlayer player, int back) {
        HollowPart bud = PARTS.get("bud"), plug = PARTS.get("plug");
        if (bud == null || plug == null) {
            return "Nothing is laid";
        }
        BlockPos stand = walk.get(Math.max(0, STEPS.get("bud") - back));
        Vec3 at = bud.getBoundingBox().getCenter().add(plug.getBoundingBox().getCenter()).scale(0.5);
        double dx = at.x - stand.getX() - 0.5, dy = at.y - stand.getY() - player.getEyeHeight(), dz = at.z - stand.getZ() - 0.5;
        player.teleportTo(player.serverLevel(), stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5,
                (float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))));
        return "At " + stand.toShortString() + ", the boil and its plug ahead";
    }

    private static void clear() {
        if (!PARTS.isEmpty() && PARTS.values().iterator().next().level() instanceof ServerLevel level) {
            light(level, false);
        }
        PARTS.values().forEach(HollowPart::discard);
        PARTS.clear();
        STEPS.clear();
        walk = List.of();
    }

    private static String strike(int times) {
        HollowPart bud = PARTS.get("bud");
        if (bud == null || bud.isRemoved()) {
            return "No boil is laid";
        }
        for (int i = 0; i < times; i++) {
            bud.strike();
        }
        return bud.gone() ? "The boil has burst" : "The boil took " + bud.hits() + " of " + PartRules.BURST_HITS + " strokes";
    }

    /** Stands {@code player} {@code back} steps of the walk before the part, facing it. */
    private static String go(ServerPlayer player, String name, int back) {
        HollowPart part = PARTS.get(name);
        if (part == null || part.isRemoved()) {
            return "No " + name + " is laid";
        }
        BlockPos stand = walk.get(Math.max(0, STEPS.get(name) - back));
        Vec3 at = part.getBoundingBox().getCenter();
        double dx = at.x - stand.getX() - 0.5, dy = at.y - stand.getY() - player.getEyeHeight(), dz = at.z - stand.getZ() - 0.5;
        player.teleportTo(player.serverLevel(), stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5,
                (float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))));
        return String.format(Locale.ROOT, "At %s, %.1f blocks from the %s", stand.toShortString(),
                Math.sqrt(dx * dx + dy * dy + dz * dz), name);
    }

    // ---- laying ----

    /** Lays the demo ahead of {@code player} on the walk to the nearest heart; what it did, for the command. */
    private static String lay(ServerPlayer player, int family) throws CommandSyntaxException {
        HollowEvent event = HollowManager.event(player);
        ServerLevel level = player.serverLevel();
        BlockPos node = event == null || !HollowDimension.is(level) ? null : HollowLevels.node(event, player.position());
        if (node == null) {
            return "You are not in a hollow with a heart";
        }
        clear();
        List<BlockPos> found = walk(level, player.blockPosition(), node);
        if (found == null) {
            return "No walk from here to the heart at " + node.toShortString();
        }
        SurfacePath.Solid rock = (x, y, z) -> solid(level, new BlockPos(x, y, z));
        long seed = level.getGameTime() * 31 + node.asLong();
        // The first place ahead where the way is a tunnel and a cord runs along its wall from the boil to the plug.
        for (int at = AHEAD; at + 2 < found.size(); at++) {
            BlockPos cell = found.get(at), before = found.get(at - 1), boil = found.get(at - BUD_BACK);
            Direction way = Direction.fromDelta(found.get(at + 1).getX() - cell.getX(), 0, found.get(at + 1).getZ() - cell.getZ());
            if (way == null || cell.getY() != before.getY() || cell.getY() != found.get(at + 1).getY()) {
                continue;
            }
            int[] cells = section(level, cell, way);
            if (cells == null) {
                continue;
            }
            for (Direction aside : new Direction[]{way.getClockWise(), way.getCounterClockWise()}) {
                long host = wall(level, boil.above(), aside), rim = wall(level, cell.above(), aside);
                long[] faces = host == NONE || rim == NONE ? null : SurfacePath.find(rock, host, rim, 16);
                if (faces == null || faces.length > 3 * BUD_BACK + 6) {
                    continue;
                }
                walk = found;
                // The plug, then the boil whose cord holds it.
                CompoundTag shut = new CompoundTag();
                shut.putIntArray("cells", cells);
                shut.putInt("way", way.get3DDataValue());
                shut.putLong("seed", seed);
                double mx = 0, my = 0, mz = 0;
                for (int i = 0; i < cells.length; i += 3) {
                    mx += cells[i] + 0.5;
                    my += cells[i + 1] + 0.5;
                    mz += cells[i + 2] + 0.5;
                }
                int n = cells.length / 3;
                HollowPart plug = add(level, "plug", at, HollowPart.PLUG, family, shut, new Vec3(mx / n, my / n, mz / n));
                double cu = 6.5 + 3 * Math.floorMod(seed, 100L) / 100.0, cv = 6.5 + 3 * Math.floorMod(seed / 100, 100L) / 100.0;
                double[] middle = point(host, cu, cv), end = SurfacePath.middle(rim);
                CompoundTag bud = new CompoundTag();
                bud.putLong("face", host);
                bud.putDouble("cu", cu);
                bud.putDouble("cv", cv);
                bud.putLongArray("cord", faces);
                bud.putDouble("ex", end[0]);
                bud.putDouble("ey", end[1]);
                bud.putDouble("ez", end[2]);
                bud.putDouble("length", SurfacePath.length(SurfacePath.line(faces, middle, end, seed)));
                bud.putInt("target", plug.getId());
                bud.putLong("seed", seed);
                add(level, "bud", at - BUD_BACK, HollowPart.BUD, family, bud, new Vec3(middle[0], middle[1], middle[2]));
                return String.format(Locale.ROOT, "Laid in the family %s: a plug of %d cells %d steps ahead at %s, its boil "
                                + "%d steps before it on the %s wall, a cord of %.1f blocks over %d faces", FAMILIES[family], n,
                        at, cell.toShortString(), BUD_BACK, aside.getName(), bud.getDouble("length"), faces.length);
            }
        }
        return "No place for a plug on the " + found.size() + " steps of the walk to the heart at " + node.toShortString();
    }

    private static HollowPart add(ServerLevel level, String name, int step, int kind, int family, CompoundTag geom, Vec3 at) {
        HollowPart part = HollowEntities.PART.get().create(level);
        part.set(kind, family, geom, at);
        level.addFreshEntity(part);
        PARTS.put(name, part);
        STEPS.put(name, step);
        return part;
    }

    /** The point at texel (u, v) of {@code face}. */
    public static double[] point(long face, double u, double v) {
        int s = SurfacePath.side(face);
        int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        return new double[]{SurfacePath.x(face) + o[0] + (a[0] * u + b[0] * v) / 16,
                SurfacePath.y(face) + o[1] + (a[1] * u + b[1] * v) / 16, SurfacePath.z(face) + o[2] + (a[2] * u + b[2] * v) / 16};
    }

    private static final long NONE = Long.MIN_VALUE;

    /** The face of the wall {@code aside} of {@code cell}, within two cells of it; {@link #NONE} if there is none. */
    private static long wall(ServerLevel level, BlockPos cell, Direction aside) {
        BlockPos at = cell;
        for (int k = 0; k < 3; k++) {
            BlockPos next = at.relative(aside);
            if (solid(level, next)) {
                return SurfacePath.face(next.getX(), next.getY(), next.getZ(), aside.getOpposite().get3DDataValue());
            }
            if (!passable(level, next)) {
                return NONE;
            }
            at = next;
        }
        return NONE;
    }

    /**
     * The open cells of the way's section at {@code cell} across {@code way} ({@code x, y, z} of each), or null if it
     * is no tunnel there (it opens wider than two cells aside or higher than four).
     */
    private static int[] section(ServerLevel level, BlockPos cell, Direction way) {
        Direction aside = way.getClockWise();
        Set<BlockPos> seen = new LinkedHashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(cell);
        queue.add(cell);
        while (!queue.isEmpty()) {
            BlockPos at = queue.poll();
            for (BlockPos to : new BlockPos[]{at.relative(aside), at.relative(aside.getOpposite()), at.above(), at.below()}) {
                if (seen.contains(to) || !passable(level, to)) {
                    continue;
                }
                int across = (to.getX() - cell.getX()) * aside.getStepX() + (to.getZ() - cell.getZ()) * aside.getStepZ();
                if (Math.abs(across) > 2 || to.getY() < cell.getY() - 1 || to.getY() > cell.getY() + 4
                        || seen.size() >= SECTION_MOST) {
                    return null;
                }
                seen.add(to);
                queue.add(to);
            }
        }
        int[] cells = new int[3 * seen.size()];
        int i = 0;
        for (BlockPos at : seen) {
            cells[i++] = at.getX();
            cells[i++] = at.getY();
            cells[i++] = at.getZ();
        }
        return cells;
    }

    /** The walk on foot from {@code from} to a cell beside {@code node}, or null. */
    private static List<BlockPos> walk(ServerLevel level, BlockPos from, BlockPos node) {
        BlockPos start = from;
        for (int down = 0; down < 4 && !standable(level, start); down++) {
            start = start.below();
        }
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        parent.put(start, start);
        queue.add(start);
        while (!queue.isEmpty() && parent.size() < 60_000) {
            BlockPos at = queue.poll();
            if (Math.abs(at.getX() - node.getX()) + Math.abs(at.getZ() - node.getZ()) <= 1 && Math.abs(at.getY() - node.getY()) <= 1) {
                List<BlockPos> path = new ArrayList<>();
                for (BlockPos p = at; ; p = parent.get(p)) {
                    path.add(0, p);
                    if (p.equals(start)) {
                        return path;
                    }
                }
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy = 1; dy >= -1; dy--) {
                    BlockPos to = at.relative(d).above(dy);
                    if (!parent.containsKey(to) && standable(level, to)
                            && passable(level, (dy > 0 ? at : to).above(2))) {
                        parent.put(to, at);
                        queue.add(to);
                    }
                }
            }
        }
        return null;
    }

    private static boolean passable(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty();
    }

    private static boolean solid(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).isSolidRender(level, at);
    }

    private static boolean standable(ServerLevel level, BlockPos at) {
        return passable(level, at) && passable(level, at.above()) && !passable(level, at.below());
    }
}
