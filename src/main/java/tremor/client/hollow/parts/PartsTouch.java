package tremor.client.hollow.parts;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.PartRules;

/**
 * The blocks of a grip's tentacles, and of the cords to the doors when the switch draws them, as this client's player
 * meets them (the owner, 2026-11-28: «в сплетения которые объемные из произвольных блоков игрок тоже не может
 * "заглянуть" и они может тоже слегка отталкивают но не мешают проходить в проходах в 1 блок и на полу не мешают»):
 * one beside a block on a wall (or on a heart's side) is kept off it straight out from that face, as far as the block
 * stands out, so that neither they nor their eyes come into it (the lair's grip is soft the same way:
 * {@code tremor.client.lair.GripTouch}). Never along the way and never into the rock across it, so a passage a block
 * wide stays passable; never by a block on the floor (walked over) or on the roof. Nothing of it is the server's.
 * Main thread.
 */
public final class PartsTouch {
    private PartsTouch() {
    }

    /** Each tick, after the player has moved: out from the faces of the blocks they have come into. */
    public static void onPlayerTickPost(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof LocalPlayer player) || player.isSpectator() || player.noPhysics
                || PartsRenderer.SEEN.isEmpty()) {
            return;
        }
        AABB box = player.getBoundingBox();
        double[] out = new double[6];
        for (HollowPart part : PartsRenderer.SEEN) {
            PartsRenderer.Built built = PartsRenderer.BUILT.get(part.getId());
            if (built == null || built.chain == null || part.isRemoved() || part.level() != player.level()
                    || part.gone() && part.kind() != HollowPart.PLATE // withering away (a trap's stays)
                    || !part.geom().getBoolean("tentacle") && !EventLooks.door(player.clientLevel, part)) {
                continue;
            }
            PartRules.keepOff(built.chain, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, out);
        }
        double px = out[5] - out[4], pz = out[3] - out[2];
        if (px == 0 && pz == 0) {
            return;
        }
        // Never into the rock: only as far as the blocks round the player leave room for.
        for (int k = 0; !player.level().noCollision(player, box.move(px, 0, pz)); k++) {
            if (k == 3) {
                return;
            }
            px /= 2;
            pz /= 2;
        }
        player.setPos(player.getX() + px, player.getY(), player.getZ() + pz);
        Vec3 v = player.getDeltaMovement();
        // Its motion into the face pushed off from is gone (it does not give); along the way it is the player's own.
        player.setDeltaMovement(px != 0 && v.x * px < 0 ? 0 : v.x, v.y, pz != 0 && v.z * pz < 0 ? 0 : v.z);
    }
}
