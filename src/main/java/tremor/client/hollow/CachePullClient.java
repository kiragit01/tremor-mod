package tremor.client.hollow;

import java.util.ArrayList;
import java.util.List;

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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.core.shape.BumpShape;
import tremor.hollow.Seam;
import tremor.hollow.level.Complications;
import tremor.network.TremorCachePullPayload;

/**
 * MOCK (with {@code tremor.hollow.CarefulPull}): a careful cache's faces sewn up, its four seams drawn in hard pixels
 * on the world's texel grid: ahead of the cut pale stitches (bone's own texels, in the world's light) across a dark
 * slit, behind it the slit open and black (the cache's own texels, darkened). The end of the cut is the knot, the
 * heart's core texel at full light swelling at each beat of the heart; looked at within reach before any pull, the
 * first knot of that face beats where to start. Off the knot (drifting, the third of a second before a slip) the knot
 * flickers, the stitches just ahead lean a pixel the way the aim went and a string creaks, rising; a slip's lost
 * stitches sew themselves back from the end of the cut. The beat of the heart kicks the aim a little, on this client
 * only (out of the hollow a beat a second stands in). Render thread.
 */
public final class CachePullClient {
    private static final ResourceLocation BONE = new ResourceLocation("block/bone_block_side"),
            GRAVEL = new ResourceLocation("block/suspicious_gravel_0"),
            HEART = new ResourceLocation(Tremor.MODID, "block/heart_node");
    /** The heart's core texel (as the hollow's pulse takes it), u and v of 1. */
    private static final float CORE_U = 7.5f / 16, CORE_V = 8.5f / 16;
    /** The slit shut, the cut open, the open cut's ragged rim: shares of the cache's own texel. */
    private static final float SLIT = 0.42f, OPEN = 0.1f, RIM = 0.24f;
    /** Caches farther than this are not sewn (blocks; the hollow's fog hides them at 5.5). */
    private static final double FAR = 7;
    /** Careful caches are looked for this far around the player (blocks), every {@link #SCAN_EVERY} ticks. */
    private static final int SCAN = 6, SCAN_EVERY = 10;

    private static TremorCachePullPayload pull;
    /** The stage a slip lost and how far its cut had come (its stitches sew back meanwhile); -1: none. */
    private static int lostStage = -1;
    private static double lostShare;
    /** Ticks in a row the aim has been off the knot, and which way (+1 up the face, -1 down). */
    private static int off, lean = 1;
    private static long lastKick;
    private static final List<BlockPos> near = new ArrayList<>();
    /** The autopilot: pulls begun; whether this one slips once (every other pull), and whether it has. */
    private static int pulls;
    private static boolean slipped;

    private CachePullClient() {
    }

    /**
     * The rubble cache's client extensions, which {@code RubbleCacheBlock.initializeClient} asks for (Forge 1.20.1 has
     * no event to register them): a careful cache struck at sheds none of vanilla's chips, which would hide the knot
     * under the crosshair.
     */
    public static net.minecraftforge.client.extensions.common.IClientBlockExtensions blockExtensions() {
        return new net.minecraftforge.client.extensions.common.IClientBlockExtensions() {
            @Override
            public boolean addHitEffects(net.minecraft.world.level.block.state.BlockState state,
                                         net.minecraft.world.level.Level level, HitResult target,
                                         net.minecraft.client.particle.ParticleEngine manager) {
                return Complications.careful();
            }
        };
    }

    public static void accept(TremorCachePullPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (payload.active()) {
            if (pull == null || !pull.pos().equals(payload.pos())) {
                lostStage = -1;
                off = 0;
                pulls++;
                slipped = pulls % 2 == 1; // the first pull clean, the next with a slip
            } else if (payload.stage() <= pull.stage() && payload.stageStart() != pull.stageStart()) {
                lostStage = pull.stage();
                lostShare = level == null ? 0
                        : Mth.clamp((level.getGameTime() - pull.stageStart()) / (double) Seam.STAGE_TICKS, 0, 1);
                slipped = true;
                off = 0;
            } else if (payload.stage() > pull.stage()) {
                lostStage = -1;
            }
        }
        pull = payload.active() ? payload : null;
    }

    /** The last beat of the heart (game time); out of the hollow a beat a second. */
    private static long lastBeat(long now) {
        List<Long> beats = HollowPulse.beats();
        return beats.isEmpty() ? now - Math.floorMod(now, 20) : beats.get(beats.size() - 1);
    }

    /**
     * How much of stage {@code s}'s row on the pulled face has stitches at {@code now} (0..1 from its start): the
     * first row from the first, a later one running in while its knot waits, a row lost to a slip sewn back as its
     * cut closes, a row not reached yet none.
     */
    private static double sewn(TremorCachePullPayload p, int s, double now) {
        if (s != p.stage()) {
            return 0;
        }
        return s == 0 || (lostStage >= 0 && now < p.stageStart()) ? 1
                : Mth.clamp(1 - (p.stageStart() - now) / Seam.STAGE_GAP, 0, 1);
    }

    /** How far stage {@code s}'s cut on the pulled face is shown open at {@code now}: 0 sewn .. 1 open. */
    private static double cut(TremorCachePullPayload p, int s, double now) {
        if (lostStage >= 0 && now < p.stageStart()) {
            double r = Mth.clamp(1 - (p.stageStart() - now) / Seam.SLIP_PAUSE, 0, 1);
            if (s == lostStage) {
                return lostShare * (1 - r);
            }
            if (s == p.stage()) {
                return 1 - r;
            }
        }
        return s < p.stage() ? 1 : s > p.stage() ? 0 : Mth.clamp((now - p.stageStart()) / Seam.STAGE_TICKS, 0, 1);
    }

    /** Careful caches nearby; at each beat while pulling a small kick of the aim; the aim on the knot or off it. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.isPaused()) {
            return;
        }
        long now = mc.level.getGameTime();
        if (now % SCAN_EVERY == 0) {
            scan(mc.level, player.blockPosition());
        }
        TremorCachePullPayload p = pull;
        if (p == null) {
            off = 0;
            return;
        }
        hint(player, p, now);
        if (p.autopilot()) {
            steer(player, now);
            // A test client never grabs the mouse, so vanilla tells the server mining stopped at once, and the
            // harness's own held attack then mines on without saying it began again: say it, while attack is held.
            if (mc.gameMode != null && !mc.gameMode.isDestroying() && mc.options.keyAttack.isDown()) {
                mc.gameMode.startDestroyBlock(p.pos(), Direction.from3DDataValue(p.face()));
            }
        }
        long beat = lastBeat(now);
        if (beat > lastKick && now - beat <= 1) {
            lastKick = beat;
            float kick = (float) Seam.KICK_DEGREES;
            player.setYRot(player.getYRot() + (player.getRandom().nextFloat() * 2 - 1) * kick);
            player.setXRot(Mth.clamp(player.getXRot() + (player.getRandom().nextFloat() * 2 - 1) * kick, -90, 90));
        }
        double share = (now - p.stageStart()) / (double) Seam.STAGE_TICKS;
        if (share < 0 || share >= 1) {
            off = 0;
            return;
        }
        Vec3 e = player.getEyePosition(), l = player.getLookAngle();
        double[] eye = {e.x, e.y, e.z}, look = {l.x, l.y, l.z};
        int x = p.pos().getX(), y = p.pos().getY(), z = p.pos().getZ();
        if (Seam.offKnot(x, y, z, p.face(), p.seed(), p.stage(), share, eye, look) <= Seam.TOLERANCE_DEGREES) {
            off = 0;
            return;
        }
        off++;
        double[] aim = Seam.aim(x, y, z, p.face(), eye, look);
        double[] head = Seam.head(Seam.rows(p.seed(), p.stage()), p.stage(), share);
        lean = aim == null || aim[1] >= head[1] ? 1 : -1;
        if (off % 2 == 1) { // the thread straining: a string's creak, higher as the slip comes
            mc.level.playLocalSound(x + 0.5, y + 0.5, z + 0.5, SoundEvents.CROSSBOW_LOADING_MIDDLE,
                    SoundSource.BLOCKS, 0.7f, 0.6f + 0.13f * off, false);
        }
    }

    /**
     * The pull's hint ({@link tremor.client.hint.SpotHints}): at its knot, the thing in hand, a segment a stage (the
     * owner, 2026-12-05: «допустим»).
     */
    private static void hint(LocalPlayer player, TremorCachePullPayload p, long now) {
        if (!tremor.client.hint.SpotHints.on()) {
            return;
        }
        double share = Mth.clamp((now - p.stageStart()) / (double) Seam.STAGE_TICKS, 0, 1);
        double[] head = Seam.head(Seam.rows(p.seed(), p.stage()), p.stage(), share);
        double[] at = Seam.point(p.pos().getX(), p.pos().getY(), p.pos().getZ(), p.face(), head[0], head[1], 0.02);
        tremor.client.hint.SpotHints.Spot s = tremor.client.hint.SpotHints.spot(tremor.client.hint.SpotHints.Thing.PULL, p.pos(), 0);
        s.point(at[0], at[1], at[2]);
        s.tool = player.getMainHandItem().copyWithCount(1);
        s.strikes = Seam.STAGES;
        s.done = p.stage() / (double) Seam.STAGES;
    }

    // shortcut: careful mode is read from the integrated server's flag, so only single player sees idle seams; a
    // payload would carry it on a dedicated server, if the mock stays.
    private static void scan(ClientLevel level, BlockPos at) {
        near.clear();
        if (!Complications.careful()) {
            return;
        }
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-SCAN, -SCAN, -SCAN), at.offset(SCAN, SCAN, SCAN))) {
            if (level.getBlockState(pos).is(TremorBlocks.RUBBLE_CACHE.get())) {
                near.add(pos.immutable());
            }
        }
    }

    /**
     * Debug, for films: turns the aim most of the way toward the knot a tick ahead, so the kicks show and are caught;
     * on every other pull, midway through the third stage, it drifts slowly up off the knot until it slips, once.
     */
    private static void steer(LocalPlayer player, long now) {
        TremorCachePullPayload p = pull;
        double share = (now + 1 - p.stageStart()) / (double) Seam.STAGE_TICKS;
        double[] head = Seam.head(Seam.rows(p.seed(), p.stage()), p.stage(), cut(p, p.stage(), now + 1));
        double[] at = Seam.point(p.pos().getX(), p.pos().getY(), p.pos().getZ(), p.face(), head[0], head[1], 0);
        Vec3 eye = player.getEyePosition();
        double dx = at[0] - eye.x, dy = at[1] - eye.y, dz = at[2] - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        if (!slipped && p.stage() == 2 && share > 0.35) {
            pitch -= (float) Math.min(14, (share - 0.35) * 45); // the drift: slowly up off the knot
        }
        float turn = Mth.wrapDegrees(yaw - player.getYRot());
        player.setYRot(player.getYRot() + turn * 0.6f);
        player.setXRot(player.getXRot() + (pitch - player.getXRot()) * 0.6f);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        TremorCachePullPayload p = pull;
        ClientLevel level = mc.level;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || level == null
                || (p == null && near.isEmpty())) {
            return;
        }
        List<BlockPos> caches = new ArrayList<>(near);
        if (p != null && !caches.contains(p.pos())) {
            caches.add(p.pos());
        }
        double now = level.getGameTime() + event.getPartialTick();
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite bone = atlas.getSprite(BONE), gravel = atlas.getSprite(GRAVEL), heart = atlas.getSprite(HEART);
        BlockPos looked = null;
        int lookedFace = -1;
        if (p == null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            looked = hit.getBlockPos();
            lookedFace = hit.getDirection().get3DDataValue();
        }
        Vec3 cam = event.getCamera().getPosition();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the lair's veins are).
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        tremor.core.shape.HollowField field = HollowGround.lastFrame();
        Face f = new Face(out, event.getPoseStack().last().pose(), cam, bone, gravel, heart);
        for (BlockPos pos : caches) {
            double far = cam.distanceToSqr(Vec3.atCenterOf(pos));
            if (far > FAR * FAR || !level.getBlockState(pos).is(TremorBlocks.RUBBLE_CACHE.get())) {
                continue;
            }
            // The hollow's breathing ground stacks copies of the block out along its column's way (up for a block open
            // above) by its height there, each a hair grown: the face at the column's end goes out with it, the
            // others stay, and the seams stand off all of them by more than the copies grow.
            double h = field == null ? 0 : field.at(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            boolean up = !level.getBlockState(pos.above()).isSolidRender(level, pos.above());
            for (Direction d : Direction.values()) {
                BlockPos side = pos.relative(d);
                if (level.getBlockState(side).isSolidRender(level, side)) {
                    continue;
                }
                f.at(pos, d, LevelRenderer.getLightColor(level, side), level.getShade(d, true),
                        0.008f * Math.max(1f, (float) Math.sqrt(far) / 16)
                                + (h >= BumpShape.RENDER_THRESHOLD && (d == Direction.UP || !up) ? (float) h : 0));
                long seed = Seam.seed(pos.asLong(), f.face);
                boolean pulled = p != null && p.pos().equals(pos) && p.face() == f.face;
                for (int s = 0; s < Seam.STAGES; s++) {
                    f.seam(seed, s, pulled ? cut(p, s, now) : 0, pulled ? sewn(p, s, now) : s == 0 ? 1 : 0,
                            pulled && s == p.stage() && off > 0 ? lean : 0);
                }
                if (pulled) {
                    f.knot(Seam.head(Seam.rows(seed, p.stage()), p.stage(), cut(p, p.stage(), now)), now, off > 0);
                } else if (p == null && pos.equals(looked) && f.face == lookedFace) {
                    f.knot(Seam.head(Seam.rows(seed, 0), 0, 0), now, false); // start here
                }
            }
        }
        buffers.endBatch(RenderType.solid());
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /** Draws on one face of one cache at a time, texel by texel. */
    private static final class Face {
        final VertexConsumer out;
        final Matrix4f m;
        final Vec3 cam;
        final TextureAtlasSprite bone, gravel, heart;
        BlockPos pos;
        int face, light;
        float shade, lift;

        Face(VertexConsumer out, Matrix4f m, Vec3 cam, TextureAtlasSprite bone, TextureAtlasSprite gravel,
             TextureAtlasSprite heart) {
            this.out = out;
            this.m = m;
            this.cam = cam;
            this.bone = bone;
            this.gravel = gravel;
            this.heart = heart;
        }

        void at(BlockPos pos, Direction d, int light, float shade, float lift) {
            this.pos = pos;
            this.face = d.get3DDataValue();
            this.light = light;
            this.shade = shade;
            this.lift = lift;
        }

        /**
         * Stage {@code s}'s seam, {@code cut} of it (0..1) open: behind the cut a black slit, ragged a texel up or
         * down; ahead a dark slit and, on its first {@code sewn} (0..1), pale stitches across it, the three just past
         * the cut lifted a texel by {@code strain} (+1 up, -1 down, 0 still).
         */
        void seam(long seed, int s, double cut, double sewn, int strain) {
            int[] rows = Seam.rows(seed, s), stitches = Seam.stitches(seed, s);
            boolean back = Seam.backwards(s);
            double at = cut * Seam.LENGTH, end = sewn * Seam.LENGTH;
            for (int i = 0; i < Seam.LENGTH; i++) {
                int u = back ? Seam.FROM + Seam.LENGTH - 1 - i : Seam.FROM + i, v = rows[i];
                if (i < at) {
                    texel(u, v, gravel, OPEN, light);
                    texel(u, ((seed >>> (i + 4 * s)) & 1) == 0 ? v + 1 : v - 1, gravel, RIM, light);
                } else if (stitches[i] == 0 || i >= end) {
                    texel(u, v, gravel, SLIT, light);
                } else {
                    int sv = v + (strain != 0 && i - at < 3.5 ? strain : 0);
                    int top = stitches[i] == 1 ? u : u + (stitches[i] == 2 ? -1 : 1) * (back ? -1 : 1);
                    texel(u, sv - 1, bone, 1, light);
                    texel(u, sv, bone, 1, light);
                    texel(top, sv + 1, bone, 1, light);
                }
            }
        }

        /**
         * The knot at {@code head} (u, v): 2 by 2 texels of the heart's core at full light, swelling to 3 by 3 and
         * brightest just after a beat, dimming till the next; flickering instead while the aim is off it.
         */
        void knot(double[] head, double now, boolean drifting) {
            double since = now - lastBeat((long) Math.floor(now));
            double glow = drifting ? ((long) now / 2 % 2 == 0 ? 1 : 0.1) : Mth.clamp(1 - since / 8, 0, 1);
            int r = Math.round(Mth.lerp((float) glow, 140, 255)), g = Math.round(Mth.lerp((float) glow, 62, 255)),
                    b = Math.round(Mth.lerp((float) glow, 97, 255));
            int colour = 0xFF000000 | r << 16 | g << 8 | b;
            int c = (int) Math.min(Seam.PIXELS - 1, Math.floor(head[0])), row = (int) Math.floor(head[1]);
            boolean big = !drifting && since < 4;
            int u0 = big ? c - 1 : head[0] - c < 0.5 ? c - 1 : c, v0 = big ? row - 1 : row;
            float keep = lift;
            lift += 0.002f; // over the seam's texels
            for (int du = 0; du < (big ? 3 : 2); du++) {
                for (int dv = 0; dv < (big ? 3 : 2); dv++) {
                    quad(u0 + du, v0 + dv, heart.getU(CORE_U * 16), heart.getV(CORE_V * 16), colour, LightTexture.FULL_BRIGHT);
                }
            }
            lift = keep;
        }

        /** Texel (u, v) of the face in the texel of {@code sprite} there, times {@code tone}. */
        void texel(int u, int v, TextureAtlasSprite sprite, float tone, int light) {
            int grey = Math.min(255, Math.round(255 * shade * tone));
            quad(u, v, sprite.getU(u + 0.5f), sprite.getV(16 - (v + 0.5f)),
                    0xFF000000 | grey << 16 | grey << 8 | grey, light);
        }

        /** One texel of the face, one colour of the atlas at (tu, tv); counter-clockwise seen from outside. */
        void quad(int u, int v, float tu, float tv, int colour, int light) {
            if (u < 0 || u >= Seam.PIXELS || v < 0 || v >= Seam.PIXELS) {
                return;
            }
            Direction d = Direction.from3DDataValue(face);
            boolean turned = face == 1 || face == 2 || face == 5;
            for (int j = 0; j < 4; j++) {
                int k = turned ? 3 - j : j;
                double[] c = Seam.point(pos.getX(), pos.getY(), pos.getZ(), face, k == 1 || k == 2 ? u + 1 : u,
                        k >= 2 ? v + 1 : v, lift);
                out.vertex(m, (float) (c[0] - cam.x), (float) (c[1] - cam.y), (float) (c[2] - cam.z))
                        .color(colour).uv(tu, tv).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                        .normal(d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
            }
        }
    }
}
