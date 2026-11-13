package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import tremor.network.TremorWastelandPayload;

/**
 * A script's tool for the proof, never part of play ({@code /tremor depth autopilot jump|run|walk|back}): it goes on
 * the way the player faces until the wave comes, then makes straight for the oil's shaft, sprint-jumping, sprinting,
 * walking, or walking backwards facing the wave, so that a run at the normal tick rate shows how the wave paces itself after a fast player
 * and slow ones.
 */
public final class WastelandPilot {
    private static boolean driving;

    private WastelandPilot() {
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        int mode = tremor.client.depth.DepthClient.hunt().pilot();
        TremorWastelandPayload s = WastelandGround.state();
        boolean on = p != null && !mc.isPaused() && (mode >= 3 && mode <= 6)
                && (s.phase() == TremorWastelandPayload.WAVE || s.phase() == TremorWastelandPayload.CALM);
        if (!on) {
            if (driving) {
                mc.options.keyUp.setDown(false);
                mc.options.keyDown.setDown(false);
                mc.options.keySprint.setDown(false);
                mc.options.keyJump.setDown(false);
                driving = false;
            }
            return;
        }
        driving = true;
        boolean backwards = mode == 5 && s.phase() == TremorWastelandPayload.WAVE;
        mc.options.keyUp.setDown(!backwards);
        mc.options.keyDown.setDown(backwards);
        boolean sprint = mode == 3 || mode == 6;
        mc.options.keySprint.setDown(sprint);
        // Sprint-jumping: the jump held, so it hops again as it lands, the fastest one goes on open ground.
        mc.options.keyJump.setDown(mode == 6 && s.phase() == TremorWastelandPayload.WAVE);
        if (s.phase() == TremorWastelandPayload.CALM) {
            return; // on the way it faces until the wave comes (it comes after some 40 blocks)
        }
        double dx = s.holeX() - p.getX(), dz = s.holeZ() - p.getZ();
        // Walking backwards, it faces the wave: away from the oil.
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)) + (backwards ? 180 : 0);
        float turn = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(p.getYRot() + Math.max(-16, Math.min(16, turn)));
        p.setXRot(p.getXRot() * 0.8f);
        if (!sprint && p.isSprinting()) {
            p.setSprinting(false);
        }
    }
}
