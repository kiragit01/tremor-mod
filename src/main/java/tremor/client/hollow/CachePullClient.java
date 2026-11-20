package tremor.client.hollow;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.hollow.Seam;
import tremor.network.TremorCachePullPayload;
import tremor.network.TremorHollowStatePayload;

/**
 * MOCK (with {@code tremor.hollow.CarefulPull}): the seam of a careful pull drawn on the cache's face in hard pixels,
 * the cut so far dark as a crack, the rest of the seam a faint line ahead of it, the end of the cut a darker knot to
 * keep the crosshair on; and the beat of the heart kicking the aim a little, on this client only (out of the hollow a
 * beat a second stands in). Render thread.
 */
public final class CachePullClient {
    /** The cut, the knot at its end, the seam ahead (ARGB): dark earth, never a light. */
    private static final int CUT = 0xF0140F0B, KNOT = 0xFF060403, AHEAD = 0x5A1E1812;
    /** A kick turns the aim by up to this much (degrees). */
    private static final float KICK = 2.6f;

    private static TremorCachePullPayload pull;
    /** The autopilot's one slip is done (the stage went back once). */
    private static boolean slipped;

    private CachePullClient() {
    }

    public static void accept(TremorCachePullPayload payload) {
        if (pull == null && payload.active()) {
            slipped = false;
        } else if (pull != null && payload.active() && payload.stage() < pull.stage()) {
            slipped = true;
        }
        pull = payload.active() ? payload : null;
    }

    /** At each beat of the heart while pulling: a small kick of the aim. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (pull == null || player == null || mc.level == null || mc.isPaused()) {
            return;
        }
        TremorHollowStatePayload state = ClientHollow.state();
        int every = state == null || state.beatTicks() <= 0 ? 20
                : Math.max(4, state.beatTicks() / Math.max(1, state.nodes().size()));
        if (pull.autopilot()) {
            steer(player, mc.level.getGameTime());
        }
        if (mc.level.getGameTime() % every == 0) {
            player.setYRot(player.getYRot() + (player.getRandom().nextFloat() * 2 - 1) * KICK);
            player.setXRot(Math.max(-90, Math.min(90, player.getXRot() + (player.getRandom().nextFloat() * 2 - 1)
                    * KICK)));
        }
    }

    /**
     * Debug, for films: turns the aim most of the way toward the end of the cut a tick ahead, so the kicks show and
     * are caught; once, midway through the third stage, it looks away long enough to slip.
     */
    private static void steer(LocalPlayer player, long now) {
        TremorCachePullPayload p = pull;
        double share = (now + 1 - p.stageStart()) / (double) Seam.STAGE_TICKS;
        double[] head = Seam.head(Seam.rows(p.seed(), p.stage()), p.stage(), share);
        double[] at = Seam.point(p.pos().getX(), p.pos().getY(), p.pos().getZ(), p.face(), head[0], head[1], 0);
        Vec3 eye = player.getEyePosition();
        double dx = at[0] - eye.x, dy = at[1] - eye.y, dz = at[2] - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        if (!slipped && p.stage() == 2 && share > 0.45 && share < 0.85) {
            pitch -= 16; // the slip: up off the face, whichever face it is
        }
        float turn = net.minecraft.util.Mth.wrapDegrees(yaw - player.getYRot());
        player.setYRot(player.getYRot() + turn * 0.6f);
        player.setXRot(player.getXRot() + (pitch - player.getXRot()) * 0.6f);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        TremorCachePullPayload p = pull;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || p == null || mc.level == null) {
            return;
        }
        double now = mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double share = Math.max(0, Math.min(1, (now - p.stageStart()) / Seam.STAGE_TICKS));
        Direction face = Direction.from3DDataValue(p.face());
        int[] rows = Seam.rows(p.seed(), p.stage());
        Vec3 cam = event.getCamera().getPosition();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
        Matrix4f m = event.getModelViewMatrix();
        double cut = share * Seam.PIXELS;
        for (int i = 0; i < Seam.PIXELS; i++) {
            int u = Seam.backwards(p.stage()) ? Seam.PIXELS - 1 - i : i;
            int v = rows[i];
            boolean done = i < cut;
            pixel(out, m, cam, p.pos(), face, u, v, done ? CUT : AHEAD);
            if (rows[i + 1] != v && done) {
                // The step to the next row, so the cut is one ragged line, not loose dashes.
                pixel(out, m, cam, p.pos(), face, u, (v + rows[i + 1]) / 2, CUT);
            }
        }
        double[] head = Seam.head(rows, p.stage(), share);
        int hu = (int) Math.min(Seam.PIXELS - 1, Math.floor(head[0]));
        int hv = (int) Math.floor(head[1]);
        pixel(out, m, cam, p.pos(), face, hu, hv, KNOT);
        pixel(out, m, cam, p.pos(), face, hu, hv - 1, KNOT);
        buffers.endBatch(RenderType.debugQuads());
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    /** One pixel (1/16 of the face) at column {@code u}, row {@code v}, a hair out of the face. */
    private static void pixel(VertexConsumer out, Matrix4f m, Vec3 cam, BlockPos pos, Direction face, int u, int v,
                              int colour) {
        if (v < 0 || v >= Seam.PIXELS) {
            return;
        }
        int f = face.get3DDataValue();
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        double[][] corners = {Seam.point(x, y, z, f, u, v, 0.004), Seam.point(x, y, z, f, u + 1, v, 0.004),
                Seam.point(x, y, z, f, u + 1, v + 1, 0.004), Seam.point(x, y, z, f, u, v + 1, 0.004)};
        for (double[] c : corners) {
            out.addVertex(m, (float) (c[0] - cam.x), (float) (c[1] - cam.y), (float) (c[2] - cam.z)).setColor(colour);
        }
    }
}
