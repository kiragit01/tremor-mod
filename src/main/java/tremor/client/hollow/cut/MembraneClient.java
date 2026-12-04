package tremor.client.hollow.cut;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector2ic;
import org.joml.Vector4f;
import tremor.Tremor;
import tremor.client.hollow.HollowPulse;
import tremor.client.render.DeformationRenderer;
import tremor.config.TremorConfig;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.WallSmear;
import tremor.hollow.cut.Membrane;
import tremor.network.TremorCutPayload;
import tremor.network.TremorMembranePayload;

/**
 * MOCK (with {@code tremor.hollow.cut.Membranes}): the membranes of flesh this client was told of, drawn, and what its
 * player does at them told to the server. A membrane is drawn texel by texel on the world's texel grid, each texel a
 * small slab of the lair's flesh in its own texture's colours, a texel thick, across the middle of its cells: dark
 * flesh with darker blotches and creases, a ragged thicker band round its rim, and over it strands of the lighter
 * flesh running in from the rim and forking, as the hollow's web runs over its rock; each beat of the heart sends its
 * light in along them (the web's own two looks: dim at rest, lit at the full for the beat). Where it is cut there is
 * nothing, and the tunnel beyond shows through. The edge of a gap swells out of the sheet both ways as it parts and
 * shows the flesh's lit colours, at their own full light while it is raw and never dark after, so that a cut is seen
 * in the hollow's dark by its edges; a cut weaving itself shut grows strands of the lighter flesh across its gap before
 * it closes, and leaves a scar that fades. A blow sends a ragged ring of lighter flesh out over the sheet from where it
 * landed. The rock round it is smeared with the same flesh, all but whole by its rim and thinning out over a block or
 * two into the bare rock ({@link WallSmear}; the owner: «на стенах рядом было гуще показано что оно встроено в стену а
 * не отдельный визуал»): flat hard texels just off the faces, in the texture's own pixels.
 * <p>
 * It is no block: this client keeps its player off it until it is torn open, as the lair's grip does
 * ({@code tremor.client.lair.GripTouch}): they cannot walk into it, whatever way they come at it. The crosshair rests on
 * it before anything behind it within the reach a block has: a click there is a blow, told to the server with where it
 * landed, the arm swinging, the swing to come back as after any blow (held, or a use, nothing more); nothing behind it
 * is hit, mined, used or outlined. The first time one stands at a membrane without cutting it, a hint in the air at
 * its edge says what cuts it ({@link SeamHint}). Render thread.
 */
public final class MembraneClient {
    private static final ResourceLocation FLESH = texture("lair_grip"), DARK = texture("lair_vein"),
            CREASE = texture("lair_grip_burst"), DIM = texture("lair_vein_dim"), RAW = texture("lair_grip_marked"),
            LIT = texture("lair_vein_lit");
    /** Membranes farther than this are not drawn (blocks). */
    private static final double FAR = 48;
    /** The edge of a gap swells this far out of the sheet either way (texels); the sheet is half this thick either way. */
    private static final float SWELL = 1.6f, HALF = 0.5f;
    /** The sheet itself is flat: its two faces lie this far either side of its middle (texels). */
    private static final float FLAT = 0.03f;
    /**
     * A blow sends a ring out over the sheet from where it landed: this deep (texels) at first, this wide (texels to
     * either side of its crest), running this fast (texels a tick), gone after these ticks.
     */
    private static final float DENT = 1.8f, RING = 3.5f, RING_RUNS = 1.3f, DENT_TICKS = 16;
    /**
     * The sheet is shaded by its own relief as hard pixels are, lit from the top left: this much lighter or darker for
     * each texel a slab stands out over the one below it and (less) the one to its right on the screen.
     */
    private static final float EMBOSS = 0.2f, EMBOSS_ASIDE = 0.6f, GAP_DEPTH = 1.5f;
    /**
     * The edge of a cut is lit by its own light: at the full while it is raw (as the web's beat is), and never less
     * than this once it has dried (a block light level), so that a cut shows in the hollow's dark by its edges.
     */
    private static final int LIP_LIGHT = 7;
    /**
     * The web's strands are never darker than this either (a block light level; the hollow's web keeps a floor too,
     * lower, but it lies on grey rock and these on dark flesh).
     */
    private static final int STRAND_LIGHT = 6;
    /** The strands growing across a cut that weaves itself shut, the brightest flesh, keep this light at least. */
    private static final int KNIT_LIGHT = 9;
    /** What is lit at the full is seen this much farther through the fog (the hollow's own share for its web's light). */
    private static final float LIT_REACH = 1.3f;
    /** A beat's light runs along the web's strands this fast (texels a tick) and is this long (texels). */
    private static final float BEAT_RUNS = 2.2f, BEAT_LONG = 6;
    /** It keeps the player this far off its middle plane (blocks), as its cells' old shape did. */
    private static final double SOLID = 1 / 16.0;
    /**
     * The rock is smeared within this many blocks of its cells ({@link WallSmear#faces}); the smear lies this far off
     * the faces (blocks; more far off, as the hollow's web), under the web's strands and over the rock, as the lair's
     * oil does.
     */
    private static final int SMEAR_REACH = 4;
    private static final float SMEAR_LIFT = 0.0015f, LIFT_DISTANCE = 16;

    /** What a texel of the sheet is of at rest. */
    private static final byte PLAIN = 0, BLOTCH = 1, CREASED = 2, RIM = 3, PALE_RIM = 4, STRAND = 7;

    private static final class Shown {
        final int id;
        final ClientLevel level;
        final BlockPos corner;
        final boolean alongX;
        final int wide, high;
        final long cells, born;
        final Membrane flesh;
        /** Drawn in the test look of slabs a texel square ({@link Membrane#STEPPED}), not as a flat sheet. */
        final boolean stepped;
        /**
         * What each texel is of ({@link #PLAIN}...), how far it stands out of the sheet or is sunk into it at rest
         * (texels), its place along its strand of the web (-1: none); the slabs of this frame and how far each stands
         * out toward the eye.
         */
        final byte[] kind;
        final float[] rise;
        final int[] strandAt;
        final float[] lo, hi, out;
        final int salt;
        /**
         * The smear on the rock round it, worked out at its first drawing ({@link #smear}): {@code x, y, z, side} of
         * each face smeared, and its texels as rectangles of one tone each, {@code tone, u0, v0, u1, v1}; when last
         * tried, if no rock was found (the chunks round not come yet).
         */
        int[] smearFaces;
        int[][] smearRects;
        long smearTried = -1000;

        Shown(TremorMembranePayload p, ClientLevel level) {
            id = p.id();
            this.level = level;
            corner = p.corner();
            alongX = p.alongX();
            wide = p.wide();
            high = p.high();
            cells = p.cells();
            born = p.born();
            stepped = oldLook(p);
            flesh = new Membrane(wide, high, cells, p.seed(), Mth.clamp(p.look() & ~Membrane.STEPPED, 0, Membrane.LOOKS - 1));
            int w = flesh.w, h = flesh.h, n = w * h;
            salt = (int) (p.seed() ^ p.seed() >>> 32);
            kind = new byte[n];
            rise = new float[n];
            strandAt = new int[n];
            lo = new float[n];
            hi = new float[n];
            out = new float[n];
            for (int i = 0; i < n; i++) {
                kind[i] = blotch(i % w / 5f, i / w / 5f, salt + 3) > 0.56f ? BLOTCH : PLAIN;
                strandAt[i] = -1;
                // Round its rim the flesh is thicker where it holds on to the rock: a ragged band, thickest at the
                // rock, paler in patches.
                for (int side = 0; side < 4 && flesh.in(i % w, i / w); side++) {
                    int along = side < 2 ? i / w : i % w, far = flesh.toEdge(i, side);
                    int band = 1 + (int) (2.6f * Membrane.noise(along / 3f, side, salt + 51))
                            + (Membrane.hash(along, side, salt + 52) % 6 == 0 ? 1 : 0);
                    if (far < band) {
                        kind[i] = Membrane.noise(along / 4f, side + 4, salt + 51) > 0.5f ? PALE_RIM : RIM;
                        rise[i] = Math.max(rise[i], 0.35f + 0.3f * (band - far));
                    }
                }
            }
            // Creases run in from the rim, dark and a little sunk: the pull of the sheet on what holds it.
            for (int c = 0, count = 5 + Membrane.hash(1, 53, salt) % 3; c < count; c++) {
                float u = Membrane.rnd(c, 54, salt) * w, v = Membrane.rnd(c, 55, salt) * h;
                switch (Membrane.hash(c, 56, salt) % 4) {
                    case 0 -> u = 0;
                    case 1 -> u = w - 1;
                    case 2 -> v = 0;
                    default -> v = h - 1;
                }
                double way = Math.atan2(h * (0.3 + 0.4 * Membrane.rnd(c, 57, salt)) - v,
                        w * (0.3 + 0.4 * Membrane.rnd(c, 58, salt)) - u);
                int length = 7 + Membrane.hash(c, 59, salt) % 14;
                for (int k = 0; k < length * 2; k++) {
                    double bend = way + (Membrane.noise(k * 0.11f, c, salt + 60) - 0.5) * 1.6;
                    u += (float) Math.cos(bend) * 0.5f;
                    v += (float) Math.sin(bend) * 0.5f;
                    int i = (int) u + (int) v * w;
                    if (u < 0 || v < 0 || u >= w || v >= h || !flesh.in((int) u, (int) v)) {
                        break;
                    }
                    if (kind[i] != RIM && kind[i] != PALE_RIM) {
                        kind[i] = CREASED;
                        rise[i] = -0.22f;
                    }
                }
            }
            // The web: strands of the lighter flesh run in from the rim, bending and forking, as the hollow's web
            // runs over its rock.
            for (int c = 0; c < 7; c++) {
                float u = Membrane.rnd(c, 64, salt) * w, v = Membrane.rnd(c, 65, salt) * h;
                switch ((c + Membrane.hash(2, 66, salt)) % 4) { // from each side of the rim in turn
                    case 0 -> u = 0;
                    case 1 -> v = h - 1;
                    case 2 -> u = w - 1;
                    default -> v = 0;
                }
                double way = Math.atan2(h * (0.25 + 0.5 * Membrane.rnd(c, 67, salt)) - v,
                        w * (0.25 + 0.5 * Membrane.rnd(c, 68, salt)) - u);
                strand(u, v, way, 14 + Membrane.hash(c, 69, salt) % 16, 0, c * 7 + 1, true);
            }
        }

        /**
         * A strand of the web from (u, v) the way of {@code way} (radians), {@code length} texels long, its texels
         * numbered from {@code from} on (a beat's light runs along them in that turn); it forks once.
         */
        private void strand(float u, float v, double way, int length, int from, int row, boolean forks) {
            int w = flesh.w, h = flesh.h, fork = length / 3 + Membrane.hash(row, 70, salt) % Math.max(1, length / 3);
            for (int k = 0; k < length * 2; k++) {
                double bend = way + (Membrane.noise(k * 0.09f, row, salt + 71) - 0.5) * 2.0;
                u += (float) Math.cos(bend) * 0.5f;
                v += (float) Math.sin(bend) * 0.5f;
                if (u < 0 || v < 0 || u >= w || v >= h || !flesh.in((int) u, (int) v)) {
                    return;
                }
                int i = (int) u + (int) v * w;
                if (strandAt[i] < 0) {
                    strandAt[i] = from + k / 2;
                    kind[i] = STRAND;
                    rise[i] = 0.25f;
                }
                if (forks && k == fork * 2) {
                    strand(u, v, bend + (Membrane.hash(row, 72, salt) % 2 == 0 ? 0.9 : -0.9), length * 3 / 5,
                            from + k / 2, row + 3, false);
                }
            }
        }

        boolean same(TremorMembranePayload p) {
            return corner.equals(p.corner()) && alongX == p.alongX() && wide == p.wide() && high == p.high()
                    && cells == p.cells() && born == p.born() && flesh.seed == p.seed()
                    && flesh.look == (p.look() & ~Membrane.STEPPED) && stepped == oldLook(p);
        }

        /** The smear on the rock round it ({@link WallSmear}, on its own cells and seed), once. */
        void smear() {
            int[] mine = new int[3 * Long.bitCount(cells)];
            for (int y = 0, k = 0; y < high; y++) {
                for (int x = 0; x < wide; x++) {
                    if (cell(x, y)) {
                        BlockPos at = alongX ? corner.offset(x, y, 0) : corner.offset(0, y, x);
                        mine[k++] = at.getX();
                        mine[k++] = at.getY();
                        mine[k++] = at.getZ();
                    }
                }
            }
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int[] faces = WallSmear.faces((x, y, z) -> level.getBlockState(pos.set(x, y, z)).isSolidRender(level, pos),
                    mine, SMEAR_REACH);
            byte[] tone = new byte[256], thick = new byte[256];
            float[] from = new float[256];
            int[] rows = new int[16], rects = new int[4 * 256];
            java.util.List<int[]> kept = new java.util.ArrayList<>();
            java.util.List<int[]> keptRects = new java.util.ArrayList<>();
            for (int i = 0; i + 3 < faces.length; i += 4) {
                // Lobes drawn out along the way through it.
                if (!WallSmear.face(faces[i], faces[i + 1], faces[i + 2], faces[i + 3], mine, alongX ? 2 : 0,
                        flesh.seed, tone, thick, from)) {
                    continue;
                }
                int[] out = new int[0];
                for (byte t = WallSmear.DARK; t <= WallSmear.LIGHT; t++) {
                    java.util.Arrays.fill(rows, 0);
                    for (int c = 0; c < 256; c++) {
                        rows[c >> 4] |= tone[c] == t ? 1 << (c & 15) : 0;
                    }
                    int count = SwallowBlots.rects(rows, 0, rects), at = out.length;
                    out = java.util.Arrays.copyOf(out, at + 5 * count);
                    for (int r = 0; r < count; r++) {
                        out[at + 5 * r] = t;
                        System.arraycopy(rects, 4 * r, out, at + 5 * r + 1, 4);
                    }
                }
                kept.add(new int[] {faces[i], faces[i + 1], faces[i + 2], faces[i + 3]});
                keptRects.add(out);
            }
            smearFaces = new int[4 * kept.size()];
            smearRects = new int[kept.size()][];
            for (int i = 0; i < kept.size(); i++) {
                System.arraycopy(kept.get(i), 0, smearFaces, 4 * i, 4);
                smearRects[i] = keptRects.get(i);
            }
        }

        /** Whether cell x along, y up of its section is of it. */
        boolean cell(int x, int y) {
            return x >= 0 && y >= 0 && x < wide && y < high && (cells >>> (x + y * wide) & 1) != 0;
        }

        /** Whether it is torn open enough to go through (game time {@code time}). */
        boolean passable(long time) {
            return flesh.torn() && time - born >= flesh.tornAt() + Membrane.PASSABLE;
        }

        /** Its middle plane, along the way through (blocks). */
        double plane() {
            return (alongX ? corner.getZ() : corner.getX()) + 0.5;
        }

        /** The point {@code along}, {@code up} blocks from its least corner on its middle plane. */
        Vec3 at(double along, double up) {
            return alongX ? new Vec3(corner.getX() + along, corner.getY() + up, plane())
                    : new Vec3(plane(), corner.getY() + up, corner.getZ() + along);
        }

        /** Whether {@code box} reaches over any of its cells, seen along the way through. */
        boolean over(AABB box) {
            double lo = alongX ? box.minX : box.minZ, hi = alongX ? box.maxX : box.maxZ;
            int a = alongX ? corner.getX() : corner.getZ();
            for (int y = Math.max(0, Mth.floor(box.minY) - corner.getY()); y < high && corner.getY() + y < box.maxY; y++) {
                for (int x = Math.max(0, Mth.floor(lo) - a); x < wide && a + x < hi; x++) {
                    if (cell(x, y)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /** Where the crosshair rests on a membrane: which, how far off, and where on it (u, v in texels). */
    private record Aim(Shown shown, double distance, float u, float v) {
    }

    private static final Map<Integer, Shown> SHOWN = new HashMap<>();
    /**
     * The last game time the attack key was up at the end of a tick, and that of the last blow: a click after the key
     * was up is a new blow, the game's clicks while it stays down are not (its own click comes through
     * {@code startAttack}, the same event as its held attack).
     */
    private static long upAt, blowAt = -1;
    /**
     * The hint at the wall, whether a blade struck a membrane since the last tick, the two side edges of the membrane
     * it is at (as high as the eyes of one standing before it), and the last frame's view, where it is placed by.
     */
    private static final SeamHint HINT = new SeamHint();
    private static boolean bladeStruck;
    private static Vec3 hintLeft, hintRight;
    private static final Matrix4f VIEW = new Matrix4f();
    private static Vec3 viewFrom = Vec3.ZERO;

    private MembraneClient() {
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/" + name);
    }

    public static void accept(TremorMembranePayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        Shown shown = SHOWN.get(p.id());
        if (p.gone() || level == null) {
            SHOWN.remove(p.id());
            return;
        }
        if (shown == null || shown.level != level || !shown.same(p)) {
            shown = new Shown(p, level);
            SHOWN.put(p.id(), shown);
        }
        shown.flesh.sync(p.cuts(), p.cutAts(), p.healAts(), p.tornAt(), p.dentU(), p.dentV(), p.dentAt(), p.dentPush());
    }

    /**
     * The membrane not yet open the crosshair rests on within the reach a block has, before whatever the game itself
     * found on that line (a block or an entity farther off, or nothing), or null.
     */
    private static Aim aim(Minecraft mc, float partialTick) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || SHOWN.isEmpty()) {
            return null;
        }
        Vec3 eye = player.getEyePosition(partialTick), look = player.getViewVector(partialTick);
        HitResult hit = mc.hitResult;
        double first = hit == null || hit.getType() == HitResult.Type.MISS ? Double.MAX_VALUE
                : hit.getLocation().distanceTo(eye);
        double reach = Math.min(first, player.blockInteractionRange());
        Aim best = null;
        for (Shown s : SHOWN.values()) {
            if (s.level != mc.level || s.passable(mc.level.getGameTime())) {
                continue;
            }
            float[] at = Membrane.aim(new double[] {s.corner.getX(), s.corner.getY(), s.corner.getZ()}, s.alongX,
                    new double[] {eye.x, eye.y, eye.z}, new double[] {look.x, look.y, look.z});
            if (at == null || !s.cell(Mth.floor(at[0] / Membrane.PIXELS), Mth.floor(at[1] / Membrane.PIXELS))) {
                continue;
            }
            double along = at[0] / Membrane.PIXELS, up = at[1] / Membrane.PIXELS;
            double d = eye.distanceTo(s.alongX ? new Vec3(s.corner.getX() + along, s.corner.getY() + up, s.plane())
                    : new Vec3(s.plane(), s.corner.getY() + up, s.corner.getZ() + along));
            if (d <= reach && (best == null || d < best.distance)) {
                best = new Aim(s, d, at[0], at[1]);
            }
        }
        return best;
    }

    /**
     * The membranes shown in {@code level} as still patches of the hollow's ground ({@code HollowStill}): {x, y, z, r}
     * of each, its middle and half its size and {@code past} more.
     */
    public static List<double[]> patches(ClientLevel level, double past) {
        List<double[]> found = new java.util.ArrayList<>();
        for (Shown s : SHOWN.values()) {
            if (s.level == level) {
                double along = s.wide / 2.0, up = s.high / 2.0;
                found.add(new double[]{s.corner.getX() + (s.alongX ? along : 0.5), s.corner.getY() + up,
                        s.corner.getZ() + (s.alongX ? 0.5 : along), Math.max(along, up) + past});
            }
        }
        return found;
    }

    /** Whether the crosshair rests on a membrane first (the autotest's held attack mines nothing behind it). */
    public static boolean aimed() {
        return aim(Minecraft.getInstance(), 1.0F) != null;
    }

    /** The last beat of the heart (game time); out of the hollow a beat a second stands in. */
    private static long lastBeat(long now) {
        List<Long> beats = HollowPulse.beats();
        return beats.isEmpty() ? now - Math.floorMod(now, 20) : beats.get(beats.size() - 1);
    }

    /** The attack key as it is at the end of each tick (let go, the next click is a new blow); none shown out of a world. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            SHOWN.clear();
            upAt = blowAt = -1;
            return;
        }
        if (!mc.options.keyAttack.isDown()) {
            upAt = mc.level.getGameTime();
        }
        SHOWN.values().removeIf(shown -> shown.level != mc.level);
        // The hint at the wall: by the nearest membrane not yet open, its middle in sight from the eyes.
        LocalPlayer player = mc.player;
        Vec3 eye = player.getEyePosition();
        Shown near = null;
        double distance = Double.POSITIVE_INFINITY;
        for (Shown s : SHOWN.values()) {
            double d = eye.distanceTo(s.at(s.wide / 2.0, s.high / 2.0));
            if (d < distance && !s.flesh.torn() && !player.isSpectator()) {
                near = s;
                distance = d;
            }
        }
        boolean seen = near != null && mc.level.clip(new ClipContext(eye, near.at(near.wide / 2.0, near.high / 2.0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
        if (HINT.tick(TremorConfig.CLIENT.seamHint.get(), distance, seen, bladeStruck)) {
            TremorConfig.CLIENT.seamHint.set(false); // once: never again
            TremorConfig.CLIENT.seamHint.save();
        }
        bladeStruck = false;
        if (near != null) {
            hintLeft = near.at(0, Math.min(near.high, 2) * 0.75);
            hintRight = near.at(near.wide, Math.min(near.high, 2) * 0.75);
        }
        if (tremor.client.lair.HintMock.on()) { // MOCK (hints): the probe call
            mockSeam(near, distance, seen, mc.level.getGameTime(), eye);
        }
    }

    /**
     * MOCK (hints): {@code near} told to the hints' mock: its side edges at the row a cut runs along (the cut's own, or
     * the eyes' height), how far a cut from a side edge has come across and from which, how many full blows cross it.
     */
    private static void mockSeam(Shown near, double distance, boolean seen, long time, Vec3 eye) {
        if (near == null) {
            tremor.client.lair.HintMock.seam(-1, null, null, 0, -1, 0, distance, false);
            return;
        }
        Membrane m = near.flesh;
        float now = time - near.born;
        int lo = Integer.MAX_VALUE, hi = -1, count = 0;
        double rows = 0;
        for (int i : m.cuts()) {
            if (m.healAt(i) > now) {
                lo = Math.min(lo, i % m.w);
                hi = Math.max(hi, i % m.w);
                rows += i / m.w;
                count++;
            }
        }
        Aim aim = count > 0 ? null : aim(Minecraft.getInstance(), 1.0F); // the row a blow would land on: the crosshair's
        double up = count > 0 ? (rows / count + 0.5) / Membrane.PIXELS : aim != null && aim.shown == near
                ? aim.v / Membrane.PIXELS : Mth.clamp(eye.y - near.corner.getY(), 0.4, near.high - 0.4);
        int side = count == 0 ? -1 : lo <= Membrane.EDGE ? 0 : 1;
        double through = count == 0 ? 0 : side == 0 ? (hi + 1.0) / m.w : (m.w - lo) / (double) m.w;
        tremor.client.lair.HintMock.seam(near.id, near.at(0, up), near.at(near.wide, up), Math.min(1, through), side,
                Mth.clamp(near.wide + 1, 2, 4), distance, seen);
    }

    /**
     * A click or a use with the crosshair on a membrane first: nothing behind it is hit, mined or used. A new click is
     * a blow, told to the server with where it landed; the arm swings, and the swing comes back as after any blow.
     */
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.isAttack() || event.isUseItem()) || mc.player == null) {
            return;
        }
        Aim aim = aim(mc, 1.0F);
        if (aim == null) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        LocalPlayer player = mc.player;
        if (event.isAttack() && blowAt < upAt && !player.isSpectator()) {
            blowAt = mc.level.getGameTime();
            PacketDistributor.sendToServer(new TremorCutPayload(aim.shown.id, aim.u, aim.v));
            bladeStruck |= player.getMainHandItem().is(ItemTags.SWORDS) || player.getMainHandItem().is(ItemTags.AXES);
            player.swing(InteractionHand.MAIN_HAND);
            player.resetAttackStrengthTicker();
        }
    }

    /** No outline on a block behind a membrane the crosshair rests on: its flesh is what is there. */
    public static void onHighlight(RenderHighlightEvent.Block event) {
        if (aim(Minecraft.getInstance(), event.getDeltaTracker().getGameTimeDeltaPartialTick(false)) != null) {
            event.setCanceled(true);
        }
    }

    /** The hint in the air under the rest of the HUD: it is of the world. */
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "seam_hint"),
                MembraneClient::renderHint);
    }

    /**
     * The hint at the membrane's edge on the right of the screen, placed by it as the game's own tooltip is by the
     * pointer, and drawn as that one is: the dark box with the purple frame, one line; faded in and out.
     */
    private static void renderHint(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        float alpha = HINT.alpha(delta.getGameTimeDeltaPartialTick(false));
        if (alpha <= 0.02f || hintLeft == null || mc.options.hideGui || tremor.client.lair.HintMock.on()) { // MOCK: its own
            return;
        }
        Vector4f left = onScreen(hintLeft, g), right = onScreen(hintRight, g);
        Vector4f at = left.w <= 0 || right.w > 0 && right.x > left.x ? right : left;
        if (at.w <= 0) {
            return; // behind the eyes
        }
        Component line = Component.translatable("tremor.hint.seam");
        int width = mc.font.width(line), back = fade(0xF0100010, alpha);
        Vector2ic pos = DefaultTooltipPositioner.INSTANCE.positionTooltip(g.guiWidth(), g.guiHeight(), Math.round(at.x),
                Math.round(at.y), width, 8);
        TooltipRenderUtil.renderTooltipBackground(g, pos.x(), pos.y(), width, 8, 0, back, back, fade(0x505000FF, alpha),
                fade(0x5028007F, alpha));
        g.drawString(mc.font, line, pos.x(), pos.y(), fade(0xFFFFFFFF, alpha), true);
    }

    /** Where {@code at} is on the screen in the last frame (GUI pixels; w not above 0: behind the eyes). */
    private static Vector4f onScreen(Vec3 at, GuiGraphics g) {
        Vector4f p = VIEW.transform(new Vector4f((float) (at.x - viewFrom.x), (float) (at.y - viewFrom.y),
                (float) (at.z - viewFrom.z), 1));
        if (p.w > 0) {
            p.x = (p.x / p.w + 1) / 2 * g.guiWidth();
            p.y = (1 - p.y / p.w) / 2 * g.guiHeight();
        }
        return p;
    }

    /** {@code argb} with its alpha times {@code alpha}. */
    private static int fade(int argb, float alpha) {
        return Math.round((argb >>> 24) * alpha) << 24 | argb & 0xFFFFFF;
    }

    /**
     * Each tick, after the player has moved: out of any membrane not yet open that they have come into or through,
     * back to the side they came from, their motion into it gone (it does not give). Nothing of this is the server's.
     */
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player.isSpectator() || player.noPhysics
                || SHOWN.isEmpty()) {
            return;
        }
        for (Shown s : SHOWN.values()) {
            AABB box = player.getBoundingBox();
            if (s.level != player.level() || s.passable(player.level().getGameTime()) || !s.over(box)) {
                continue;
            }
            double plane = s.plane(), half = s.alongX ? box.getZsize() / 2 : box.getXsize() / 2;
            double at = s.alongX ? player.getZ() : player.getX(), was = s.alongX ? player.zo : player.xo;
            boolean before = was < plane || was == plane && at < plane;
            if (before ? at + half <= plane - SOLID : at - half >= plane + SOLID) {
                continue; // clear of it, on its own side
            }
            double to = before ? plane - SOLID - half : plane + SOLID + half;
            player.setPos(s.alongX ? player.getX() : to, player.getY(), s.alongX ? to : player.getZ());
            Vec3 v = player.getDeltaMovement();
            double into = s.alongX ? v.z : v.x;
            if (before ? into > 0 : into < 0) {
                player.setDeltaMovement(s.alongX ? v.x : 0, v.y, s.alongX ? 0 : v.z);
            }
        }
    }

    // ---- drawing ----

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || level == null) {
            return;
        }
        VIEW.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        viewFrom = event.getCamera().getPosition();
        if (SHOWN.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        double time = level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the lair's web is).
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        Pen pen = new Pen(buffers.getBuffer(RenderType.solid()), event.getModelViewMatrix(), cam, level,
                new TextureAtlasSprite[] {atlas.getSprite(FLESH), atlas.getSprite(DARK), atlas.getSprite(CREASE),
                        atlas.getSprite(DIM), atlas.getSprite(RAW), atlas.getSprite(LIT)});
        // The smear on the rock round each, whether or not the membrane itself is in sight, with the depth bias the
        // hollow's web takes over the copies of its heaving blocks (their own polygon offset).
        for (Shown shown : SHOWN.values()) {
            if (shown.level == level && cam.distanceToSqr(Vec3.atCenterOf(shown.corner)) < FAR * FAR) {
                pen.smear(shown);
            }
        }
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        pen.out = buffers.getBuffer(RenderType.solid());
        for (Shown shown : SHOWN.values()) {
            if (shown.level == level && cam.distanceToSqr(Vec3.atCenterOf(shown.corner)) < FAR * FAR) {
                pen.draw(shown, time, false);
            }
        }
        buffers.endBatch(RenderType.solid());
        // What is lit by its own light (the raw edge of a cut, a beat's light) shows through the fog a little farther
        // than the rest, as the light of the hollow's web does.
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(fogStart * LIT_REACH);
        RenderSystem.setShaderFogEnd(fogEnd * LIT_REACH);
        pen.out = buffers.getBuffer(RenderType.solid());
        for (Shown shown : SHOWN.values()) {
            if (shown.level == level && cam.distanceToSqr(Vec3.atCenterOf(shown.corner)) < FAR * FAR) {
                pen.draw(shown, time, true);
            }
        }
        buffers.endBatch(RenderType.solid());
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    /** Smooth noise over the sheet, 0..1: the blotches of the darker flesh. */
    private static float blotch(float x, float y, int seed) {
        int a = Mth.floor(x), b = Mth.floor(y);
        float fx = x - a, fy = y - b, ex = fx * fx * (3 - 2 * fx), ey = fy * fy * (3 - 2 * fy);
        return Mth.lerp(ey, Mth.lerp(ex, Membrane.rnd(a, b, seed), Membrane.rnd(a + 1, b, seed)),
                Mth.lerp(ex, Membrane.rnd(a, b + 1, seed), Membrane.rnd(a + 1, b + 1, seed)));
    }

    /** Draws one membrane at a time, texel by texel. */
    private static final class Pen {
        private static final int BASE = 0, DARKER = 1, DARKEST = 2, DIMMER = 3, RAWER = 4, LIGHTEST = 5;
        VertexConsumer out;
        final Matrix4f m;
        final Vec3 cam;
        final ClientLevel level;
        final TextureAtlasSprite[] sprites;
        Shown s;
        /** The shade of each side of a slab: toward +through, -through, +along, -along, up, down. */
        final float[] shade = new float[6];

        Pen(VertexConsumer out, Matrix4f m, Vec3 cam, ClientLevel level, TextureAtlasSprite[] sprites) {
            this.out = out;
            this.m = m;
            this.cam = cam;
            this.level = level;
            this.sprites = sprites;
        }

        /**
         * The smear on the rock round {@code shown}: each rectangle of a tone flat on its face, a little off it, in the
         * texture's own pixels there, at the light of the air before the face and its shade (no light of its own:
         * lit, it drowned the membrane's lit strands and edges). Where the hollow's walls heave, on the copy of the
         * block, moved and grown about its middle as the copy is (as the web is drawn): never left inside it (the
         * owner, 2026-11-27: «когда стены вздуваются, то плоть на них не рендерится»).
         */
        void smear(Shown shown) {
            if (shown.smearFaces == null || shown.smearFaces.length == 0) {
                long time = level.getGameTime();
                if (time - shown.smearTried < 40) {
                    return;
                }
                shown.smearTried = time;
                shown.smear();
            }
            int[] faces = shown.smearFaces;
            for (int i = 0; i < shown.smearRects.length; i++) {
                int x = faces[4 * i], y = faces[4 * i + 1], z = faces[4 * i + 2], side = faces[4 * i + 3];
                Direction d = Direction.from3DDataValue(side);
                int light = LevelRenderer.getLightColor(level, new BlockPos(x, y, z).relative(d));
                int grey = Math.min(255, Math.round(255 * level.getShade(d, true)));
                int colour = 0xFF000000 | grey << 16 | grey << 8 | grey;
                int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
                double far = Math.sqrt(cam.distanceToSqr(x + 0.5, y + 0.5, z + 0.5));
                float lift = SMEAR_LIFT * Math.max(1f, (float) far / LIFT_DISTANCE), grown = 1;
                DeformationRenderer.Copy main = DeformationRenderer.copy(x, y, z);
                java.util.List<DeformationRenderer.Copy> copies = new java.util.ArrayList<>(2);
                copies.add(main); // null: on the block itself
                if (main != null) {
                    copies.addAll(DeformationRenderer.seams(x, y, z)); // and on its seam's copies, as on its own
                }
                for (DeformationRenderer.Copy copy : copies) {
                    double mx = x + 0.5, my = y + 0.5, mz = z + 0.5;
                    float[] proud = null; // how far the copy stands out past the blocks beside it
                    grown = 1;
                    if (copy != null) {
                        mx += copy.dx();
                        my += copy.dy();
                        mz += copy.dz();
                        grown = 1 + 2 * copy.grow();
                        proud = copy == main ? DeformationRenderer.proud(x, y, z, side, copy) : null;
                    }
                    double bx = mx + (o[0] - 0.5) * grown + d.getStepX() * lift;
                    double by = my + (o[1] - 0.5) * grown + d.getStepY() * lift;
                    double bz = mz + (o[2] - 0.5) * grown + d.getStepZ() * lift;
                    int[] rects = shown.smearRects[i];
                    for (int r = 0; r + 4 < rects.length; r += 5) {
                        int tone = rects[r];
                        TextureAtlasSprite tex = sprites[tone == WallSmear.DARK ? DARKER : tone == WallSmear.LIGHT ? DIMMER : BASE];
                        float u0 = rects[r + 1] / 16f, v0 = rects[r + 2] / 16f, u1 = rects[r + 3] / 16f, v1 = rects[r + 4] / 16f;
                        float su0 = tex.getU(u0), su1 = tex.getU(u1), sv0 = tex.getV(1 - v0), sv1 = tex.getV(1 - v1);
                        flat(bx, by, bz, a, b, u0 * grown, v0 * grown, su0, sv0, colour, light, d);
                        flat(bx, by, bz, a, b, u1 * grown, v0 * grown, su1, sv0, colour, light, d);
                        flat(bx, by, bz, a, b, u1 * grown, v1 * grown, su1, sv1, colour, light, d);
                        flat(bx, by, bz, a, b, u0 * grown, v1 * grown, su0, sv1, colour, light, d);
                        for (int e = 0; proud != null && e < 4; e++) {
                            // Down the side of its copy standing out past the block beside it: the edge's texels down it.
                            boolean on = e == 0 ? rects[r + 1] == 0 : e == 1 ? rects[r + 3] == 16 : e == 2 ? rects[r + 2] == 0
                                    : rects[r + 4] == 16;
                            if (!on || proud[e] < 0.002f) {
                                continue;
                            }
                            DeformationRenderer.skirt(side, e, e < 2 ? v0 : u0, e < 2 ? v1 : u1, proud[e], grown, lift, SKIRT,
                                    SKIRT_UV);
                            int[] axis = e < 2 ? a : b;
                            int sign = e % 2 == 0 ? -1 : 1;
                            for (int k = 0; k < 8; k++) {
                                out.addVertex(m, (float) (x + copy.dx() + SKIRT[3 * k] - cam.x),
                                                (float) (y + copy.dy() + SKIRT[3 * k + 1] - cam.y),
                                                (float) (z + copy.dz() + SKIRT[3 * k + 2] - cam.z))
                                        .setColor(colour).setUv(tex.getU(SKIRT_UV[2 * k]), tex.getV(1 - SKIRT_UV[2 * k + 1]))
                                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                                        .setNormal(sign * axis[0], sign * axis[1], sign * axis[2]);
                            }
                        }
                    }
                }
            }
        }

        private final float[] SKIRT = new float[24], SKIRT_UV = new float[16];

        /** A corner of a rectangle of the smear: (u, v) blocks along a face's axes from its corner. */
        void flat(double bx, double by, double bz, int[] a, int[] b, float u, float v, float su, float sv, int colour,
                  int light, Direction d) {
            out.addVertex(m, (float) (bx + a[0] * u + b[0] * v - cam.x), (float) (by + a[1] * u + b[1] * v - cam.y),
                            (float) (bz + a[2] * u + b[2] * v - cam.z))
                    .setColor(colour).setUv(su, sv).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(d.getStepX(), d.getStepY(), d.getStepZ());
        }

        /** The slabs of {@code shown} that are lit by their own light at the full ({@code own}), or the others. */
        void draw(Shown shown, double time, boolean own) {
            s = shown;
            Membrane flesh = s.flesh;
            int w = flesh.w, h = flesh.h, n = w * h;
            float now = (float) (time - s.born);
            Membrane.Field f = flesh.field(now);
            shade[0] = level.getShade(s.alongX ? Direction.SOUTH : Direction.EAST, true);
            shade[1] = level.getShade(s.alongX ? Direction.NORTH : Direction.WEST, true);
            shade[2] = level.getShade(s.alongX ? Direction.EAST : Direction.SOUTH, true);
            shade[3] = level.getShade(s.alongX ? Direction.WEST : Direction.NORTH, true);
            shade[4] = level.getShade(Direction.UP, true);
            shade[5] = level.getShade(Direction.DOWN, true);
            int[] light = new int[s.wide * s.high];
            for (int y = 0; y < s.high; y++) {
                for (int x = 0; x < s.wide; x++) {
                    light[x + y * s.wide] = LevelRenderer.getLightColor(level,
                            s.alongX ? s.corner.offset(x, y, 0) : s.corner.offset(0, y, x));
                }
            }
            // The side of the sheet the eye is on, and which way along it is the right of the screen.
            boolean before = s.alongX ? cam.z > s.corner.getZ() + 0.5 : cam.x > s.corner.getX() + 0.5;
            int right = s.alongX == before ? 1 : -1;
            // The ring of the last blow: out from where it landed, away from the one who struck, dying as it runs.
            float dentAge = now - flesh.dentAt(), dent = 0;
            if (dentAge >= 0 && dentAge < DENT_TICKS) {
                dent = DENT * flesh.dentPush() * (1 - dentAge / DENT_TICKS) * (1 - dentAge / DENT_TICKS)
                        * Math.min(1, dentAge / 1.5f);
            }
            for (int i = 0; i < n; i++) {
                if (f.open[i]) {
                    s.lo[i] = s.hi[i] = Float.NaN;
                    s.out[i] = -GAP_DEPTH;
                    continue;
                }
                float lip = f.lip[i], push = 0;
                // The thickness of the flesh there, given up as it swells into the edge of a gap; a strand grown
                // across a gap is thin, and thickens as the gap closes.
                float half = f.knit[i] > 0 ? 0.2f + 0.3f * f.knit[i]
                        : Math.max(0.25f, HALF + s.rise[i] * (1 - lip)) + SWELL * lip * lip * (3 - 2 * lip);
                if (dent != 0) {
                    float r = (float) Math.hypot(i % w + 0.5f - flesh.dentU(), i / w + 0.5f - flesh.dentV());
                    push = dent * Math.max(0, 1 - Math.abs(r - RING_RUNS * dentAge) / RING);
                }
                if (s.stepped) {
                    // The test look of before it was made flat (commit 25690848): a slab a texel square, as thick as
                    // the flesh is there, its swelling and the ring of a blow standing out of it.
                    s.lo[i] = push - half;
                    s.hi[i] = push + half;
                    s.out[i] = before ? s.hi[i] : -s.lo[i];
                    continue;
                }
                // A flat sheet (the owner's look rule, 2026-11-28: no little cubes; pixels flat): its swelling and the
                // ring of a blow are only painted on it, as the shade of a relief it no longer has.
                s.lo[i] = -FLAT;
                s.hi[i] = FLAT;
                s.out[i] = before ? push + half : half - push;
            }
            // Where the light of this beat is along the web's strands.
            double beat = (time - lastBeat((long) Math.floor(time))) * BEAT_RUNS;
            float ring = dentAge >= 0 && dentAge < DENT_TICKS ? 1 - dentAge / DENT_TICKS : 0;
            for (int i = 0; i < n; i++) {
                if (f.open[i]) {
                    continue;
                }
                int u = i % w, v = i / w;
                int sprite = switch (s.kind[i]) {
                    case BLOTCH, RIM -> DARKER;
                    case CREASED -> DARKEST;
                    case STRAND, PALE_RIM -> DIMMER;
                    default -> BASE;
                };
                int glow = 0;
                float tone = 1;
                if (f.scar[i] > 0) {
                    sprite = DIMMER;
                    tone = 0.6f + 0.4f * f.scar[i];
                }
                // The web's strands: each beat's light runs in along them from the rim.
                if (s.strandAt[i] >= 0) {
                    double lit = beat - s.strandAt[i];
                    if (lit >= 0 && lit < BEAT_LONG) {
                        sprite = lit < BEAT_LONG / 3 ? LIGHTEST : RAWER;
                        glow = Math.max(STRAND_LIGHT, (int) (15 * (1 - lit / BEAT_LONG)));
                    } else {
                        glow = STRAND_LIGHT;
                    }
                }
                // The ring of the blow: a flush of the lighter flesh running out with it, ragged.
                if (ring > 0 && sprite <= DARKEST) {
                    float off = Math.abs((float) Math.hypot(u + 0.5f - flesh.dentU(), v + 0.5f - flesh.dentV())
                            + (Membrane.rnd(u, v, s.salt + 81) - 0.5f) * 1.8f - RING_RUNS * dentAge);
                    sprite = off < 1.1f && ring > 0.4f ? RAWER : off < 2.6f ? DIMMER : sprite;
                }
                // The edge of a gap: the lit colours of the flesh, right at the gap the brightest, at their own full
                // light while it is raw and never dark after. A strand grown across it: the web's lighter flesh.
                boolean lip = f.lip[i] > 0.3f && f.knit[i] <= 0;
                if (f.knit[i] > 0) { // bright as it grows, dimming into the scar it leaves
                    sprite = f.knit[i] < 0.6f ? LIGHTEST : f.knit[i] < 0.85f ? RAWER : DIMMER;
                    glow = Math.max(glow, f.knit[i] < 0.85f ? KNIT_LIGHT : STRAND_LIGHT);
                } else if (f.lip[i] > 0.75f) {
                    sprite = f.raw[i] > 0.5f ? LIGHTEST : RAWER;
                    glow = Math.max(glow, Math.max(LIP_LIGHT, Math.round(15 * f.raw[i])));
                } else if (lip) {
                    sprite = f.raw[i] > 0.5f ? RAWER : DIMMER;
                    glow = Math.max(glow, Math.round(12 * f.raw[i]));
                } else if (f.lip[i] > 0.08f && sprite <= DARKEST) {
                    sprite = DIMMER;
                    tone = 0.8f;
                }
                // The shade of its own relief: lighter where it faces up and to the left of the screen, darker where
                // down and right; a gap next to it counts as a hollow. The edge of a gap keeps nearly all its colour.
                float here = s.out[i];
                float below = v > 0 && flesh.in(u, v - 1) ? s.out[i - w] : here;
                float above = v < h - 1 && flesh.in(u, v + 1) ? s.out[i + w] : here;
                float toRight = flesh.in(u + right, v) ? s.out[i + right] : here;
                float toLeft = flesh.in(u - right, v) ? s.out[i - right] : here;
                float relief = EMBOSS * (below - above + EMBOSS_ASIDE * (toRight - toLeft));
                tone *= lip ? Mth.clamp(1 + relief / 2, 0.85f, 1.2f) : Mth.clamp(1 + relief, 0.5f, 1.5f);
                int packed = light[u / Membrane.PIXELS + v / Membrane.PIXELS * s.wide];
                if (glow >= 15) {
                    packed = LightTexture.FULL_BRIGHT;
                } else if (glow > LightTexture.block(packed)) {
                    packed = LightTexture.pack(glow, LightTexture.sky(packed));
                }
                if (packed == LightTexture.FULL_BRIGHT == own) {
                    slab(i, u, v, w, h, sprite, tone, packed);
                }
            }
        }

        /** Texel (u, v) of the sheet: its two faces. */
        void slab(int i, int u, int v, int w, int h, int sprite, float tone, int light) {
            // The texel of the texture of the flesh for this texel of the sheet, each cell turned its own way.
            int turn = Membrane.hash(u / Membrane.PIXELS, v / Membrane.PIXELS, (int) s.flesh.seed);
            int tu = u % Membrane.PIXELS, tv = v % Membrane.PIXELS;
            tu = (turn & 1) != 0 ? 15 - tu : tu;
            tv = (turn & 2) != 0 ? 15 - tv : tv;
            if ((turn & 4) != 0) {
                int keep = tu;
                tu = tv;
                tv = keep;
            }
            TextureAtlasSprite tex = sprites[sprite];
            float su = tex.getU((tu + 0.5f) / 16), sv = tex.getV(1 - (tv + 0.5f) / 16);
            float lo = s.lo[i], hi = s.hi[i];
            // toward +through and -through
            quad(u, v, hi, u + 1, v, hi, u + 1, v + 1, hi, u, v + 1, hi, 0, su, sv, tone, light);
            quad(u, v, lo, u, v + 1, lo, u + 1, v + 1, lo, u + 1, v, lo, 1, su, sv, tone, light);
            for (int side = 2; side < 6 && s.stepped; side++) {
                int nu = side == 2 ? u + 1 : side == 3 ? u - 1 : u, nv = side == 4 ? v + 1 : side == 5 ? v - 1 : v;
                if (nu < 0 || nv < 0 || nu >= w || nv >= h || Float.isNaN(s.lo[nu + nv * w])) {
                    side(side, u, v, lo, hi, su, sv, tone, light); // nothing next to it: all of this side
                    continue;
                }
                // What of this side stands clear of the slab next to it: below its lower face, above its upper one.
                float nlo = s.lo[nu + nv * w], nhi = s.hi[nu + nv * w];
                if (nlo - lo > 0.02f) {
                    side(side, u, v, lo, Math.min(hi, nlo), su, sv, tone, light);
                }
                if (hi - nhi > 0.02f) {
                    side(side, u, v, Math.max(lo, nhi), hi, su, sv, tone, light);
                }
            }
        }

        /** One side of the test look's slab of texel (u, v) from {@code a} to {@code b} through: 2 +along, 3 -along, 4 up, 5 down. */
        void side(int side, int u, int v, float a, float b, float su, float sv, float tone, int light) {
            switch (side) {
                case 2 -> quad(u + 1, v, a, u + 1, v + 1, a, u + 1, v + 1, b, u + 1, v, b, 2, su, sv, tone, light);
                case 3 -> quad(u, v, a, u, v, b, u, v + 1, b, u, v + 1, a, 3, su, sv, tone, light);
                case 4 -> quad(u, v + 1, a, u, v + 1, b, u + 1, v + 1, b, u + 1, v + 1, a, 4, su, sv, tone, light);
                default -> quad(u, v, a, u + 1, v, a, u + 1, v, b, u, v, b, 5, su, sv, tone, light);
            }
        }

        /**
         * A face of one colour, its corners (along, up, through; texels) counter-clockwise seen from outside where
         * the sheet runs along x; where it runs along z that frame is mirrored, and they are given the other way round.
         */
        void quad(float u0, float v0, float n0, float u1, float v1, float n1, float u2, float v2, float n2, float u3,
                  float v3, float n3, int face, float su, float sv, float tone, int light) {
            int grey = Math.min(255, Math.round(255 * shade[face] * tone));
            int colour = 0xFF000000 | grey << 16 | grey << 8 | grey;
            float nx = face == 0 ? 1 : face == 1 ? -1 : 0, ny = face == 4 ? 1 : face == 5 ? -1 : 0,
                    nz = face == 2 ? 1 : face == 3 ? -1 : 0; // through, up, along
            if (s.alongX) {
                vertex(u0, v0, n0, colour, su, sv, light, nz, ny, nx);
                vertex(u1, v1, n1, colour, su, sv, light, nz, ny, nx);
                vertex(u2, v2, n2, colour, su, sv, light, nz, ny, nx);
                vertex(u3, v3, n3, colour, su, sv, light, nz, ny, nx);
            } else {
                vertex(u3, v3, n3, colour, su, sv, light, nx, ny, nz);
                vertex(u2, v2, n2, colour, su, sv, light, nx, ny, nz);
                vertex(u1, v1, n1, colour, su, sv, light, nx, ny, nz);
                vertex(u0, v0, n0, colour, su, sv, light, nx, ny, nz);
            }
        }

        void vertex(float u, float v, float through, int colour, float su, float sv, int light, float nx, float ny,
                    float nz) {
            double along = u / Membrane.PIXELS, across = 0.5 + through / Membrane.PIXELS;
            double x = s.corner.getX() + (s.alongX ? along : across), z = s.corner.getZ() + (s.alongX ? across : along);
            out.addVertex(m, (float) (x - cam.x), (float) (s.corner.getY() + v / Membrane.PIXELS - cam.y),
                            (float) (z - cam.z))
                    .setColor(colour).setUv(su, sv).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(nx, ny, nz);
        }
    }

    /**
     * Whether {@code p} is drawn in the older look of slabs a texel square ({@link Membrane#STEPPED}): as the server
     * says, or always with the cubic seam on, as it is by default (the owner, 2026-11-29).
     */
    static boolean oldLook(TremorMembranePayload p) {
        return (p.look() & Membrane.STEPPED) != 0 || tremor.config.TremorConfig.CLIENT.seamCubic.get();
    }
}
