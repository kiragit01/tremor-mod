package tremor.client.hollow.cut;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.client.hollow.HollowPulse;
import tremor.client.render.DeformationRenderer;
import tremor.hollow.cut.Membrane;
import tremor.network.TremorCutPayload;
import tremor.network.TremorMembranePayload;

/**
 * MOCK (with {@code tremor.hollow.cut.Membranes}): the membranes of flesh this client was told of, drawn, and what its
 * player does at them told to the server. A membrane is drawn texel by texel on the world's texel grid, each texel a
 * small slab of the lair's flesh in its own texture's colours (the darker flesh in blotches), a texel thick, across the
 * middle of its cells; where it is cut there is nothing, and the tunnel beyond shows through. The edge of a gap swells
 * out of the sheet both ways as it parts and shows the flesh's lit colours while it is raw (lit a while by its own
 * light, as the web's beat is), dimming as it dries; a healed cut leaves a scar that fades. A blow dents the sheet
 * away from the one who struck and it wobbles back. The vein to cut along ({@link Membrane.Way#VEIN}) is a line of
 * lighter flesh, a light running along it from the cut's end at each beat of the heart, the texel to put the blade to
 * lit.
 * <p>
 * Attack on a membrane is this class's alone (the game mines nothing there, and no outline is drawn on its cells): the
 * blow and each tick of attack held are told to the server with where the crosshair meets the membrane's plane, the
 * arm swinging as it does mining. While a blade is led along a vein each beat of the heart kicks the aim a little, and
 * a slip jolts the view: both on this client only, the server moves nothing. Render thread.
 */
public final class MembraneClient {
    private static final ResourceLocation FLESH = texture("lair_grip"), DARK = texture("lair_vein"),
            CREASE = texture("lair_grip_burst"), DIM = texture("lair_vein_dim"), RAW = texture("lair_grip_marked"),
            LIT = texture("lair_vein_lit");
    /** Membranes farther than this are not drawn (blocks). */
    private static final double FAR = 48;
    /** The edge of a gap swells this far out of the sheet either way (texels); the sheet is half this thick either way. */
    private static final float SWELL = 1.6f, HALF = 0.5f;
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
    /** The raw edge of a cut is lit by its own light, at most this much (a block light level). */
    private static final int RAW_LIGHT = 13;
    /** A beat's light runs along the vein this fast (texels a tick) and is this long (texels). */
    private static final float BEAT_RUNS = 2.2f, BEAT_LONG = 6;
    /** The beat kicks the aim of one leading a blade along a vein by up to this much on each axis (degrees). */
    private static final float KICK = 2.2f;
    /** A slip jolts the view this much (degrees) for this long (ticks). */
    private static final float JOLT = 2.6f, JOLT_TICKS = 9;
    /** The crosshair may be this far off the membrane's edge while a held blade still counts as on it (texels). */
    private static final float OFF_EDGE = 10;

    /** What a texel of the sheet is of at rest. */
    private static final byte PLAIN = 0, BLOTCH = 1, CREASED = 2, RIM = 3, SHEATH = 4, VEIN = 5;

    private static final class Shown {
        final int id;
        final ClientLevel level;
        final BlockPos corner;
        final boolean alongX;
        final int wide, high;
        final long cells, born;
        final Membrane flesh;
        /**
         * What each texel is of ({@link #PLAIN}...), how far it stands out of the sheet or is sunk into it at rest
         * (texels), its place in the vein (-1: not of it); the slabs of this frame and how far each stands out toward
         * the eye.
         */
        final byte[] kind;
        final float[] rise;
        final int[] veinAt;
        final float[] lo, hi, out;
        float slipSeen;

        Shown(TremorMembranePayload p, ClientLevel level) {
            id = p.id();
            this.level = level;
            corner = p.corner();
            alongX = p.alongX();
            wide = p.wide();
            high = p.high();
            cells = p.cells();
            born = p.born();
            flesh = new Membrane(wide, high, cells, p.seed(), Membrane.Way.values()[Mth.clamp(p.way(), 0, 2)], p.look());
            int w = flesh.w, h = flesh.h, n = w * h, salt = (int) (p.seed() ^ p.seed() >>> 32);
            kind = new byte[n];
            rise = new float[n];
            veinAt = new int[n];
            lo = new float[n];
            hi = new float[n];
            out = new float[n];
            for (int i = 0; i < n; i++) {
                kind[i] = blotch(i % w / 5f, i / w / 5f, salt + 3) > 0.56f ? BLOTCH : PLAIN;
                veinAt[i] = -1;
                // Round its rim the flesh is thicker where it holds on to the rock, a ragged band, thickest at the rock.
                for (int side = 0; side < 4 && flesh.in(i % w, i / w); side++) {
                    int along = side < 2 ? i / w : i % w, far = flesh.toEdge(i, side);
                    int band = 1 + (int) (2.6f * Membrane.noise(along / 3f, side, salt + 51))
                            + (Membrane.hash(along, side, salt + 52) % 6 == 0 ? 1 : 0);
                    if (far < band) {
                        kind[i] = RIM;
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
                    if (kind[i] != RIM) {
                        kind[i] = CREASED;
                        rise[i] = -0.22f;
                    }
                }
            }
            // The vein: a ridge of lighter flesh, a dimmer sheath along one side of it here and there.
            int[] vein = flesh.veinTexels();
            for (int k = 0; k < vein.length; k++) {
                int beside = vein[k] + (Membrane.hash(k / 3, 61, salt) % 2 == 0 ? 1 : -w);
                if (Membrane.hash(k, 62, salt) % 3 != 0 && beside >= 0 && beside % w != 0
                        && flesh.in(beside % w, beside / w)) {
                    kind[beside] = SHEATH;
                    rise[beside] = 0.15f;
                }
            }
            for (int k = 0; k < vein.length; k++) {
                veinAt[vein[k]] = k;
                kind[vein[k]] = VEIN;
                rise[vein[k]] = 0.45f;
            }
            slipSeen = p.slipAt();
        }

        boolean same(TremorMembranePayload p) {
            return corner.equals(p.corner()) && alongX == p.alongX() && wide == p.wide() && high == p.high()
                    && cells == p.cells() && born == p.born() && flesh.seed == p.seed() && flesh.look == p.look()
                    && flesh.way.ordinal() == p.way();
        }

        boolean cell(BlockPos pos) {
            int x = alongX ? pos.getX() - corner.getX() : pos.getZ() - corner.getZ(), y = pos.getY() - corner.getY();
            return (alongX ? pos.getZ() == corner.getZ() : pos.getX() == corner.getX()) && x >= 0 && y >= 0
                    && x < wide && y < high && (cells >>> (x + y * wide) & 1) != 0;
        }

        /** Where the player's look meets its plane (u, v in texels), or null. */
        float[] aim(LocalPlayer player) {
            Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
            return Membrane.aim(new double[] {corner.getX(), corner.getY(), corner.getZ()}, alongX,
                    new double[] {eye.x, eye.y, eye.z}, new double[] {look.x, look.y, look.z});
        }
    }

    private static final Map<Integer, Shown> SHOWN = new HashMap<>();
    /** The membrane attack is held on; whether attack was down a tick ago; the beat that last kicked; the last jolt. */
    private static Shown held;
    private static boolean wasDown;
    private static long lastKick;
    private static double joltAt = -1000;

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
        shown.flesh.sync(p.cuts(), p.cutAts(), p.healAts(), p.tornAt(), p.head(), p.fromEnd(), p.slipAt(),
                p.stuckUntil(), p.dentU(), p.dentV(), p.dentAt(), p.dentPush());
        if (p.slipAt() != shown.slipSeen) {
            shown.slipSeen = p.slipAt();
            if (shown == held) {
                joltAt = level.getGameTime(); // the blade stuck in this player's hand
            }
        }
    }

    private static boolean blade(LocalPlayer player) {
        ItemStack stack = player.getMainHandItem();
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES);
    }

    /** The membrane the crosshair rests on, within the reach a block has, or null. */
    private static Shown aimed(Minecraft mc) {
        if (mc.level != null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && mc.level.getBlockState(hit.getBlockPos()).is(TremorBlocks.MEMBRANE.get())) {
            for (Shown shown : SHOWN.values()) {
                if (shown.level == mc.level && shown.cell(hit.getBlockPos())) {
                    return shown;
                }
            }
        }
        return null;
    }

    /** The last beat of the heart (game time); out of the hollow a beat a second stands in. */
    private static long lastBeat(long now) {
        List<Long> beats = HollowPulse.beats();
        return beats.isEmpty() ? now - Math.floorMod(now, 20) : beats.get(beats.size() - 1);
    }

    /** Attack on a membrane: the blow, then each tick it is held, told to the server; the beat's kick of the aim. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            SHOWN.clear();
            held = null;
            wasDown = false;
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        SHOWN.values().removeIf(shown -> shown.level != mc.level);
        boolean down = mc.options.keyAttack.isDown() && mc.screen == null && !player.isSpectator();
        if (down && held == null) {
            Shown aimed = aimed(mc);
            float[] at = aimed == null ? null : aimed.aim(player);
            if (at != null) {
                held = aimed;
                if (!wasDown) {
                    PacketDistributor.sendToServer(new TremorCutPayload(held.id, TremorCutPayload.BLOW, at[0], at[1]));
                    player.swing(InteractionHand.MAIN_HAND);
                }
            }
        }
        wasDown = down;
        if (held == null) {
            return;
        }
        float[] at = down && SHOWN.get(held.id) == held ? held.aim(player) : null;
        if (at == null || at[0] < -OFF_EDGE || at[1] < -OFF_EDGE || at[0] > held.flesh.w + OFF_EDGE
                || at[1] > held.flesh.h + OFF_EDGE) {
            PacketDistributor.sendToServer(new TremorCutPayload(held.id, TremorCutPayload.LET_GO, 0, 0));
            held = null;
            return;
        }
        if (!blade(player) || held.flesh.way == Membrane.Way.HACK || held.flesh.torn()) {
            return; // a blow was all
        }
        PacketDistributor.sendToServer(new TremorCutPayload(held.id, TremorCutPayload.HELD, at[0], at[1]));
        player.swing(InteractionHand.MAIN_HAND);
        long now = mc.level.getGameTime(), beat = lastBeat(now);
        if (held.flesh.way == Membrane.Way.VEIN && held.flesh.head() >= 0 && beat > lastKick && now - beat <= 1) {
            lastKick = beat;
            player.setYRot(player.getYRot() + (player.getRandom().nextFloat() * 2 - 1) * KICK);
            player.setXRot(Mth.clamp(player.getXRot() + (player.getRandom().nextFloat() * 2 - 1) * KICK, -90, 90));
        }
    }

    /** The game itself does nothing with attack on a membrane's cell (no mining of it, no swing of its own). */
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack() && aimed(Minecraft.getInstance()) != null) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** No outline on a membrane's cells: its flesh is what is there. */
    public static void onHighlight(RenderHighlightEvent.Block event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getBlockState(event.getTarget().getBlockPos()).is(TremorBlocks.MEMBRANE.get())) {
            event.setCanceled(true);
        }
    }

    /** A slip jolts the view, dying away: on this client only, added to wherever the player looks. */
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) {
            return;
        }
        double since = mc.level.getGameTime() + event.getPartialTick() - joltAt;
        if (since < 0 || since >= JOLT_TICKS) {
            return;
        }
        double left = 1 - since / JOLT_TICKS, a = JOLT * left * left * mc.options.screenEffectScale().get();
        event.setYaw(event.getYaw() + (float) (a * Math.sin(since * 2.9)));
        event.setPitch(event.getPitch() + (float) (a * 0.6 * Math.sin(since * 3.7 + 1)));
        event.setRoll(event.getRoll() + (float) (a * 0.8 * Math.sin(since * 2.3 + 2)));
    }

    // ---- drawing ----

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || level == null || SHOWN.isEmpty()) {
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
        for (Shown shown : SHOWN.values()) {
            if (shown.level == level && cam.distanceToSqr(Vec3.atCenterOf(shown.corner)) < FAR * FAR) {
                pen.draw(shown, time);
            }
        }
        buffers.endBatch(RenderType.solid());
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
        final VertexConsumer out;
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

        void draw(Shown shown, double time) {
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
                // The thickness of the flesh there, given up as it swells into the edge of a gap.
                float half = Math.max(0.25f, HALF + s.rise[i] * (1 - lip)) + SWELL * lip * lip * (3 - 2 * lip);
                if (dent != 0) {
                    float r = (float) Math.hypot(i % w + 0.5f - flesh.dentU(), i / w + 0.5f - flesh.dentV());
                    push = dent * Math.max(0, 1 - Math.abs(r - RING_RUNS * dentAge) / RING);
                }
                s.lo[i] = push - half;
                s.hi[i] = push + half;
                s.out[i] = before ? s.hi[i] : -s.lo[i];
            }
            // The vein: where its cut has come to, and where the light of this beat is on it.
            int[] vein = flesh.veinTexels();
            int cut = flesh.head() < 0 ? -1 : (int) Math.ceil(flesh.head());
            double beat = (time - lastBeat((long) Math.floor(time))) * BEAT_RUNS;
            for (int i = 0; i < n; i++) {
                if (f.open[i]) {
                    continue;
                }
                int u = i % w, v = i / w;
                int sprite = switch (s.kind[i]) {
                    case BLOTCH, RIM -> DARKER;
                    case CREASED -> DARKEST;
                    case SHEATH -> DIMMER;
                    default -> BASE;
                };
                int glow = 0;
                float tone = 1;
                if (f.scar[i] > 0) {
                    sprite = DIMMER;
                    tone = 0.6f + 0.4f * f.scar[i];
                }
                if (s.veinAt[i] >= 0 && !flesh.torn()) {
                    int k = flesh.fromEnd() ? vein.length - 1 - s.veinAt[i] : s.veinAt[i];
                    double lit = beat - (k - Math.max(0, cut));
                    boolean next = cut < 0 ? k == 0 || k == vein.length - 1 : k == cut;
                    boolean lights = lit >= 0 && lit < BEAT_LONG;
                    sprite = next || lights && lit < BEAT_LONG / 3 ? LIGHTEST : RAWER;
                    glow = next ? 15 : lights ? (int) (14 * (1 - lit / BEAT_LONG)) : 0;
                }
                // The edge of a gap: the lit colours of the flesh while it is raw, right at the gap the brightest.
                if (f.lip[i] > 0.75f) {
                    sprite = f.raw[i] > 0.55f ? LIGHTEST : f.raw[i] > 0.2f ? RAWER : DIMMER;
                    glow = Math.max(glow, Math.round(RAW_LIGHT * f.raw[i]));
                } else if (f.lip[i] > 0.3f) {
                    sprite = f.raw[i] > 0.55f ? RAWER : DIMMER;
                    glow = Math.max(glow, Math.round(RAW_LIGHT * f.raw[i] * 0.7f));
                } else if (f.lip[i] > 0.08f && sprite <= DARKEST) {
                    sprite = DIMMER;
                    tone = 0.8f;
                }
                // The shade of its own relief: lighter where it faces up and to the left of the screen, darker where
                // down and right; a gap next to it counts as a hollow.
                float here = s.out[i];
                float below = v > 0 && flesh.in(u, v - 1) ? s.out[i - w] : here;
                float above = v < h - 1 && flesh.in(u, v + 1) ? s.out[i + w] : here;
                float toRight = flesh.in(u + right, v) ? s.out[i + right] : here;
                float toLeft = flesh.in(u - right, v) ? s.out[i - right] : here;
                tone *= Mth.clamp(1 + EMBOSS * (below - above + EMBOSS_ASIDE * (toRight - toLeft)), 0.5f, 1.5f);
                int packed = light[u / Membrane.PIXELS + v / Membrane.PIXELS * s.wide];
                if (glow > LightTexture.block(packed)) {
                    packed = LightTexture.pack(glow, LightTexture.sky(packed));
                }
                slab(i, u, v, w, h, sprite, tone, packed);
            }
        }

        /** The slab of texel (u, v): its two faces, and of its four sides what the slabs next to it leave bare. */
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
            for (int side = 2; side < 6; side++) {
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

        /** One side of the slab of texel (u, v) from {@code a} to {@code b} through: 2 +along, 3 -along, 4 up, 5 down. */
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
}
