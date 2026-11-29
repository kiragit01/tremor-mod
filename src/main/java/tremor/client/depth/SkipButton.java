package tremor.client.depth;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.core.depth.DepthMotion;
import tremor.network.TremorDepthSkipPayload;

/**
 * The Depth's first frame skipped by holding a key (the owner, 2026-11-26): while the frame may be skipped, holding
 * {@link #SKIP} overgrows the button's edge with the lair's flesh, round from its top left (his pick of the mock's
 * ways); once it is all overgrown the server is asked ({@link TremorDepthSkipPayload}) and the pockets come in as the
 * swim off begins. The button, bottom right and small, shows for {@link #SHOW} ticks as the skip becomes there and
 * fades, so as not to spoil the frame, and while the key is held; {@code effects.skipButton} hides it (the key still
 * skips). The flesh: one to two pixels out, now and then three, ragged outside and in, lit above and left.
 */
public final class SkipButton {
    public static final KeyMapping SKIP = new KeyMapping("key.tremor.skip", InputConstants.KEY_R, "key.categories.tremor");
    /** Held this long (ticks) the button is all overgrown; let go, it draws back twice as fast. */
    private static final int HOLD = 26;
    /** Shown this long (ticks) as the skip becomes there: in over the first FADE_IN, out over the last FADE_OUT. */
    private static final int SHOW = 40, FADE_IN = 5, FADE_OUT = 14;
    private static final int CAP = 16;
    private static final int[] FLESH = {0xFF2C080E, 0xFF3A0A12, 0xFF4A0E18, 0xFF5E1420};
    private static final int RIM = 0xFF1A0508, LIT = 0xFF7A1C2A, SEAM = 0xFF240609;
    private static final double SWELL = 0.18;

    /** How far the flesh has grown (0..1), when the skip last became there, whether it was asked, the dev mock's fill. */
    private static double hold;
    private static long shownAt = Long.MIN_VALUE / 2;
    private static boolean there, asked;
    static double mock = -1;

    private SkipButton() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(SkipButton::onClientTick);
    }

    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(SKIP);
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth_skip"),
                SkipButton::render);
    }

    /** Whether the first frame may be skipped now: in the Depth, in play, the frame not over, nothing asked yet. */
    private static boolean skippable(Minecraft mc) {
        var state = DepthClient.state();
        if (mc.level == null || mc.player == null || !DepthClient.here() || !state.play() || state.chase() >= 0
                || state.tunnels() >= 0 || state.start() <= 0) {
            return false;
        }
        double t = (mc.level.getGameTime() - state.start()) / 20.0;
        return t >= 0 && t < DepthMotion.END - 2;
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean now = skippable(mc);
        if (now && !there) {
            shownAt = mc.level.getGameTime();
            asked = false;
        }
        there = now;
        if (!now) {
            hold = 0;
            return;
        }
        if (SKIP.isDown() && mc.screen == null && !asked) {
            hold = Math.min(1, hold + 1.0 / HOLD);
            if (hold >= 1) {
                asked = true;
                PacketDistributor.sendToServer(TremorDepthSkipPayload.INSTANCE);
            }
        } else if (!asked) {
            hold = Math.max(0, hold - 2.0 / HOLD);
        }
    }

    /** The dev switch for stills: "off", or a fill in percent shown still. */
    public static String dev(String what) {
        mock = what.equals("off") ? -1 : Math.max(0, Math.min(100, Integer.parseInt(what))) / 100.0;
        return "probe: skip button " + (mock < 0 ? "as in play" : "held at " + Math.round(mock * 100) + " %");
    }

    /** The dev switch: the skip asked as if the key were held through. */
    public static String press() {
        PacketDistributor.sendToServer(TremorDepthSkipPayload.INSTANCE);
        return "probe: the skip asked";
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.hideGui || !TremorConfig.CLIENT.skipButton.get()) {
            return;
        }
        double fill = mock >= 0 ? mock : hold;
        double alpha;
        if (mock >= 0 || hold > 0) {
            alpha = 1;
        } else if (there) {
            double age = mc.level.getGameTime() + delta.getGameTimeDeltaPartialTick(false) - shownAt;
            alpha = age < 0 || age > SHOW ? 0 : Math.min(Math.min(1, age / FADE_IN), Math.min(1, (SHOW - age) / FADE_OUT));
        } else {
            alpha = 0;
        }
        if (alpha <= 0.02) {
            return;
        }
        Font font = mc.font;
        Component word = Component.translatable("tremor.skip.button");
        int x = g.guiWidth() - 14 - CAP - 8 - font.width(word), y = g.guiHeight() - CAP - 14;
        flesh(g, x, y, fill, false, alpha);
        cap(g, font, x, y, alpha);
        flesh(g, x, y, fill, true, alpha);
        g.drawString(font, word, x + CAP + 8, y + 4, fade(0xFFA0A0A0, alpha), true);
    }

    /** {@code color} with its alpha times {@code alpha}, never below the font's least (below it, text draws opaque). */
    private static int fade(int color, double alpha) {
        int a = Math.max(5, (int) Math.round((color >>> 24) * alpha));
        return a << 24 | color & 0xFFFFFF;
    }

    /** A vanilla-like key cap, CAP by CAP, with the bound key's name. */
    private static void cap(GuiGraphics g, Font font, int x, int y, double alpha) {
        g.fill(x, y, x + CAP, y + CAP, fade(0xFF1E1E1E, alpha));
        g.fill(x + 1, y + 1, x + CAP - 1, y + CAP - 1, fade(0xFF8B8B8B, alpha));
        g.fill(x + 1, y + 1, x + CAP - 1, y + 3, fade(0xFFC6C6C6, alpha));
        g.fill(x + 1, y + 1, x + 3, y + CAP - 1, fade(0xFFC6C6C6, alpha));
        g.fill(x + 1, y + CAP - 3, x + CAP - 1, y + CAP - 1, fade(0xFF555555, alpha));
        g.fill(x + CAP - 3, y + 1, x + CAP - 1, y + CAP - 1, fade(0xFF555555, alpha));
        String key = SKIP.getTranslatedKeyMessage().getString();
        key = key.length() > 2 ? key.substring(0, 1) : key;
        g.drawString(font, key, x + CAP / 2 - font.width(key) / 2 + 1, y + CAP / 2 - 4, fade(0xFF202020, alpha), false);
    }

    /**
     * The flesh round the cap at x, y as far as {@code fill}, round from its top left: each pixel of the cap's outline
     * reached in turn, swelling behind the front to its own thickness; {@code over}: only what it lays over the cap.
     */
    private static void flesh(GuiGraphics g, int x, int y, double fill, boolean over, double alpha) {
        int n = 4 * (CAP - 1);
        for (int i = 0; i < n; i++) {
            int[] p = edge(i);
            double age = fill >= 1 ? Math.max(1, (fill - (double) i / n) / SWELL) : (fill - (double) i / n) / SWELL;
            if (age <= 0) {
                continue;
            }
            int whole = 1 + (int) Math.round(1.2 * noise(i * 0.31)) + (hash(i, 1) % 9 == 0 ? 1 : 0);
            int thick = (int) Math.ceil(Math.min(1, age) * whole);
            int px = x + p[0], py = y + p[1], ox = p[2], oy = p[3];
            boolean lit = ox < 0 || oy < 0;
            if (over) {
                int inner = thick < 2 ? 0 : hash(i, 5) % 2;
                for (int k = 0; k < inner + (thick >= 2 ? 1 : 0); k++) {
                    int qx = px - ox * k, qy = py - oy * k;
                    int color = k == inner ? SEAM : FLESH[lit ? 2 + hash(i, 6) % 2 : hash(i, 6) % 2];
                    g.fill(qx, qy, qx + 1, qy + 1, fade(color, alpha));
                }
                continue;
            }
            for (int k = 1; k <= thick; k++) {
                int qx = px + ox * k, qy = py + oy * k;
                int tone = hash(i + 11 * k, 4) % 2;
                int color = k == thick ? RIM : lit ? (k == thick - 1 && hash(i, 3) % 3 == 0 ? LIT : FLESH[2 + tone])
                        : FLESH[tone];
                g.fill(qx, qy, qx + 1, qy + 1, fade(color, alpha));
                if (ox != 0 && oy != 0) {
                    g.fill(qx - ox, qy, qx - ox + 1, qy + 1, fade(color, alpha));
                    g.fill(qx, qy - oy, qx + 1, qy - oy + 1, fade(color, alpha));
                }
            }
        }
    }

    /** The i-th pixel of the cap's outline clockwise from its top left, with its outward direction. */
    private static int[] edge(int i) {
        int s = CAP - 1;
        if (i < s) {
            return new int[]{i, 0, i == 0 ? -1 : 0, -1};
        }
        i -= s;
        if (i < s) {
            return new int[]{s, i, 1, i == 0 ? -1 : 0};
        }
        i -= s;
        if (i < s) {
            return new int[]{s - i, s, i == 0 ? 1 : 0, 1};
        }
        i -= s;
        return new int[]{0, s - i, -1, i == 0 ? 1 : 0};
    }

    private static double noise(double t) {
        int a = (int) Math.floor(t);
        double f = t - a, e = f * f * (3 - 2 * f);
        return (hash(a, 9) % 1000) / 1000.0 * (1 - e) + (hash(a + 1, 9) % 1000) / 1000.0 * e;
    }

    private static int hash(int a, int c) {
        int h = a * 0x45D9F3B ^ c * 0x27D4EB2D;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return h & 0x7FFFFFFF;
    }
}
