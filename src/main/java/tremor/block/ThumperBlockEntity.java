package tremor.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import tremor.core.behavior.TrapRules;

/**
 * When a thumper's last stroke began ({@link ThumperBlock}): kept with it and sent to the clients, which draw its collar
 * from it ({@code tremor.client.ThumperRenderer}) and click its ratchet while the collar lifts. A client that loads the
 * chunk mid-stroke gets it too, so the collar shows where it is.
 */
public final class ThumperBlockEntity extends BlockEntity {
    /** Long before any stroke: the collar lies at rest. */
    private static final long NEVER = Long.MIN_VALUE / 2;
    private long stroke = NEVER;
    /** Since when it has beaten on without a break, and when it last called a tremor up ({@link TrapRules#CALL_AFTER}). */
    private long since = NEVER, called = NEVER;

    public ThumperBlockEntity(BlockPos pos, BlockState state) {
        super(TremorBlocks.THUMPER_ENTITY.get(), pos, state);
    }

    /** The game time its last stroke began. */
    public long stroke() {
        return stroke;
    }

    /** A stroke begins now; the clients near are told. */
    void begin(long gameTime) {
        if (gameTime - stroke > ThumperBlock.STRIKE_TICKS + TrapRules.CALL_GAP) {
            since = gameTime; // it had stopped: a new beating on
        }
        stroke = gameTime;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Whether, beating on since {@link #since}, it calls a tremor up now; if so, the call is counted. */
    boolean calls(long gameTime) {
        if (gameTime - since < TrapRules.CALL_AFTER || gameTime - called < TrapRules.CALL_EVERY) {
            return false;
        }
        called = gameTime;
        setChanged();
        return true;
    }

    /** On the client, every tick: the ratchet, a quiet click every few ticks of the lift, low, higher each tooth. */
    void click() {
        long t = level.getGameTime() - stroke;
        if (t >= 0 && t < TrapRules.LIFT && t % TrapRules.CLICK == 0) {
            level.playLocalSound(worldPosition, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 0.25f,
                    0.5f + 0.4f * t / TrapRules.LIFT, false);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        stroke = tag.contains("stroke") ? tag.getLong("stroke") : NEVER;
        since = tag.contains("since") ? tag.getLong("since") : NEVER;
        called = tag.contains("called") ? tag.getLong("called") : NEVER;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("stroke", stroke);
        tag.putLong("since", since);
        tag.putLong("called", called);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
