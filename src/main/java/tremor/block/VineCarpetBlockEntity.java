package tremor.block;

import java.util.Map;
import java.util.WeakHashMap;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.level.BlockEvent;

/**
 * What a carpet of the lair's vine ({@link VineCarpetBlock}) keeps for its clients, which draw its strands
 * ({@code tremor.client.lair.VineCarpets}): when it was laid (they grow in from then), and how many times blocks near it
 * changed ({@link #version}): its clients work its strands out again only then, never on a timer (the owner,
 * 2026-11-25: «это наверное очень тяжелая механика так как путь импульса и адаптация к окружению планируется
 * динамическая»). The server keeps where its level's carpets are by section, and a block changed within {@link #NEAR}
 * of one tells that one's clients.
 */
public final class VineCarpetBlockEntity extends BlockEntity {
    /** A block changed this near a carpet (blocks along each axis) changes what its strands lie on. */
    public static final int NEAR = 9;
    /** The carpets of each level by section ({@link SectionPos#asLong}), their blocks' {@link BlockPos#asLong}. */
    private static final Map<Level, Long2ObjectOpenHashMap<LongOpenHashSet>> LAID = new WeakHashMap<>();

    private long placedAt = Long.MIN_VALUE;
    private int version;
    /** Its clients' drawing of it, kept with it (client only). */
    public Object look;
    /** Let go with its chunk, not broken: its strands go with it, not dying away (client only). */
    public boolean unloaded;

    public VineCarpetBlockEntity(BlockPos pos, BlockState state) {
        super(TremorBlocks.LAIR_VINE_ENTITY.get(), pos, state);
    }

    /** The game time it was laid. */
    public long placedAt() {
        return placedAt;
    }

    /** How many times blocks near it changed since it was laid ({@link #changed}). */
    public int version() {
        return version;
    }

    /**
     * Put into its level: laid now, if it was not loaded with its time (its clients: till the server's word of it
     * comes). Here and not in {@link #onLoad}, which the game calls a tick later, after the server has already sent the
     * new carpet to its clients: they took its time as unset and drew nothing of its strands till a block near it
     * changed (the owner, 2026-12-06: «почему то при ставки лозы как настила надо обновить блок рядом чтоб увидеть
     * распространение»).
     */
    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (placedAt == Long.MIN_VALUE) {
            placedAt = level.getGameTime();
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null) {
            return;
        }
        if (level.isClientSide) {
            tremor.client.lair.VineCarpets.laid(this);
        } else {
            LAID.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>())
                    .computeIfAbsent(SectionPos.asLong(worldPosition), k -> new LongOpenHashSet()).add(worldPosition.asLong());
        }
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        unloaded = true;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level == null) {
            return;
        }
        if (level.isClientSide) {
            tremor.client.lair.VineCarpets.gone(this);
        } else {
            var sections = LAID.get(level);
            LongOpenHashSet laid = sections == null ? null : sections.get(SectionPos.asLong(worldPosition));
            if (laid != null && laid.remove(worldPosition.asLong()) && laid.isEmpty()) {
                sections.remove(SectionPos.asLong(worldPosition));
            }
        }
    }

    /** A block was set with its neighbours told (the game's own notice of it): the carpets near are drawn anew. */
    public static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            changed(level, event.getPos());
        }
    }

    /** A block changed at {@code pos}: each carpet within {@link #NEAR} of it has its clients work its strands out anew. */
    public static void changed(ServerLevel level, BlockPos pos) {
        var sections = LAID.get(level);
        if (sections == null || sections.isEmpty()) {
            return;
        }
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        for (int sx = (x - NEAR) >> 4; sx <= (x + NEAR) >> 4; sx++) {
            for (int sy = (y - NEAR) >> 4; sy <= (y + NEAR) >> 4; sy++) {
                for (int sz = (z - NEAR) >> 4; sz <= (z + NEAR) >> 4; sz++) {
                    LongOpenHashSet laid = sections.get(SectionPos.asLong(sx, sy, sz));
                    if (laid == null) {
                        continue;
                    }
                    for (long at : laid.toLongArray()) {
                        int px = BlockPos.getX(at), py = BlockPos.getY(at), pz = BlockPos.getZ(at);
                        if (Math.abs(px - x) <= NEAR && Math.abs(py - y) <= NEAR && Math.abs(pz - z) <= NEAR
                                && level.getBlockEntity(BlockPos.of(at)) instanceof VineCarpetBlockEntity carpet) {
                            carpet.version++;
                            carpet.setChanged();
                            level.sendBlockUpdated(carpet.worldPosition, carpet.getBlockState(), carpet.getBlockState(),
                                    Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("placedAt")) {
            placedAt = tag.getLong("placedAt");
        }
        version = tag.getInt("version");
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putLong("placedAt", placedAt);
        tag.putInt("version", version);
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    /** The box its strands may lie in, as its clients draw them (1.20.1: the block entity's own, not its renderer's). */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        return tremor.client.lair.VineCarpets.box(this);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
