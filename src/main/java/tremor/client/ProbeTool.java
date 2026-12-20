package tremor.client;

import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.InputEvent;
import tremor.item.DebugProbeItem;

/**
 * The debug probe as an operator's multitool on the client ({@link DebugProbeItem}): a right click acts where the
 * player looks (up to {@value #RANGE} blocks), by the mode chosen in its menu ({@link ProbeScreen}), and with no tremor
 * near calls one up there; a right click while sneaking opens the menu; Alt + a left click calls up one more of the
 * kind chosen (a tremor, a stalactite crawler, a listener), Shift + the wheel chooses it (the user: no typing); Alt + a
 * right click copies a report of what is going on there for a bug report ({@link ProbeReport}); a key (unbound at
 * first) hides the panel of the probe or shows it again. Every action is one of the {@code /tremor}
 * commands, run as the player, so the server checks the permission and answers as for a typed command. Main thread
 * only.
 */
public final class ProbeTool {
    /** How far a right click reaches (blocks). */
    static final double RANGE = 192;
    /** Ticks between two actions of a held right click (the game repeats it every 4 ticks). */
    private static final int REPEAT_TICKS = 10;
    /** Hides the panel of the probe, or shows it again where it was, whatever is in hand. */
    static final KeyMapping PANEL = new KeyMapping("key.tremor.probe_panel", InputConstants.UNKNOWN.getValue(),
            "key.categories.tremor");
    /** Held with a left click: one more of the kind chosen (left Alt at first, rebindable: Alt + click on a laptop). */
    public static final KeyMapping ADD = new KeyMapping("key.tremor.probe_add", InputConstants.KEY_LALT,
            "key.categories.tremor");

    /** What a right click does. */
    enum Mode {
        /** The nearest tremor goes there ({@code /tremor goto}). */
        LURE,
        /** A route point ({@code /tremor route add}). */
        ROUTE,
        /** A point where it stops and listens ({@code /tremor route listen}). */
        LISTEN;

        Component label() {
            return Component.translatable("tremor.probe.mode." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** Where the panel of the probe shows, as last asked of the server, which forgets it too when the player leaves. */
    enum Panel {
        /** With the probe in hand ({@code /tremor probe unpin}). */
        HELD("unpin"),
        /** Also without it ({@code /tremor probe pin}). */
        PINNED("pin"),
        /** Not at all ({@code /tremor probe hide}). */
        HIDDEN("hide");

        private final String command;

        Panel(String command) {
            this.command = command;
        }

        Component label() {
            return Component.translatable("tremor.probe.button.panel." + name().toLowerCase(Locale.ROOT));
        }

        Panel next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Who an Alt + left click calls up there; Shift + the wheel turns through them. */
    enum Kind {
        TREMOR("tremor spawn %s add"),
        CRAWLER("tremor crawler spawn %s"),
        LISTENER("tremor listener spawn %s");

        private final String command;

        Kind(String command) {
            this.command = command;
        }

        Component label() {
            return Component.translatable("tremor.probe.kind." + name().toLowerCase(Locale.ROOT));
        }

        Kind turn(int by) {
            int n = values().length;
            return values()[((ordinal() + by) % n + n) % n];
        }
    }

    static Mode mode = Mode.LURE;
    static Kind kind = Kind.TREMOR;
    /** The tremor the commands go to ({@code /tremor probe select}), as last asked; -1: the nearest. */
    static int selected = -1;
    /** The debug views shown ({@code /tremor debug <view> on|off}), as last asked. */
    static final java.util.Set<String> views = new java.util.HashSet<>();
    static Panel panel = Panel.HIDDEN;
    /** Whether the short answers of the server go above the hotbar rather than into the chat (at first they do). */
    static boolean quiet = true;
    /** Where the panel showed before the key hid it. */
    private static Panel shownBefore = Panel.HELD;
    private static long lastUse = Long.MIN_VALUE / 2;

    private ProbeTool() {
    }

    public static void init() {
        DebugProbeItem.onUse = ProbeTool::use;
    }

    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(PANEL);
        event.register(ADD);
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        while (PANEL.consumeClick()) {
            panel(panel == Panel.HIDDEN ? shownBefore : Panel.HIDDEN);
        }
    }

    /** A right click with the probe ({@link DebugProbeItem#onUse}). */
    static void use(boolean sneaking) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        if (now >= lastUse && now - lastUse < REPEAT_TICKS) {
            return;
        }
        lastUse = now;
        if (ADD.isDown()) {
            report(); // Alt + a right click: the report of this moment, not a second later through the menu
            return;
        }
        // The sneak key itself: the player counts as sneaking only from its next tick on.
        if (sneaking || mc.options.keyShift.isDown()) {
            mc.setScreen(new ProbeScreen());
            return;
        }
        String at = aimed(mc, player);
        if (at == null) {
            return;
        }
        if (mode == Mode.LURE && ClientTremor.presence() == null) {
            command("tremor spawn " + at); // no tremor near to lure: one comes up there (the user)
            return;
        }
        command(switch (mode) {
            case LURE -> "tremor goto " + at;
            case ROUTE -> "tremor route add " + at;
            case LISTEN -> "tremor route listen " + at;
        });
    }

    /** The block looked at, as command coordinates; null (and the player told) if there is none in reach. */
    private static String aimed(Minecraft mc, LocalPlayer player) {
        Entity eye = mc.getCameraEntity() != null ? mc.getCameraEntity() : player;
        HitResult hit = eye.pick(RANGE, 1.0F, false);
        if (hit.getType() != HitResult.Type.BLOCK || !(hit instanceof BlockHitResult block)) {
            player.displayClientMessage(Component.translatable("tremor.probe.nothing"), true);
            return null;
        }
        BlockPos pos = block.getBlockPos();
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    /** Whether the player holds the probe in the main hand, no screen open. */
    private static boolean holding(Minecraft mc) {
        return mc.player != null && mc.screen == null
                && mc.player.getMainHandItem().getItem() instanceof DebugProbeItem;
    }

    /** Shift + the wheel with the probe in hand: the kind an Alt + left click calls up, not the hotbar slot. */
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        double delta = event.getScrollDelta();
        if (!holding(mc) || !mc.options.keyShift.isDown() || delta == 0) {
            return;
        }
        event.setCanceled(true);
        kind = kind.turn(delta > 0 ? -1 : 1);
        mc.player.displayClientMessage(Component.translatable("tremor.probe.kind_chosen", kind.label()), true);
    }

    /** Alt + a left click with the probe in hand: one more of the kind chosen where the player looks. */
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || !holding(mc) || !ADD.isDown()) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        String at = aimed(mc, mc.player);
        if (at != null) {
            command(String.format(Locale.ROOT, kind.command, at));
        }
    }

    /** Shows the panel of the probe {@code where} ({@code /tremor probe unpin|pin|hide}). */
    static void panel(Panel where) {
        if (where == Panel.HIDDEN && panel != Panel.HIDDEN) {
            shownBefore = panel;
        }
        panel = where;
        command("tremor probe " + where.command);
    }

    /** Puts the short answers of the server above the hotbar, or back into the chat ({@code /tremor probe quiet}). */
    static void quiet(boolean on) {
        quiet = on;
        command("tremor probe quiet " + (on ? "on" : "off"));
    }

    /** Leaving a world or a server: the panel and the answers as at first, as the server has them then. */
    static void forget() {
        panel = Panel.HIDDEN;
        shownBefore = Panel.HELD;
        quiet = true;
        selected = -1;
        views.clear();
    }

    /** The commands go to tremor {@code instance} from now on; -1: to the nearest. */
    static void select(int instance) {
        selected = instance;
        command("tremor probe select " + (instance < 0 ? "nearest" : Integer.toString(instance)));
    }

    /**
     * The tremor the commands go to turns {@code by} through those the client sees, in the order of their numbers
     * (from the nearest if none was chosen).
     */
    static void turnSelection(int by) {
        List<Integer> seen = new java.util.ArrayList<>();
        for (ClientTremor.RenderState state : ClientTremor.lastStates()) {
            seen.add(state.instance());
        }
        if (seen.isEmpty()) {
            message(Component.translatable("tremor.probe.none_seen"));
            return;
        }
        int current = selected >= 0 && seen.contains(selected) ? selected : seen.get(0);
        java.util.Collections.sort(seen);
        int at = seen.indexOf(current);
        select(seen.get(((at + by) % seen.size() + seen.size()) % seen.size()));
    }

    /** The commands go to the tremor nearest to where the player looks, among those the client sees. */
    static void selectLookedAt() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.Camera camera = mc.gameRenderer.getMainCamera();
        net.minecraft.world.phys.Vec3 eye = camera.getPosition();
        org.joml.Vector3f look = camera.getLookVector();
        int best = -1;
        double bestCos = Math.cos(Math.toRadians(25));
        for (ClientTremor.RenderState state : ClientTremor.lastStates()) {
            tremor.core.math.Vec3 c = state.frame().center();
            double dx = c.x() - eye.x, dy = c.y() - eye.y, dz = c.z() - eye.z;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double cos = length < 1e-6 ? 1 : (dx * look.x() + dy * look.y() + dz * look.z()) / length;
            if (cos > bestCos) {
                bestCos = cos;
                best = state.instance();
            }
        }
        if (best < 0) {
            message(Component.translatable("tremor.probe.none_looked_at"));
            return;
        }
        select(best);
    }

    /** Shows debug view {@code view} or hides it ({@code /tremor debug <view> on|off}). */
    static void toggleView(String view) {
        boolean on = views.add(view);
        if (!on) {
            views.remove(view);
        }
        command("tremor debug " + view + (on ? " on" : " off"));
    }

    /**
     * Autotests only ({@code probe <tab|close|report>}): opens the probe's menu on a tab, closes it, or asks for a
     * report; returns what the report of the run says.
     */
    public static String dev(String what) {
        Minecraft mc = Minecraft.getInstance();
        switch (what) {
            case "close" -> {
                mc.setScreen(null);
                return "probe: menu closed";
            }
            case "report" -> {
                report();
                return "probe: report asked for";
            }
            case "runoff-on", "runoff-off" -> {
                tremor.client.render.OilRide.runOff = what.endsWith("on");
                return "probe: the oil's run-off " + (what.endsWith("on") ? "on" : "off");
            }
            case "ride-on", "ride-off" -> {
                tremor.client.render.OilRide.ride = what.endsWith("on");
                return "probe: the oil rides the copies " + (what.endsWith("on") ? "on" : "off");
            }
            case "reload" -> { // the game's resources reloaded, as F3+T or a change of resource packs does
                mc.reloadResourcePacks();
                return "probe: the resources reloading";
            }
            case "dry-on", "dry-off" -> {
                tremor.client.render.DeformationRenderer.dryPools = what.endsWith("on");
                return "probe: the ground under oil keeps still " + (what.endsWith("on") ? "on" : "off");
            }
            case "blots-hide", "blots-show" -> { // the painted oil not drawn, to tell what else a frame shows
                tremor.client.lair.LairBlots.hidden = what.endsWith("hide");
                return "probe: the painted oil " + (what.endsWith("hide") ? "hidden" : "shown");
            }
            case "shaders-on", "shaders-off" -> { // what a switch of the pack mid-game leaves behind
                return tremor.client.render.ShaderPack.enable(what.endsWith("on"));
            }
            case "copies-pack-ground", "copies-pack-creatures" -> { // the copies under a pack drawn as the ground was
                return tremor.client.render.DeformationRenderer.copiesUnderPack(what.endsWith("creatures"));
            }
            case "raw-on", "raw-off" -> { // the copies' and the creature's vertices written straight or as before (measuring)
                return tremor.client.render.DeformationRenderer.rawVertices(what.endsWith("on"));
            }
            case "states-count" -> { // the tremors' states this client receives, counted from now (the traffic)
                return ClientTremor.countStates();
            }
            case "states" -> {
                return ClientTremor.statesCounted();
            }
            case "strips-on", "strips-off", "strips-check-on", "strips-check-off", "strips-rescan", "strips-status",
                 "strips-log-on", "strips-log-off" -> {
                return tremor.client.render.DeformationRenderer.strips(what.substring("strips-".length()));
            }
            case "bake-bench" -> { // what a copy costs to bake, over the copies drawn now (measuring)
                return tremor.client.render.DeformationRenderer.benchBakes();
            }
            case "copies-light-ground", "copies-light-even" -> { // lit as the ground is, or evenly as before (shots)
                return tremor.client.render.DeformationRenderer.copiesLight(what.endsWith("ground"));
            }
            case "copies-rest-on", "copies-rest-off" -> { // every copy at its block's place, beside the real ground
                return tremor.client.render.DeformationRenderer.copiesRest(what.endsWith("on"));
            }
            case "copies-shade-on", "copies-shade-off" -> { // risen copies eased into their plain look, or as 2.5.1
                return tremor.client.render.DeformationRenderer.copiesShade(what.endsWith("on"));
            }
            case "copies-hide-on", "copies-hide-off" -> { // no copy drawn: the real ground alone (shots)
                return tremor.client.render.DeformationRenderer.copiesHide(what.endsWith("on"));
            }
            case "skin-memo-on", "skin-memo-off" -> { // the skin check by state, or block by block as before (measuring)
                tremor.world.LevelVoxelView.skinMemo = what.endsWith("on");
                return "probe: skin " + (tremor.world.LevelVoxelView.skinMemo ? "by state" : "block by block");
            }
            case "skin-check" -> {
                BlockPos at = mc.player.blockPosition();
                return "probe: skin check: " + new tremor.world.LevelVoxelView(mc.level).checkSkin(at, at.offset(37, -21, -53),
                        at.offset(-301, 9, 117));
            }
            case "peaceful-on", "peaceful-off" -> { // the peaceful rule, off in autotests (TremorSwitch.keptOnPeaceful)
                tremor.TremorSwitch.keptOnPeaceful = what.endsWith("off");
                return "probe: the peaceful rule " + (what.endsWith("on") ? "on" : "off");
            }
            case "blots-on", "blots-off" -> { // lairs made from now on: the oil painted in blots, or oiled stone
                tremor.lair.WorldLairs.blots = what.endsWith("on");
                return "probe: a lair's oil " + (what.endsWith("on") ? "painted in blots" : "as oiled stone");
            }
            case "next" -> {
                turnSelection(1);
                return "probe: commands go to #" + selected;
            }
            default -> {
                if (what.equals("skip-press")) { // the Depth's first frame skipped as if its key were held through
                    return tremor.client.depth.SkipButton.press();
                }
                if (what.startsWith("maw-")) { // the Depth creature's maw at a size, none (0) or its own (own), for a bench
                    String size = what.substring("maw-".length());
                    tremor.core.depth.DepthFilm.maw = size.equals("own") ? -1 : Math.max(0, Math.min(3, Double.parseDouble(size)));
                    if (tremor.core.depth.DepthFilm.maw > 0 && tremor.core.depth.DepthFilm.maw < 1) {
                        tremor.core.depth.DepthFilm.maw = 1;
                    }
                    return "probe: the Depth's maw " + (size.equals("own") ? "its own" : "drawn " + tremor.core.depth.DepthFilm.maw
                            + " times its old opening");
                }
                if (what.startsWith("skip-")) { // the skip button held still at a fill, for stills
                    return tremor.client.depth.SkipButton.dev(what.substring("skip-".length()));
                }
                if (what.startsWith("web-edge-")) { // the web's rectangles drawn out past a face's edges, or not
                    tremor.client.lair.LairVeins.edgeless = what.endsWith("off");
                    tremor.client.lair.WorldLairClient.layVeinsAgain();
                    return "probe: the web over the faces' edges " + (what.endsWith("off") ? "off" : "on");
                }
                if (what.startsWith("hints-")) { // the hints at the spot: all to learn again (films), or all learnt
                    return tremor.client.hint.SpotHints.dev(what.substring("hints-".length()));
                }
                if (what.startsWith("stain-")) { // a lair stain's looks at its ground: as before, or counted (measuring)
                    return tremor.client.lair.LairPaint.dev(what.substring("stain-".length()));
                }
                if (what.startsWith("nestgrab-")) { // a camera standing still a few blocks off for the film of the vine's grab
                    return tremor.client.lair.NestHold.dev(what.substring("nestgrab-".length()));
                }
                if (what.startsWith("hollowcam-")) { // a still camera in the hollow for a film of its tentacles
                    return tremor.client.hollow.parts.HollowWatch.dev(what.substring("hollowcam-".length()));
                }
                if (what.startsWith("strand-")) { // a film's look at a strand across the hollow's way
                    return tremor.client.hollow.parts.TentacleLooks.dev(what.substring("strand-".length()));
                }
                if (what.startsWith("nest-")) { // the caves' main nests drawn or not
                    return tremor.client.lair.LairNests.dev(what.substring("nest-".length()));
                }
                if (what.startsWith("vine-")) { // the web's rare stir, its variants (both by default)
                    return tremor.client.lair.VineStir.dev(what.substring("vine-".length()));
                }
                if (what.startsWith("floor-") || what.startsWith("walls-")) { // the lair web's thickness, for stills
                    if (what.startsWith("floor-")) {
                        tremor.core.lair.LairWeb.floor = Integer.parseInt(what.substring("floor-".length()));
                    } else {
                        tremor.core.lair.LairWeb.wallLeast = what.equals("walls-today") ? 0.25 : 0;
                    }
                    tremor.client.lair.WorldLairClient.layVeinsAgain();
                    return "probe: lair web floor " + tremor.core.lair.LairWeb.floor + ", walls' least "
                            + tremor.core.lair.LairWeb.wallLeast;
                }
                if (what.startsWith("advancements")) { // the advancement screen on the mod's tab, for stills
                    return tremor.client.dev.AdvancementView.show(what);
                }
                if (what.startsWith("lang-")) { // the game's language, for stills in both
                    return tremor.client.dev.AdvancementView.lang(what.substring("lang-".length()));
                }
                if (what.startsWith("glimpse-")) { // a still of the debug screen's glimpse n, held 3 s
                    int n = Integer.parseInt(what.substring("glimpse-".length()));
                    DebugScramble.force(n, 3000);
                    return "probe: glimpse " + n;
                }
                ProbeScreen.Tab tab = ProbeScreen.Tab.valueOf(what.toUpperCase(Locale.ROOT));
                ProbeScreen.open(tab);
                return "probe: menu on " + tab.name().toLowerCase(Locale.ROOT);
            }
        }
    }

    private static void message(Component text) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(text, true);
        }
    }

    /**
     * Asks the server for its part of a report ({@code /tremor probe report}); its answer comes back as a
     * {@link tremor.network.TremorReportPayload}, to which {@link ProbeReport} adds what the client knows and copies
     * the whole.
     */
    static void report() {
        ProbeReport.asked();
        command("tremor probe report");
    }

    /** Runs {@code /command} as the player. */
    static void command(String command) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.connection.sendCommand(command);
        }
    }
}
