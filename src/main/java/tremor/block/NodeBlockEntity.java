package tremor.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.core.behavior.TrapRules;
import tremor.core.lair.LairRules;
import tremor.network.TremorLairPayload;
import tremor.sound.TremorSounds;

/**
 * What a {@link NodeBlock} holds: how many tremors, by mass ({@value #HELD}, saved with the chunk and carried by its
 * item when it is dug out with Silk Touch). It shows how full it is round the node: its oil, drawn by the clients as
 * a pool of the lairs' kind ({@link TremorLairPayload}, stage 0: one continuous ragged stain of the oil's black on the
 * ground, spreading and drawing back evenly over {@value #POOL_TICKS} ticks), and cracks (vanilla's, kept up by the
 * beat) in the ground blocks round it, a random order of them by {@link TrapRules#crack}. A command that replaces the
 * block empties it first ({@link Clearable}), so it does not burst.
 */
public final class NodeBlockEntity extends BlockEntity implements Clearable {
    static final String HELD = "Held";
    /** The oil spreads or draws back to a new reach over this long (ticks). */
    private static final int POOL_TICKS = 100;
    /** Players this near are told of its oil (blocks). */
    private static final double POOL_TRACK = 96;
    /** The oil and the cracks are sent again this often at most (ticks): the clients forget cracks after 20 s. */
    private static final int REFRESH_TICKS = 40;
    /** The cracks are looked for this far round (blocks across), and this far up and down from the node. */
    private static final int CRACK_REACH = 5, CRACK_UP = 2, CRACK_DOWN = 2;
    private static final int CRACK_SPAN = 2 * CRACK_REACH + 1;
    /** Cracks on the clients are keyed by a breaker: one per block round a node, far from any entity's id. */
    private static final int BREAKER = -0x79000000;
    /** Its heartbeat is heard at most this often (ticks): the beat of a full node comes faster than the sound lasts. */
    private static final int HEARTBEAT_TICKS = 10;

    private int held;
    /** Dug out with Silk Touch: it goes whole into its item, nothing bursts. Not saved. */
    boolean carried;
    /**
     * Overfull, it is bursting ({@code tremor.awakening.NodeBurst}): so many of those it holds are out by now; -1: it is
     * not. Not saved: left before its end, it begins anew.
     */
    private int out = -1;
    /** How far its oil reaches: from {@code r0} at {@code t0} to {@code r1} at {@code t1}. Not saved. */
    private double r0, r1;
    private long t0, t1;
    /**
     * Halved, so that "now less it" does not overflow: a node just loaded is heard and shows its oil and cracks on its
     * first beat.
     */
    private long refreshedAt = Long.MIN_VALUE / 2;
    private long heardAt = Long.MIN_VALUE / 2;
    /** Which blocks round it the clients were told are cracked ({@link #CRACK_SPAN} squared of them). */
    private final java.util.BitSet cracked = new java.util.BitSet();

    public NodeBlockEntity(BlockPos pos, BlockState state) {
        super(TremorBlocks.NODE_ENTITY.get(), pos, state);
    }

    /**
     * Come (set down, or its chunk loaded): the lair's vine carpets whose strands come near it carry its signal
     * ({@link VineCarpetBlock}).
     */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) {
            tremor.client.lair.VineCarpets.nodeCame(this);
        }
    }

    /** Gone: the carpets that carried its signal carry none. */
    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && level.isClientSide) {
            tremor.client.lair.VineCarpets.nodeGone(this);
        }
    }

    /** How many tremors it holds, by mass. */
    public int held() {
        return held;
    }

    /** It holds {@code held} now (a catch, a spill, a command): its look and its comparator follow. */
    public void setHeld(int held) {
        this.held = Math.max(0, held);
        setChanged();
        changed();
    }

    /** Its look and its comparator follow what it holds; the oil starts to spread or draw back to its new reach. */
    void changed() {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        BlockState state = getBlockState();
        int fill = TrapRules.stage(held - Math.max(0, out), NodeBlock.capacity());
        if (state.hasProperty(NodeBlock.FILL) && state.getValue(NodeBlock.FILL) != fill) {
            server.setBlock(worldPosition, state.setValue(NodeBlock.FILL, fill), Block.UPDATE_ALL);
        }
        server.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        if (!bursting()) {
            refresh(server);
        }
    }

    /** Whether it is bursting: nothing digs it out any more, nothing is caught by it. */
    public boolean bursting() {
        return out >= 0;
    }

    /** It begins to burst (told on both sides). */
    public void bursts() {
        out = 0;
    }

    /** Bursting, it lets one go with every beat: it looks the emptier for it. */
    public void letsGo() {
        out++;
        changed();
    }

    /** One beat (its block's scheduled tick): heard, crumbs jump off the ground round it; the oil and cracks kept up. */
    void beat(ServerLevel level, RandomSource random) {
        if (bursting()) {
            return; // its beats are the burst's
        }
        if (held > NodeBlock.capacity()) {
            tremor.awakening.NodeBurst.begin(level, this);
            return;
        }
        long now = level.getGameTime();
        int fill = TrapRules.stage(held, NodeBlock.capacity());
        if (fill > 0 && now - heardAt >= HEARTBEAT_TICKS) {
            heardAt = now;
            level.playSound(null, worldPosition, TremorSounds.NODE_BEAT.get(), SoundSource.BLOCKS, 0.35f + 0.12f * fill,
                    0.6f + 0.08f * fill);
        }
        for (int i = 0; i < fill; i++) {
            int dx = random.nextInt(5) - 2, dz = random.nextInt(5) - 2;
            BlockPos at = top(level, worldPosition.getX() + dx, worldPosition.getZ() + dz);
            if (at != null && (dx != 0 || dz != 0)) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(at)),
                        at.getX() + random.nextDouble(), at.getY() + 1.02, at.getZ() + random.nextDouble(), 1, 0, 0, 0,
                        0.05);
            }
        }
        if (now - refreshedAt >= REFRESH_TICKS) {
            refresh(level);
        }
    }

    /** Its oil is drawn into it over {@code ticks}, and stays in. */
    public void drawIn(ServerLevel level, int ticks) {
        long now = level.getGameTime();
        r0 = LairRules.radiusAt(r0, t0, r1, t1, now);
        r1 = 0;
        t0 = now;
        t1 = now + ticks;
        double x = worldPosition.getX() + 0.5, z = worldPosition.getZ() + 0.5;
        PacketDistributor.sendToPlayersNear(level, null, x, worldPosition.getY(), z, POOL_TRACK,
                new TremorLairPayload(TremorLairPayload.STATE, poolId(), x, worldPosition.getY() - 2, z,
                        worldPosition.asLong() ^ level.getSeed(), (float) r0, t0, (float) r1, t1, 0, 0, 0));
    }

    /** The oil sent to the players near, the cracks set as how full it is says. */
    private void refresh(ServerLevel level) {
        long now = level.getGameTime();
        refreshedAt = now;
        double reach = TrapRules.poolRadius(held, NodeBlock.capacity());
        if (reach != r1) { // what it holds changed, or it was loaded (the reach is not saved): it spreads anew
            r0 = LairRules.radiusAt(r0, t0, r1, t1, now);
            r1 = reach;
            t0 = now;
            t1 = now + POOL_TICKS;
        }
        double x = worldPosition.getX() + 0.5, z = worldPosition.getZ() + 0.5;
        // Its middle column is followed down from 2 over this to the first ground with nothing solid over it: the node
        // itself (a thumper on it is no ground), so the oil never climbs the thumper and the geophone.
        PacketDistributor.sendToPlayersNear(level, null, x, worldPosition.getY(), z, POOL_TRACK,
                new TremorLairPayload(TremorLairPayload.STATE, poolId(), x, worldPosition.getY() - 2, z,
                        worldPosition.asLong() ^ level.getSeed(), (float) r0, t0, (float) r1, t1, 0, 0, 0));
        double share = held / (double) NodeBlock.capacity();
        int hash = Long.hashCode(worldPosition.asLong() * 0x9E3779B97F4A7C15L);
        for (int dx = -CRACK_REACH; dx <= CRACK_REACH; dx++) {
            for (int dz = -CRACK_REACH; dz <= CRACK_REACH; dz++) {
                int i = (dx + CRACK_REACH) * CRACK_SPAN + dz + CRACK_REACH;
                BlockPos at = dx == 0 && dz == 0 ? null : top(level, worldPosition.getX() + dx, worldPosition.getZ() + dz);
                double chance = ((hash ^ i * 0x45D9F3B) * 0x27D4EB2D >>> 8 & 0xFFFF) / 65536.0;
                int stage = at == null ? -1 : TrapRules.crack(share, Math.hypot(dx, dz)
                        + 0.5 * Math.abs(at.getY() - worldPosition.getY()), chance);
                if (stage >= 0 || cracked.get(i)) {
                    level.destroyBlockProgress(breaker(i), at != null ? at : worldPosition.offset(dx, 0, dz), stage);
                    cracked.set(i, stage >= 0);
                }
            }
        }
    }

    /**
     * It is gone: its cracks heal, its oil draws back, and unless it was carried off it bursts with what it holds
     * ({@code tremor.entity.Traps#burst}).
     */
    void gone(ServerLevel level, boolean burst) {
        for (int i = cracked.nextSetBit(0); i >= 0; i = cracked.nextSetBit(i + 1)) {
            int dx = i / CRACK_SPAN - CRACK_REACH, dz = i % CRACK_SPAN - CRACK_REACH;
            BlockPos at = top(level, worldPosition.getX() + dx, worldPosition.getZ() + dz);
            level.destroyBlockProgress(breaker(i), at != null ? at : worldPosition.offset(dx, 0, dz), -1);
        }
        cracked.clear();
        long now = level.getGameTime();
        r0 = LairRules.radiusAt(r0, t0, r1, t1, now);
        r1 = 0;
        t0 = now;
        t1 = now + POOL_TICKS / 2;
        refreshedAt = now;
        double x = worldPosition.getX() + 0.5, z = worldPosition.getZ() + 0.5;
        // shortcut: the clients keep a node's drawn-back pool (nothing to draw) until they leave the level.
        PacketDistributor.sendToPlayersNear(level, null, x, worldPosition.getY(), z, POOL_TRACK,
                new TremorLairPayload(TremorLairPayload.STATE, poolId(), x, worldPosition.getY() - 2, z,
                        worldPosition.asLong() ^ level.getSeed(), (float) r0, t0, (float) r1, t1, 0, 0, 0));
        if (burst && held > 0) {
            int was = held;
            held = 0; // carried off, it keeps them: its drop is made after this (NodeBlock.playerDestroy)
            tremor.entity.Traps.burst(level, worldPosition, was);
        }
    }

    /** The topmost whole block with nothing whole over it in column x, z, from 2 over the node to 2 under it. */
    private BlockPos top(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, worldPosition.getY() + CRACK_UP + 1, z);
        boolean open = !level.getBlockState(pos).isCollisionShapeFullBlock(level, pos);
        for (int y = worldPosition.getY() + CRACK_UP; y >= worldPosition.getY() - CRACK_DOWN; y--) {
            pos.setY(y);
            boolean whole = level.getBlockState(pos).isCollisionShapeFullBlock(level, pos);
            if (whole && open) {
                return pos.immutable();
            }
            open = !whole;
        }
        return null;
    }

    private int poolId() {
        return Integer.MIN_VALUE + (Long.hashCode(worldPosition.asLong()) & 0x3FFFFFFF);
    }

    private int breaker(int i) {
        return BREAKER - (Long.hashCode(worldPosition.asLong()) & 0xFFFF) * 128 - i;
    }

    @Override
    public void clearContent() {
        held = 0;
        setChanged();
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        held = Math.max(0, tag.getInt(HELD));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(HELD, held);
    }
}
