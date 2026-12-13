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
import tremor.hollow.HollowDimension;
import tremor.hollow.HollowEntities;
import tremor.hollow.HollowManager;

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
 * command in the hollow the player is in, near them: a plug across the way, the rock round it smeared with its flesh,
 * a thick cord from it along the wall to a boil {@value #BUD_BACK} steps before it (the owner: not right by the plug,
 * «то смысл теряется»); strike the boil three times with the hand, blow by blow, and it bursts,
 * the slack runs along the cord and the plug withers open. It is laid where most of it shows from a step before the
 * boil (the boil, the cord's middle and the plug in sight) on a straight and level run of the way near the player.
 * <ul>
 *   <li>{@code /tremor hollow parts lay}: lays it near the player as the owner picked it (2026-11-27): the boil and
 *   its cord of the web family, the plug of the flesh family; {@code lay <web|flesh|skin>}: all of it of one family
 *   (what was laid before goes);</li>
 *   <li>{@code parts family <web|flesh|skin>}: the same parts, cord and all, in another family, where they lie;
 *   {@code parts cord <web|flesh|skin>}: only the cord;</li>
 *   <li>{@code parts go <bud|plug> [back]}: stands the player that many steps of the walk before the part (past it,
 *   if negative), off the boil's wall, facing the part; {@code parts view [back]}: that many steps before the boil
 *   (one), facing between it and its plug (both in one frame); {@code parts look <0..100> [most]}: turns the player
 *   where they stand to face that many hundredths of the way from the boil to the plug, by {@code most} degrees at the
 *   most (tick by tick: a film's turn of the head);</li>
 *   <li>{@code parts light <on|off>}: lights the way round the parts as lamps would (stills in plain light);</li>
 *   <li>{@code parts strike}, {@code parts burst}: a stroke at the boil, or all of them at once; {@code parts mend}:
 *   everything whole again (a film's next take), saying how many strokes the boil had taken; {@code parts clear}: all
 *   of it gone; {@code parts bulge}: a block of the smeared wall pushed out into the way, and back.</li>
 * </ul>
 * One demo at a time, kept while the server runs. Server thread.
 */
public final class HollowParts {
    public static final String[] FAMILIES = {"web", "flesh", "skin"};
    /** The owner's pick (2026-11-27): the boil «из макета "сети"», its cord as the boil's, the plug of flesh. */
    private static final int PICK_BUD = 0, PICK_CORD = 0, PICK_PLUG = 1;
    /**
     * The boil is laid this many steps of the walk before the plug (a survival
     * player standing still in the hollow sees some fourteen blocks since 2026-11-27, walking five or six); the stills
     * of the boil with its cord leading off are taken from this many steps before the boil.
     */
    private static final int BUD_BACK = 6, VIEW_BACK = 1;
    /**
     * Cells reached on foot looked at for a place at the most (6000 were all the open room the hollow was entered in,
     * one time); a place costing less than this is taken at once.
     */
    private static final int REACHED = 40_000, GOOD = 60;
    /** A way's section wider or higher than this is no place for a plug (cells): it is a cave. */
    private static final int SECTION_MOST = 12;

    /** What is laid: the walk it lies on, each part by name and the step of the walk it is at. */
    private static List<BlockPos> walk = List.of();
    private static final Map<String, HollowPart> PARTS = new HashMap<>();
    private static final Map<String, Integer> STEPS = new HashMap<>();
    /** The side of the walk the boil's wall is on. */
    private static Direction side;

    private HollowParts() {
    }

    /** {@code /tremor hollow parts ...} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        LiteralArgumentBuilder<CommandSourceStack> lay = Commands.literal("lay").executes(ctx -> say(ctx,
                lay(ctx.getSource().getPlayerOrException(), PICK_PLUG, PICK_BUD, PICK_CORD)));
        LiteralArgumentBuilder<CommandSourceStack> family = Commands.literal("family"), cord = Commands.literal("cord");
        for (int f = 0; f < FAMILIES.length; f++) {
            int which = f;
            lay.then(Commands.literal(FAMILIES[f]).executes(ctx -> say(ctx,
                    lay(ctx.getSource().getPlayerOrException(), which, which, which))));
            family.then(Commands.literal(FAMILIES[f]).executes(ctx -> {
                PARTS.values().forEach(part -> {
                    part.getEntityData().set(HollowPart.FAMILY, which);
                    part.getEntityData().set(HollowPart.CORD, which);
                });
                return say(ctx, PARTS.isEmpty() ? "Nothing is laid" : "The parts in the family " + FAMILIES[which]);
            }));
            cord.then(Commands.literal(FAMILIES[f]).executes(ctx -> {
                HollowPart bud = PARTS.get("bud");
                if (bud == null) {
                    return say(ctx, "No boil is laid");
                }
                bud.getEntityData().set(HollowPart.CORD, which);
                return say(ctx, "The cord in the family " + FAMILIES[which]);
            }));
        }
        LiteralArgumentBuilder<CommandSourceStack> go = Commands.literal("go");
        for (String name : new String[]{"bud", "plug"}) {
            go.then(Commands.literal(name).executes(ctx -> say(ctx, go(ctx.getSource().getPlayerOrException(), name, 5)))
                    .then(Commands.argument("back", IntegerArgumentType.integer(-10, 30)).executes(ctx -> say(ctx,
                            go(ctx.getSource().getPlayerOrException(), name, IntegerArgumentType.getInteger(ctx, "back"))))));
        }
        return Commands.literal("parts").then(lay).then(family).then(cord).then(go)
                .then(Commands.literal("view").executes(ctx -> say(ctx, view(ctx.getSource().getPlayerOrException(), VIEW_BACK)))
                        .then(Commands.argument("back", IntegerArgumentType.integer(0, 30)).executes(ctx -> say(ctx,
                                view(ctx.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(ctx, "back"))))))
                .then(Commands.literal("look").then(Commands.argument("share", IntegerArgumentType.integer(0, 100))
                        .executes(ctx -> say(ctx, look(ctx.getSource().getPlayerOrException(),
                                IntegerArgumentType.getInteger(ctx, "share"), 360)))
                        .then(Commands.argument("most", IntegerArgumentType.integer(1, 180)).executes(ctx -> say(ctx,
                                look(ctx.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(ctx, "share"),
                                        IntegerArgumentType.getInteger(ctx, "most")))))))
                .then(Commands.literal("light")
                        .then(Commands.literal("on").executes(ctx -> say(ctx, light(ctx.getSource().getLevel(), true))))
                        .then(Commands.literal("off").executes(ctx -> say(ctx, light(ctx.getSource().getLevel(), false)))))
                .then(Commands.literal("strike").executes(ctx -> say(ctx, strike(1))))
                .then(Commands.literal("burst").executes(ctx -> say(ctx, strike(PartRules.BURST_HITS))))
                .then(Commands.literal("mend").executes(ctx -> {
                    HollowPart bud = PARTS.get("bud");
                    String took = bud == null ? "" : " (the boil had taken " + bud.strokes() + " of " + bud.blows() + " strokes)";
                    PARTS.values().forEach(HollowPart::mend);
                    return say(ctx, "The parts are whole again" + took);
                }))
                .then(Commands.literal("bulge").executes(ctx -> say(ctx, bulge(ctx.getSource().getLevel()))))
                .then(Commands.literal("clear").executes(ctx -> {
                    clear();
                    return say(ctx, "The parts are gone");
                }));
    }

    private static int say(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /** Where {@code parts bulge} pushed a block of the wall out to, and from (null: nowhere). */
    private static BlockPos bulgedTo, bulgedFrom;

    /**
     * A block of the boil's wall two steps before the plug, over the height of the eyes, pushed out into the way as the
     * hollow's walls push theirs (its {@code WallShifter}); called again, pushed back. The smear must go with it.
     */
    private static String bulge(ServerLevel level) {
        if (bulgedTo != null) {
            level.setBlock(bulgedFrom, level.getBlockState(bulgedTo), 2);
            level.setBlock(bulgedTo, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            bulgedTo = bulgedFrom = null;
            return "The wall is back";
        }
        Integer at = STEPS.get("plug");
        if (at == null || side == null) {
            return "Nothing is laid";
        }
        BlockPos into = walk.get(at - 2).above(2), from = into.relative(side);
        if (!level.getBlockState(into).isAir() || !solid(level, from)) {
            return "No block of the wall to push out at " + into.toShortString();
        }
        level.setBlock(into, level.getBlockState(from), 2);
        level.setBlock(from, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
        bulgedTo = into;
        bulgedFrom = from;
        return "A block of the wall pushed out at " + into.toShortString();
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

    /** Stands {@code player} {@code back} steps before the boil, off its wall, facing between it and its plug. */
    private static String view(ServerPlayer player, int back) {
        HollowPart bud = PARTS.get("bud"), plug = PARTS.get("plug");
        if (bud == null || plug == null) {
            return "Nothing is laid";
        }
        BlockPos stand = off(player.serverLevel(), walk.get(Math.max(0, STEPS.get("bud") - back)), side);
        face(player, stand, bud.getBoundingBox().getCenter().add(plug.getBoundingBox().getCenter()).scale(0.5));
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
            bud.strike(tremor.core.lair.NestDrag.IRON); // a full swing of an iron sword
        }
        return bud.gone() ? "The boil has burst" : "The boil took " + bud.strokes() + " of " + bud.blows() + " strokes";
    }

    /**
     * Turns {@code player} where they stand to face {@code share} hundredths of the way from the boil to its plug, by
     * {@code most} degrees at the most, the shorter way round (called tick by tick: a film's turn of the head).
     */
    private static String look(ServerPlayer player, int share, int most) {
        HollowPart bud = PARTS.get("bud"), plug = PARTS.get("plug");
        if (bud == null || plug == null) {
            return "Nothing is laid";
        }
        Vec3 from = bud.getBoundingBox().getCenter(), to = plug.getBoundingBox().getCenter();
        Vec3 at = from.add(to.subtract(from).scale(share / 100.0)), eye = player.getEyePosition();
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
        float yaw = net.minecraft.util.Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - player.getYRot());
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))) - player.getXRot();
        player.teleportTo(player.serverLevel(), player.getX(), player.getY(), player.getZ(),
                player.getYRot() + Math.max(-most, Math.min(most, yaw)), player.getXRot() + Math.max(-most, Math.min(most, pitch)));
        return "Facing " + share + " hundredths of the way from the boil to the plug";
    }

    /**
     * Stands {@code player} {@code back} steps of the walk before the part (past it, if negative), off the boil's
     * wall, facing the part.
     */
    private static String go(ServerPlayer player, String name, int back) {
        HollowPart part = PARTS.get(name);
        if (part == null || part.isRemoved()) {
            return "No " + name + " is laid";
        }
        BlockPos stand = off(player.serverLevel(), walk.get(Math.max(0, Math.min(walk.size() - 1, STEPS.get(name) - back))), side);
        Vec3 at = part.getBoundingBox().getCenter();
        face(player, stand, at);
        return String.format(Locale.ROOT, "At %s, %.1f blocks from the %s", stand.toShortString(),
                Math.sqrt(at.distanceToSqr(stand.getX() + 0.5, stand.getY() + player.getEyeHeight(), stand.getZ() + 0.5)), name);
    }

    /** Stands {@code player} in {@code stand}, the eyes on {@code at}. */
    private static void face(ServerPlayer player, BlockPos stand, Vec3 at) {
        double dx = at.x - stand.getX() - 0.5, dy = at.y - stand.getY() - player.getEyeHeight(), dz = at.z - stand.getZ() - 0.5;
        player.teleportTo(player.serverLevel(), stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5,
                (float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))));
    }

    /** {@code cell} of the walk, or the cell beside it away from the wall {@code aside} if it lies against that wall. */
    public static BlockPos off(ServerLevel level, BlockPos cell, Direction aside) {
        if (aside == null) {
            return cell;
        }
        BlockPos away = cell.relative(aside.getOpposite());
        return !passable(level, cell.relative(aside)) && standable(level, away) ? away : cell;
    }

    // ---- laying ----

    /**
     * A place the demo can lie: the straight and level run of the way it lies on (walked in films: a step up stops a
     * walk, and a step down by the plug made it five high, seen in the game on 2026-11-27), the plug's step of it and
     * the way there, its section, the side of the wall the boil sits on, the boil's face and the face the cord ends on,
     * the cord's faces and line; and how good a place it is for a still from {@value #VIEW_BACK} steps before the boil,
     * off its wall: how many of the boil, the cord's middle and the plug are in sight from there, how far the boil and
     * the plug are from the eye (blocks) and how far apart they are seen (degrees).
     */
    private record Place(List<BlockPos> walk, int at, Direction way, int[] cells, Direction aside, long host, long rim,
                         long[] faces, double[] line, int seen, double boil, double plug, double apart) {
        /**
         * The less the better: all of it in sight first, then the boil within a stroke's reach but not in the face (a
         * way two wide, the eye off the boil's wall), both in one frame (a frame is some hundred degrees wide), a short
         * cord.
         */
        double cost() {
            return (3 - seen) * 1500 + (boil > 2.7 ? 500 : boil < 1.3 ? 400 : 0) + Math.max(0, apart - 75) * 20
                    + faces.length * 4;
        }
    }

    /**
     * Lays the demo near {@code player}, the plug, the boil and its cord of these families: of every straight and level
     * run of the ways a player reaches on foot from there, nearest first (the walks to the hearts wind: on one there
     * were five places one time, none straight), where the way is a tunnel at the plug and a cord runs along its wall
     * from the boil to the plug, the first where all of it is in sight from a step before the boil, or else the best.
     * What it did, for the command.
     */
    private static String lay(ServerPlayer player, int plugFamily, int budFamily, int cordFamily) throws CommandSyntaxException {
        ServerLevel level = player.serverLevel();
        if (HollowManager.event(player) == null || !HollowDimension.is(level)) {
            return "You are not in a hollow";
        }
        clear();
        SurfacePath.Solid rock = (x, y, z) -> solid(level, new BlockPos(x, y, z));
        long seed = level.getGameTime() * 31 + player.blockPosition().asLong();
        double cu = 6.5 + 3 * Math.floorMod(seed, 100L) / 100.0, cv = 6.5 + 3 * Math.floorMod(seed / 100, 100L) / 100.0;
        Place best = null;
        int places = 0, runs = 0, at = VIEW_BACK + BUD_BACK, length = at + 3;
        List<BlockPos> reached = reachable(level, player.blockPosition());
        Set<BlockPos> standing = new java.util.HashSet<>(reached);
        search:
        for (BlockPos first : reached) {
            for (Direction way : Direction.Plane.HORIZONTAL) {
                List<BlockPos> found = new ArrayList<>(length);
                for (int k = 0; k < length && standing.contains(first.relative(way, k)); k++) {
                    found.add(first.relative(way, k));
                }
                if (found.size() < length) {
                    continue;
                }
                runs++;
                BlockPos cell = found.get(at), boil = found.get(at - BUD_BACK);
                int[] cells = section(level, cell, way);
                if (cells == null) {
                    continue;
                }
                for (Direction aside : new Direction[]{way.getClockWise(), way.getCounterClockWise()}) {
                    long host = wall(level, boil.above(), aside), rim = wall(level, cell.above(), aside);
                    long[] faces = host == NONE || rim == NONE ? null : SurfacePath.find(rock, host, rim, 10);
                    if (faces == null || faces.length > 2 * BUD_BACK + 8) {
                        continue;
                    }
                    places++;
                    double[] line = SurfacePath.line(faces, SurfacePath.point(host, cu, cv), SurfacePath.middle(rim), seed);
                    // What of it shows from where the stills are taken: the boil, the cord's middle, the plug's middle.
                    BlockPos stand = off(level, found.get(Math.max(0, at - BUD_BACK - VIEW_BACK)), aside);
                    Vec3 eye = new Vec3(stand.getX() + 0.5, stand.getY() + 1.62, stand.getZ() + 0.5);
                    int middle = line.length / 6, on = SurfacePath.side(faces[Math.min(middle, faces.length - 1)]);
                    int out = SurfacePath.side(host);
                    Vec3 boilAt = new Vec3(line[0] + 0.3 * SurfacePath.DX[out], line[1] + 0.3 * SurfacePath.DY[out],
                            line[2] + 0.3 * SurfacePath.DZ[out]), plugAt = middle(cells);
                    int seen = (sees(level, eye, boilAt) ? 1 : 0)
                            + (sees(level, eye, new Vec3(line[3 * middle] + 0.2 * SurfacePath.DX[on], line[3 * middle + 1]
                            + 0.2 * SurfacePath.DY[on], line[3 * middle + 2] + 0.2 * SurfacePath.DZ[on])) ? 1 : 0)
                            + (sees(level, eye, plugAt) ? 1 : 0);
                    Vec3 toBoil = boilAt.subtract(eye), toPlug = plugAt.subtract(eye);
                    double apart = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, toBoil.normalize().dot(toPlug.normalize())))));
                    Place place = new Place(found, at, way, cells, aside, host, rim, faces, line, seen, toBoil.length(),
                            toPlug.length(), apart);
                    if (best == null || place.cost() < best.cost()) {
                        best = place;
                    }
                }
                if (best != null && best.cost() < GOOD) {
                    break search;
                }
            }
        }
        if (best == null) {
            return "No place for a plug on the " + runs + " straight and level runs of the " + reached.size()
                    + " cells reached on foot (the room the hollow is entered in has been seen shut)";
        }
        walk = best.walk;
        side = best.aside;
        // The plug (its smear the clients lay on the rock as it stands), then the boil whose cord holds it.
        CompoundTag shut = new CompoundTag();
        shut.putIntArray("cells", best.cells);
        shut.putInt("way", best.way.get3DDataValue());
        shut.putLong("seed", seed);
        HollowPart plug = add(level, "plug", best.at, HollowPart.PLUG, plugFamily, shut, middle(best.cells));
        double[] end = SurfacePath.middle(best.rim);
        CompoundTag bud = new CompoundTag();
        bud.putLong("face", best.host);
        bud.putDouble("cu", cu);
        bud.putDouble("cv", cv);
        bud.putLongArray("cord", best.faces);
        bud.putDouble("ex", end[0]);
        bud.putDouble("ey", end[1]);
        bud.putDouble("ez", end[2]);
        bud.putDouble("length", SurfacePath.length(best.line));
        bud.putInt("target", plug.getId());
        bud.putLong("seed", seed);
        add(level, "bud", best.at - BUD_BACK, HollowPart.BUD, budFamily, bud, new Vec3(best.line[0], best.line[1], best.line[2]))
                .getEntityData().set(HollowPart.CORD, cordFamily);
        return String.format(Locale.ROOT, "Laid (the plug %s, the boil %s, its cord %s): a plug of %d cells at %s, %d faces "
                        + "of rock round it smeared, its boil %d steps before it on the %s wall, a cord of %.1f blocks over %d "
                        + "faces; the best of %d places on %d straight and level runs of the ways: from %d steps before the "
                        + "boil %d of 3 in sight (the boil, the cord's middle, the plug), the boil %.1f blocks from the eye and "
                        + "the plug %.1f, %.0f degrees apart", FAMILIES[plugFamily], FAMILIES[budFamily], FAMILIES[cordFamily],
                best.cells.length / 3, walk.get(best.at).toShortString(), tremor.core.shape.WallSmear.faces(rock::solid, best.cells, PartRules.SMEAR_REACH).length / 4, BUD_BACK,
                best.aside.getName(), bud.getDouble("length"), best.faces.length, places, runs, VIEW_BACK, best.seen,
                best.boil, best.plug, best.apart);
    }

    /** The middle of {@code cells} ({@code x, y, z} of each). */
    public static Vec3 middle(int[] cells) {
        double x = 0, y = 0, z = 0;
        for (int i = 0; i < cells.length; i += 3) {
            x += cells[i] + 0.5;
            y += cells[i + 1] + 0.5;
            z += cells[i + 2] + 0.5;
        }
        int n = cells.length / 3;
        return new Vec3(x / n, y / n, z / n);
    }

    /** Whether nothing solid stands between {@code eye} and {@code at}. */
    public static boolean sees(ServerLevel level, Vec3 eye, Vec3 at) {
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(eye, at,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty()));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getLocation().distanceToSqr(at) < 0.09;
    }

    private static HollowPart add(ServerLevel level, String name, int step, int kind, int family, CompoundTag geom, Vec3 at) {
        HollowPart part = HollowEntities.PART.get().create(level);
        part.set(kind, family, geom, at);
        level.addFreshEntity(part);
        PARTS.put(name, part);
        STEPS.put(name, step);
        return part;
    }

    public static final long NONE = Long.MIN_VALUE;

    /** The face of the wall {@code aside} of {@code cell}, within two cells of it; {@link #NONE} if there is none. */
    public static long wall(ServerLevel level, BlockPos cell, Direction aside) {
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
    public static int[] section(ServerLevel level, BlockPos cell, Direction way) {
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

    /** The cells a player can stand in reached on foot from {@code from}, nearest first, {@value #REACHED} at the most. */
    private static List<BlockPos> reachable(ServerLevel level, BlockPos from) {
        BlockPos start = from;
        for (int down = 0; down < 4 && !standable(level, start); down++) {
            start = start.below();
        }
        Set<BlockPos> seen = new LinkedHashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty() && seen.size() < REACHED) {
            BlockPos at = queue.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy = 1; dy >= -1; dy--) {
                    BlockPos to = at.relative(d).above(dy);
                    if (!seen.contains(to) && standable(level, to) && passable(level, (dy > 0 ? at : to).above(2))) {
                        seen.add(to);
                        queue.add(to);
                    }
                }
            }
        }
        return new ArrayList<>(seen);
    }

    public static boolean passable(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty();
    }

    public static boolean solid(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).isSolidRender(level, at);
    }

    public static boolean standable(ServerLevel level, BlockPos at) {
        return passable(level, at) && passable(level, at.above()) && !passable(level, at.below());
    }
}
