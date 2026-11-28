package tremor.client.wasteland;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import org.joml.Matrix4f;
import tremor.Tremor;
import tremor.core.wasteland.PetalGust;

/**
 * The way into the wasteland (the owner's idea): as the black lifts on arrival, the whole view is full of the petals
 * that fly there, and a gust blows them off to one side over about a second and a half, thinning as they go
 * ({@link PetalGust}); the moment the player moves they are off their face, the sooner the faster. Drawn over the
 * screen as the game draws its powder snow and portal over it, above the hotbar, the hand and everything (the black
 * stays above them): each petal the game's own petal sprite at its hard pixels, its own size, turn and way. Nothing
 * moves the player's view.
 */
public final class ArrivalPetals {
    private static final ResourceLocation ID = new ResourceLocation(Tremor.MODID, "arrival_petals");
    /** The black counts as down above this opacity: its lifting from there starts the petals. */
    private static final double DARK = 0.97;
    /** How near the arrival place (blocks) the lifting black must find the player: an arrival, not some other black. */
    private static final double AT_ARRIVAL = 3;

    private static List<PetalGust.Petal> petals;
    private static int side;
    /** Seconds into the arrival as of the last tick and the one before, run faster while the player moves. */
    private static double time, timeBefore;
    private static boolean wasDark;

    private ArrivalPetals() {
    }

    /** Mod bus: above every layer of the game's, under the black. */
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(ID.getPath(), (gui, graphics, partialTick, width, height) -> render(graphics, partialTick));
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.level.dimension() != tremor.wasteland.Wasteland.KEY
                || mc.player.isDeadOrDying()) {
            petals = null;
            wasDark = false;
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        double dark = tremor.client.ClientBlackout.opacity();
        // The run's own arrival (each run of the trial has its region), as the wasteland's event told it.
        tremor.network.TremorWastelandPayload run = WastelandGround.state();
        if (wasDark && dark <= DARK && Math.hypot(mc.player.getX() - run.arriveX(),
                mc.player.getZ() - run.arriveZ()) < AT_ARRIVAL) {
            side = mc.level.random.nextBoolean() ? 1 : -1;
            petals = PetalGust.of(mc.level.random.nextLong(), side);
            time = timeBefore = 0;
        }
        wasDark = dark > DARK;
        if (petals != null) {
            double speed = Math.hypot(mc.player.getX() - mc.player.xo, mc.player.getZ() - mc.player.zo);
            timeBefore = time;
            time += PetalGust.rate(speed) / 20;
            if (time > PetalGust.HOLD + PetalGust.GONE + 0.5) {
                petals = null;
            }
        }
    }

    private static void render(GuiGraphics graphics, float partialTick) {
        List<PetalGust.Petal> now = petals;
        if (now == null) {
            return;
        }
        double t = timeBefore + (time - timeBefore) * partialTick;
        float w = graphics.guiWidth(), h = graphics.guiHeight();
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager()
                .getTexture(TextureAtlas.LOCATION_PARTICLES);
        Matrix4f pose = graphics.pose().last().pose();
        VertexConsumer out = graphics.bufferSource().getBuffer(RenderType.text(TextureAtlas.LOCATION_PARTICLES));
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[12];
        for (int i = 0; i < sprites.length; i++) {
            sprites[i] = atlas.getSprite(new ResourceLocation("cherry_" + i));
        }
        for (PetalGust.Petal p : now) {
            double[] at = PetalGust.at(p, t, side);
            if (!PetalGust.shown(p, at)) {
                continue;
            }
            TextureAtlasSprite sprite = sprites[p.sprite()];
            float cx = (float) (at[0] * w), cy = (float) (at[1] * h), half = (float) (p.size() * h / 2);
            float c = (float) Math.cos(Math.toRadians(at[2])) * half, s = (float) Math.sin(Math.toRadians(at[2])) * half;
            int grey = (int) Math.round(255 * p.shade()), color = 0xFF000000 | grey << 16 | grey << 8 | grey;
            // Corners as GuiGraphics.fill lays them (top left, bottom left, bottom right, top right), turned.
            corner(out, pose, cx - c + s, cy - s - c, sprite.getU0(), sprite.getV0(), color);
            corner(out, pose, cx - c - s, cy - s + c, sprite.getU0(), sprite.getV1(), color);
            corner(out, pose, cx + c - s, cy + s + c, sprite.getU1(), sprite.getV1(), color);
            corner(out, pose, cx + c + s, cy + s - c, sprite.getU1(), sprite.getV0(), color);
        }
        graphics.flush();
    }

    private static void corner(VertexConsumer out, Matrix4f pose, float x, float y, float u, float v, int color) {
        out.vertex(pose, x, y, 0).color(color).uv(u, v).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }
}
