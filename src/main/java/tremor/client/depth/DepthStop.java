package tremor.client.depth;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import tremor.core.depth.DepthTunnels;

/**
 * The first meeting with the oil, on this player's own client (the server stops their run's time: {@code
 * tremor.depth.Depth#firstMeeting}): what they see of it slows to a stop with the run, and they with it. They do not
 * move, and stay as they swam (the meeting's stretch is a tunnel one cell high, {@link DepthTunnels#MEET}: there is no
 * room to stand up); the view turns a little only, braking softly toward the edge of a cone round the oil that shuts
 * the way, so it can be looked at and lit, which closes in as time slows (to {@value #CONE} degrees once it stands, but
 * never narrower than where the view looks: it is never pulled) and opens again as it comes back; the hints' ring at
 * the oil says to hold the lamp meanwhile ({@link DepthHints}). Nothing here is the server's: it never moves their body
 * nor turns their view.
 */
public final class DepthStop {
    /** How far the view turns from the oil (degrees) once time stands, braking softly. */
    static final double CONE = 14;
    /** How often the line is told again while time stands (ticks): the game's own line fades after three seconds. */
    private static final int PROMPT_EVERY = 40;
    /** How far time has slowed before the line is told (well on its way, so it reads as the stop's). */
    private static final double PROMPT_FROM = 0.3;

    private static boolean held;
    /** The cone's middle (toward the oil, else where the view looked as time began to stop), and the view a frame ago. */
    private static float centreYaw, centrePitch, lastYaw, lastPitch;
    /** Where the view looks off the cone's middle (degrees: yaw, pitch). */
    private static double offYaw, offPitch;
    private static int promptTicks;
    /** Whether the lamp has been shone since time began to stop: then the line is not told again. */
    private static boolean shone;
    /** The ticks this run's time has lost on this client (the server's own count, near enough). */
    private static double lag;
    /** The pace of time at the player's last tick. */
    private static double lastPace = 1;

    private DepthStop() {
    }

    /** How far time stands for this player now: 0 running as ever, 1 stopped (the server's, eased there). */
    public static double stopped() {
        return DepthClient.here() ? Mth.clamp(DepthClient.oil().stopped(), 0, 1) : 0;
    }

    /** The pace of what this player sees of their run: 1 as ever, 0 stopped. */
    public static double pace() {
        return 1 - stopped();
    }

    /**
     * The middle of the first meeting's oil where it shuts the way (its plug's face, fully out: it is out long before
     * the player comes, it wakes as they are in the lamp room), in the world; null if this run has no first meeting.
     */
    static Vec3 oil() {
        DepthTunnels t = DepthClient.state().tunnels() >= 0 ? DepthClient.tunnels() : null;
        if (t == null || t.meeting() == null) {
            return null;
        }
        long face = new tremor.core.depth.DepthBar(t, t.meeting()).faceCell();
        double[] w = DepthClient.tunnelPoint(DepthTunnels.a(face) + 0.5, DepthTunnels.b(face) + 0.5, DepthTunnels.k(face) + 0.5);
        return new Vec3(w[0], w[1], w[2]);
    }

    /**
     * This player's run's own time on their client, in ticks: the game's less what the first meeting has held back,
     * for what the client alone times (the oil's cells swelling in, its front's lumps).
     */
    public static double ticks(net.minecraft.world.level.Level level, float partialTick) {
        return level.getGameTime() - lag + partialTick * pace();
    }

    /**
     * The game's time in ticks for what the server times by the game's ticks (its stains: put off tick by tick while
     * time stands, so between ticks they must not run on either).
     */
    public static double gameTicks(net.minecraft.world.level.Level level, float partialTick) {
        return level.getGameTime() + partialTick * pace();
    }

    /**
     * The view while time stands, each frame after the mouse has turned it: the turn kept within the cone, braking
     * softly toward its edge (inward it turns freely); the cone is as wide as time is slow ({@value #CONE} degrees over
     * how far it stands), but never narrower than where the view already looks, so it never pulls the view in. The
     * rotation is the player's own, so what they see and where the lamp shines stay one.
     */
    public static void onRenderFrame(net.minecraftforge.event.TickEvent.RenderTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        double s = stopped();
        if (p == null || s <= 0 || tremor.client.Subject.replayCamera(p)) {
            held = false;
            return;
        }
        if (!held) {
            held = true;
            centreYaw = lastYaw = p.getYRot();
            centrePitch = lastPitch = p.getXRot();
            Vec3 oil = oil();
            if (oil != null) {
                // Round the oil: as wide as the view is off it (below), so it is not pulled there either.
                Vec3 d = oil.subtract(p.getEyePosition());
                centreYaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                centrePitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
            }
            offYaw = Mth.wrapDegrees(lastYaw - centreYaw);
            offPitch = lastPitch - centrePitch;
        }
        double cone = Math.max(CONE / Math.max(1e-3, s), Math.hypot(offYaw, offPitch));
        double dYaw = Mth.wrapDegrees(p.getYRot() - lastYaw), dPitch = p.getXRot() - lastPitch;
        double[] off = tremor.core.depth.DepthStill.brake(offYaw, offPitch, dYaw, dPitch, cone);
        offYaw = off[0];
        offPitch = Mth.clamp(centrePitch + off[1], -90, 90) - centrePitch;
        float yaw = (float) (centreYaw + offYaw), pitch = (float) (centrePitch + offPitch);
        // As the game's own turn does it: the last tick's rotation moved by as much, so nothing between ticks jumps.
        p.yRotO += yaw - p.getYRot();
        p.xRotO += pitch - p.getXRot();
        p.setYRot(yaw);
        p.setXRot(pitch);
        lastYaw = yaw;
        lastPitch = pitch;
    }

    /** They do not swim while time stands: the keys' pull eased off with time's pace, none once it stands. */
    public static void onMovementInput(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        double pace = pace();
        if (pace >= 1 || !(event.getEntity() instanceof LocalPlayer)
                || tremor.client.Subject.replayCamera(event.getEntity())) {
            return;
        }
        event.getInput().forwardImpulse *= (float) pace;
        event.getInput().leftImpulse *= (float) pace;
        if (pace < 0.5) {
            event.getInput().jumping = false;
            event.getInput().shiftKeyDown = false;
        }
    }

    /**
     * Their body slows with time as their keys' pull does: its speed is taken down tick by tick by as much as time's
     * pace has fallen, so that what they swim each tick is what they would at full pace times the pace, and they come
     * to rest with it, smoothly (and set off again from rest as it comes back).
     */
    public static void onPlayerTickPre(net.minecraftforge.event.TickEvent.PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.START || !(event.player instanceof LocalPlayer player)
                || tremor.client.Subject.replayCamera(player)) {
            return;
        }
        double pace = pace();
        if (pace < 1) {
            player.setDeltaMovement(pace <= 0 ? Vec3.ZERO
                    : player.getDeltaMovement().scale(Math.min(4, pace / Math.max(lastPace, 1e-3))));
        }
        lastPace = pace;
    }

    /**
     * This run's lost time counted as the server counts it, and while time stands and the lamp is not yet shone, the
     * line that says to hold it kept on screen, only for one who has turned the hints off: the hints show the ring at
     * the oil in its place ({@link DepthHints}; the owner, 2026-12-06, on the line: «это тоже как-то дешево
     * выглядит»), and nobody is left in stopped time without a word.
     */
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!DepthClient.here()) {
            lag = 0;
        } else if (!mc.isPaused()) {
            lag += stopped();
        }
        if (stopped() <= 0) {
            shone = false;
        }
        shone |= stopped() > 0 && DepthClient.oil().uv();
        if (mc.player == null || mc.isPaused() || stopped() < PROMPT_FROM || shone || tremor.client.hint.SpotHints.on()) {
            promptTicks = 0;
            return;
        }
        if (promptTicks-- <= 0) {
            prompt(mc);
            promptTicks = PROMPT_EVERY;
        }
    }

    /**
     * The first meeting's line for one with the hints off: the line the game shows when the lamp is first taken, naming
     * the player's own key for it ({@code tremor.depth.uv_hint}).
     */
    static void prompt(Minecraft mc) {
        mc.gui.setOverlayMessage(Component.translatable("tremor.depth.uv_hint", Component.keybind("key.attack")),
                false);
    }
}
