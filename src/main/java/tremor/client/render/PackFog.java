package tremor.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * The mod's own fog laid over the frame while a shader pack draws it. The Depth's water (clear close by, nothing at all
 * past the visibility, so the creature's far edge, where its copies are left out, is never seen) and the inside of the
 * oil (black within a block) are the game's fog set through {@code RenderSystem}, which a pack's programs do not read:
 * Complementary draws its own thin water fog in the Depth, so the creature was seen being drawn in and dropped at the
 * edge, and none at all in the oil (a fluid outside the water tag), so from inside it the oil was not there.
 * <p>
 * So once the pack has finished the frame ({@code AFTER_LEVEL}: its final pass done, the main target's depth still the
 * scene's), nested spheres round the camera in the fog's colour are laid over it, each held back by the depth test
 * where the scene is nearer than it: together they are the game's fog, none up to its start and all of it from its end
 * (a smoothstep between, as the game's own; both fogs are spheres). Nothing is drawn without a pack.
 */
public final class PackFog {
    private static final int STACKS = 16, SLICES = 32;
    private static VertexBuffer sphere;
    private static boolean wanted;
    private static float start, end;
    private static final float[] color = new float[3];

    private PackFog() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            // The fog the terrain was drawn with this frame, where it is the mod's own.
            Camera camera = event.getCamera();
            wanted = ShaderPack.active() && (tremor.client.depth.DepthClient.underWater(camera)
                    || tremor.client.OilClient.cameraInOil(camera));
            if (wanted) {
                start = RenderSystem.getShaderFogStart();
                end = RenderSystem.getShaderFogEnd();
                System.arraycopy(RenderSystem.getShaderFogColor(), 0, color, 0, 3);
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && wanted) {
            wanted = false;
            draw(event.getModelViewMatrix(), event.getProjectionMatrix());
        }
    }

    private static void draw(Matrix4f view, Matrix4f projection) {
        if (sphere == null) {
            sphere = new VertexBuffer(VertexBuffer.Usage.STATIC);
            sphere.bind();
            sphere.upload(unitSphere());
        }
        Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        sphere.bind();
        float[] shells = FogShells.shells(start, end);
        for (int i = 0; i < shells.length; i += 2) {
            RenderSystem.setShaderColor(color[0], color[1], color[2], shells[i + 1]);
            sphere.drawWithShader(new Matrix4f(view).scale(shells[i]), projection, GameRenderer.getPositionShader());
        }
        VertexBuffer.unbind();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static com.mojang.blaze3d.vertex.MeshData unitSphere() {
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (int i = 0; i < STACKS; i++) {
            double a0 = Math.PI * i / STACKS - Math.PI / 2, a1 = Math.PI * (i + 1) / STACKS - Math.PI / 2;
            for (int j = 0; j < SLICES; j++) {
                double b0 = 2 * Math.PI * j / SLICES, b1 = 2 * Math.PI * (j + 1) / SLICES;
                corner(b, a0, b0);
                corner(b, a0, b1);
                corner(b, a1, b1);
                corner(b, a1, b0);
            }
        }
        return b.buildOrThrow();
    }

    private static void corner(BufferBuilder b, double lat, double lon) {
        b.addVertex((float) (Math.cos(lat) * Math.cos(lon)), (float) Math.sin(lat), (float) (Math.cos(lat) * Math.sin(lon)));
    }
}
