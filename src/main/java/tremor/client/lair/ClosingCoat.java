package tremor.client.lair;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Display;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import tremor.client.hollow.VeinWeb;

/**
 * What a block of a lair's closing brings out of the rock (the owner, 2026-11-27: the blocks «когда заваливают проход то
 * как-то не учитывают мазут»): its display, sliding into a cell of the lair's air, carries the oil the block has there
 * once laid ({@link LairBlots#drawOn}: the oil's own field on its faces, so nothing changes as the block takes over)
 * and the web of the face of the rock it slides out of, on its face toward the open way; laid, the block keeps that web
 * ({@link LairVeins#carry}). Render thread.
 */
final class ClosingCoat {
    /** Each closing display seen: which way the rock it slides out of lies (a Direction's ordinal). */
    private static final java.util.Map<Display.BlockDisplay, Integer> FROM = new java.util.WeakHashMap<>();

    private ClosingCoat() {
    }

    /** Over a block display just drawn under {@code pose} (its unit block's): what it carries, if it closes a lair. */
    static void draw(Display.BlockDisplay shown, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        int bx = shown.getBlockX(), by = shown.getBlockY(), bz = shown.getBlockZ();
        WorldLairClient.Known known = null;
        for (WorldLairClient.Known k : WorldLairClient.KNOWN.values()) {
            if (k.level == mc.level && k.front > 0 && k.shape().air(bx - k.x, by - k.y, bz - k.z)) {
                known = k;
                break;
            }
        }
        if (known == null) {
            return;
        }
        int x = bx - known.x, y = by - known.y, z = bz - known.z;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        double far = Math.sqrt(cam.distanceToSqr(bx + 0.5, by + 0.5, bz + 0.5));
        LairBlots.drawOn(known, x, y, z, pose.last(), buffers, light, far);
        Integer from = FROM.get(shown);
        if (from == null) {
            from = from(shown, pose, cam);
            if (from < 0) {
                return; // at its end already: too near its cell to tell where it came from
            }
            FROM.put(shown, from);
        }
        // The face of the rock it slides out of that looked into its cell: its own face toward the way.
        int side = from ^ 1;
        int[][] web = LairVeins.web(known, x + VeinWeb.DX[from], y + VeinWeb.DY[from], z + VeinWeb.DZ[from], side);
        if (web == null) {
            return;
        }
        LairVeins.drawOn(side, web, pose.last(), buffers.getBuffer(RenderType.solid()), light, far);
        BlockPos at = new BlockPos(bx, by, bz);
        if (mc.level.getBlockState(at).isSolidRender(mc.level, at)) {
            LairVeins.carry(known, x, y, z, side, web); // laid under it: the block keeps it
        }
    }

    /**
     * Which way the rock a closing display slides out of lies (a Direction's ordinal), by how its middle stands off its
     * cell's under {@code pose}; -1 if too little to tell.
     */
    private static int from(Display.BlockDisplay shown, PoseStack pose, Vec3 cam) {
        // 1.20.1's pose holds the camera's turn (1.21.1's model-view held it): back to the world's axes.
        Vector3f mid = pose.last().pose().transformPosition(0.5f, 0.5f, 0.5f, new Vector3f())
                .mul(com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix());
        double dx = mid.x - (shown.getBlockX() + 0.5 - cam.x), dy = mid.y - (shown.getBlockY() + 0.5 - cam.y);
        double dz = mid.z - (shown.getBlockZ() + 0.5 - cam.z);
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz), most = Math.max(ax, Math.max(ay, az));
        if (most < 0.08) {
            return -1;
        }
        return ax == most ? dx < 0 ? 4 : 5 : ay == most ? dy < 0 ? 0 : 1 : dz < 0 ? 2 : 3;
    }
}
