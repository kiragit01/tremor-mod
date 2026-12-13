package tremor.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge 1.20.1, the client only ({@code tremor.mixins.json}): every block the client sees become another, the server's
 * word of one or of many and the player's own guess alike (each goes through {@code setBlocksDirty} once its chunk holds
 * the new block), is told to the lairs' stains on the ground, which look at their ground again only then
 * ({@link tremor.client.lair.LairPaint#onBlockChanged}). NeoForge hears of it by its event of a section of blocks built
 * again ({@code AddSectionGeometryEvent}), which Forge 47 lacks. The target is named by both its names, the dev game's
 * and the players' (SRG), so no refmap is needed. The config is not required: should another mod have taken the method
 * away, the game still starts (the error in its log), only the stains no longer hear of blocks changed one by one.
 */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    @Inject(method = {"setBlocksDirty", "m_6550_"}, at = @At("HEAD"), remap = false)
    private void tremor$blockChanged(BlockPos pos, BlockState was, BlockState now, CallbackInfo info) {
        tremor.client.lair.LairPaint.onBlockChanged((ClientLevel) (Object) this, pos);
    }
}
