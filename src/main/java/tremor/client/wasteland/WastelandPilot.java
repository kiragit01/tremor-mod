package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import tremor.network.TremorWastelandPayload;

/**
 * A script's tool for the proof, never part of play ({@code /tremor depth autopilot run|walk}): it goes on the way
 * the player faces until the wave comes, then runs straight for the oil's shaft, sprinting or walking, so that a run
 * at the normal tick rate shows how the wave paces itself after a fast player and a slow one.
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
        boolean on = p != null && !mc.isPaused() && (mode == 3 || mode == 4)
                && (s.phase() == TremorWastelandPayload.WAVE || s.phase() == TremorWastelandPayload.CALM);
        if (!on) {
            if (driving) {
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
                driving = false;
            }
            return;
        }
        driving = true;
        mc.options.keyUp.setDown(true);
        mc.options.keySprint.setDown(mode == 3);
        if (s.phase() == TremorWastelandPayload.CALM) {
            return; // on the way it faces until the wave comes (it comes after some 40 blocks)
        }
        double dx = s.holeX() - p.getX(), dz = s.holeZ() - p.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float turn = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(p.getYRot() + Math.max(-16, Math.min(16, turn)));
        p.setXRot(p.getXRot() * 0.8f);
        if (mode == 4 && p.isSprinting()) {
            p.setSprinting(false);
        }
    }
}
