package tremor.hollow.parts;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.block.TremorBlocks;
import tremor.core.lair.NestDrag;

/**
 * One part of the hollow's events as an entity ({@link HollowParts} lays them as a mock, {@code tremor.hollow.events}
 * in a level): a boil at a cord's end ({@link #BUD}), the plug it holds shut ({@link #PLUG}), the cord of an ear that
 * hears ({@link #EAR}: the ear itself is a block), a plate on the floor ({@link #PLATE}), what holds a heart while the
 * boils round it are whole ({@link #HOLD}: nothing of it is drawn), the cord between twin hearts ({@link #TWIN}), a
 * tentacle standing across the way ({@link #TENTACLE}: struck through by the vine's grab's rule, {@link #cut}). What
 * it is, of which family of the look, where it lies and what it leads to are told once ({@link #GEOM}); what has
 * happened to it is told as game times ({@link #T0}, {@link #T1}), strokes taken ({@link #HITS}) and a thing it
 * swallows ({@link #ITEM}), from which every client draws it as it stands
 * ({@code tremor.client.hollow.parts.PartsRenderer}): nothing of it is drawn by the game itself. A boil is struck as an
 * entity is (a stroke of the hand each); a plug is solid as a boat is while it is shut. Not saved.
 */
public final class HollowPart extends Entity {
    public static final int BUD = 0, PLUG = 1, EAR = 2, PLATE = 3, HOLD = 4, TWIN = 5, TENTACLE = 6;

    static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> FAMILY = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    /** A boil's cord's family: not always its boil's (the owner's pick, 2026-11-27: the boil of the web family). */
    static final EntityDataAccessor<Integer> CORD = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    /**
     * Strokes taken (a hold: boils burst round its heart); the game time of the last one (a plug: when it began to
     * shut again; an ear: when its last signal set out; a plate: since when it is pressed; twins: since when one is
     * broken); the game time it burst, let go, opened or died ({@link #NEVER}: not yet).
     */
    static final EntityDataAccessor<Integer> HITS = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> T0 = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> T1 = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    /** What a plate swallows now (empty: nothing), since {@link #T1}. */
    static final EntityDataAccessor<ItemStack> ITEM = SynchedEntityData.defineId(HollowPart.class,
            EntityDataSerializers.ITEM_STACK);
    /**
     * Where it lies and what it leads to. A boil: {@code face} (the face of rock it sits on,
     * {@link SurfacePath#face}), {@code cu, cv} (its middle there, texels), {@code cord} (the faces its cord runs
     * over), {@code ex, ey, ez} (where the cord ends), {@code length} (the cord's, blocks), {@code target} (the id of
     * what the cord holds), {@code self} (a knot: it bursts by itself, it is not struck), {@code seed}. An ear and a
     * plate: the same for their cords ({@code face} the floor under the ear's block, the plate's own face). A plug:
     * {@code cells} ({@code x, y, z} of each open cell of the way's section it shuts), {@code way} (the side the way
     * runs toward), {@code seed}. A hold: {@code heart} (its block), {@code holds} (boils to burst). Twins: the cord's.
     * A tentacle: {@code c0..c11} (its line, four points of a Bezier from its root to its tip), {@code root, tip} (its
     * lumps' size there), {@code cut} (how far up it from the root it is cut through, blocks), {@code cx, cy, cz} (that
     * point), {@code x0..z1} (the box it stops a player with while it stands), {@code way} (the side the way runs
     * toward), {@code seed}.
     */
    static final EntityDataAccessor<CompoundTag> GEOM = SynchedEntityData.defineId(HollowPart.class,
            EntityDataSerializers.COMPOUND_TAG);
    public static final int NEVER = PartRules.NEVER;
    /** A boil has let go of what its cord held (once). */
    private boolean released;
    /** Each player's last stroke at a tentacle that counted (game time): one in {@link NestDrag#GAP} ticks at the most. */
    private static final java.util.Map<java.util.UUID, Long> STRUCK = new java.util.HashMap<>();

    public HollowPart(EntityType<? extends HollowPart> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        noCulling = true; // in the rock: occlusion mods (EntityCulling) would neither draw nor tick it
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(KIND, BUD);
        builder.define(FAMILY, 0);
        builder.define(CORD, 0);
        builder.define(HITS, 0);
        builder.define(T0, NEVER);
        builder.define(T1, NEVER);
        builder.define(ITEM, ItemStack.EMPTY);
        builder.define(GEOM, new CompoundTag());
    }

    /** Makes it what it is, at {@code at}. */
    public void set(int kind, int family, CompoundTag geom, Vec3 at) {
        entityData.set(KIND, kind);
        entityData.set(FAMILY, family);
        entityData.set(GEOM, geom);
        setPos(at);
        setBoundingBox(makeBoundingBox());
    }

    public int kind() {
        return entityData.get(KIND);
    }

    public int family() {
        return entityData.get(FAMILY);
    }

    public int cordFamily() {
        return entityData.get(CORD);
    }

    public void cordFamily(int family) {
        entityData.set(CORD, family);
    }

    public CompoundTag geom() {
        return entityData.get(GEOM);
    }

    public int hits() {
        return entityData.get(HITS);
    }

    /** Ticks since its last stroke (its last signal, since it is pressed...), and since it burst or opened (huge: never). */
    public double sinceHit(double now) {
        return now - entityData.get(T0);
    }

    public double sinceGone(double now) {
        return now - entityData.get(T1);
    }

    public boolean gone() {
        return entityData.get(T1) != NEVER;
    }

    /** Whether its {@link #T0} moment has come (a signal set out, a plate pressed, a twin broken). */
    public boolean since() {
        return entityData.get(T0) != NEVER;
    }

    /** What a plate swallows now. */
    public ItemStack item() {
        return entityData.get(ITEM);
    }

    /** A plug's opening at {@code now} ({@link PartRules#plugOpen}): ticks of it, negative while shut. */
    public double openTicks(double now) {
        return PartRules.plugOpen(now, entityData.get(T1), entityData.get(T0));
    }

    /** A hold's heart. */
    public BlockPos heart() {
        return BlockPos.of(geom().getLong("heart"));
    }

    // ---- what happens to it (server) ----

    /** A stroke at a boil: it flinches; the last one bursts it, and the slack sets out along its cord. */
    public void strike() {
        if (kind() != BUD || gone() || !(level() instanceof ServerLevel level)) {
            return;
        }
        int now = (int) level.getGameTime(), hits = hits() + 1;
        entityData.set(HITS, hits);
        entityData.set(T0, now);
        boolean burst = hits >= blows();
        Vec3 at = position();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.LAIR_VEIN.get().defaultBlockState()),
                at.x, at.y, at.z, burst ? 26 : 7, 0.12, 0.12, 0.12, 0.08);
        level.playSound(null, at.x, at.y, at.z, burst ? SoundEvents.SCULK_BLOCK_BREAK : SoundEvents.SCULK_BLOCK_HIT,
                SoundSource.HOSTILE, burst ? 1.0f : 0.8f, burst ? 0.7f : 0.9f + 0.15f * hits);
        if (burst) {
            entityData.set(T1, now);
        }
        tremor.Tremor.LOGGER.info("Hollow parts: the boil took stroke {} of {} at game time {}{}", hits, blows(),
                now, burst ? " and burst" : "");
    }

    /**
     * A stroke of {@code player} at a tentacle standing across the way (event 10), by the vine's grab's rule
     * ({@link NestDrag#strike}: shears, a sword or an axe through in three strokes, anything else in eight; one player's
     * strokes {@link NestDrag#GAP} ticks apart at the closest): it is gashed at its cut and jolts; the stroke that takes it
     * through cuts it there ({@link #T1}). Heard as a boil's stroke is; the last as the grab's tentacle torn through.
     */
    public void cut(Player player) {
        if (kind() != TENTACLE || gone() || player.isSpectator() || !(level() instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        Long last = STRUCK.get(player.getUUID());
        if (last != null && now >= last && now < last + NestDrag.GAP) {
            return;
        }
        STRUCK.put(player.getUUID(), now);
        ItemStack hand = player.getMainHandItem();
        // As tremor.lair.MainNests#strike tells a tool from a hand.
        boolean tool = hand.is(net.neoforged.neoforge.common.Tags.Items.TOOLS_SHEAR)
                || hand.is(net.minecraft.tags.ItemTags.SWORDS) || hand.is(net.minecraft.tags.ItemTags.AXES);
        int hits = NestDrag.strike(hits(), tool);
        entityData.set(HITS, hits);
        entityData.set(T0, (int) now);
        boolean through = hits >= NestDrag.THROUGH;
        CompoundTag geom = geom();
        // Bits of flesh fly where the stroke landed, from in the tentacle (not off its box's face, into the eyes); the
        // last one tears it through at its cut.
        AABB box = getBoundingBox();
        Vec3 eye = player.getEyePosition(), hit = box.clip(eye, eye.add(player.getViewVector(1).scale(8))).orElse(box.getCenter());
        hit = new Vec3((hit.x + box.getCenter().x) / 2, hit.y, (hit.z + box.getCenter().z) / 2);
        if (through) {
            hit = new Vec3(geom.getDouble("cx"), geom.getDouble("cy"), geom.getDouble("cz"));
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.LAIR_VEIN.get().defaultBlockState()),
                hit.x, hit.y, hit.z, through ? 20 : 5, 0.08, 0.1, 0.08, 0.05);
        if (through) {
            entityData.set(T1, (int) now);
            level.playSound(null, hit.x, hit.y, hit.z, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 1.0f, 0.8f);
        } else {
            level.playSound(null, hit.x, hit.y, hit.z, SoundEvents.SCULK_BLOCK_HIT, SoundSource.HOSTILE, 0.8f,
                    0.9f + 0.4f * hits / NestDrag.THROUGH);
        }
        tremor.Tremor.LOGGER.info("Hollow parts: {} strikes the tentacle at {} with {}: {} of {}{}",
                player.getGameProfile().getName(), String.format(java.util.Locale.ROOT, "%.1f %.1f %.1f", getX(), getY(),
                        getZ()), tool ? hand.getItem() : "a bare hand", hits, NestDrag.THROUGH, through ? ", cut through" : "");
    }

    /** A knot bursts by itself (a signal came to it): as the last stroke, with nobody striking. */
    public void burst() {
        if (kind() == BUD && !gone()) {
            entityData.set(HITS, blows() - 1);
            strike();
        }
    }

    /** The blows a boil takes to burst: its own ({@code hits}, event 1's), else the parts' three. */
    public int blows() {
        CompoundTag geom = geom();
        return geom.contains("hits") ? geom.getInt("hits") : PartRules.BURST_HITS;
    }

    /**
     * Twins: one of them broken ({@code which}: 1 the heart {@code a}, 2 the twin {@code b}), the count running from
     * now; 0: none broken, no count.
     */
    public void countdown(int which) {
        entityData.set(HITS, which);
        entityData.set(T0, which > 0 ? (int) level().getGameTime() : NEVER);
    }

    /** Twins: which of them is broken (1 the heart {@code a}, 2 the twin {@code b}; 0 none). */
    public int brokenTwin() {
        return kind() == TWIN ? hits() : 0;
    }

    /** Twins: the seconds left for the other one at {@code now} (negative: no count running). */
    public double secondsLeft(double now) {
        return kind() == TWIN && since() && !gone() ? Math.max(0, geom().getDouble("seconds") - sinceHit(now) / 20) : -1;
    }

    /**
     * A plug opens, now: it withers away from its middle out (shutting, it opens again from as far as it had shut).
     * A hold: one more of its boils has burst; the last lets its heart go.
     */
    public void open() {
        int now = (int) level().getGameTime();
        if (kind() == HOLD && !gone()) {
            int hits = hits() + 1;
            entityData.set(HITS, hits);
            // A tentacle's tip peels off the heart as the slack reaches it.
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.HONEY_BLOCK_BREAK, SoundSource.HOSTILE, 0.9f, 0.6f);
            if (hits >= geom().getInt("holds")) {
                entityData.set(T1, now);
            }
            return;
        }
        if (kind() != PLUG) {
            return;
        }
        if (geom().contains("holds") && openTicks(now) < 0) {
            int hits = hits() + 1; // held by several boils (event 1): it opens with the last
            entityData.set(HITS, hits);
            if (hits < geom().getInt("holds")) {
                return;
            }
        }
        double open = openTicks(now);
        boolean shutting = entityData.get(T0) != NEVER && entityData.get(T0) >= entityData.get(T1);
        if (open < 0 || shutting) {
            entityData.set(T1, now - (int) Math.max(0, Math.round(open)));
            entityData.set(T0, NEVER);
            Vec3 at = position();
            level().playSound(null, at.x, at.y, at.z, SoundEvents.SCULK_BLOCK_SPREAD, SoundSource.HOSTILE, 1.0f, 0.6f);
            // Its flesh peeling apart: the sculk alone is lost under the hollow's hum.
            level().playSound(null, at.x, at.y, at.z, SoundEvents.HONEY_BLOCK_STEP, SoundSource.HOSTILE, 1.0f, 0.5f);
        }
    }

    /** A plug stands wide open from now on, as if it had opened long ago (a throat laid open). */
    public void opened() {
        entityData.set(T1, (int) level().getGameTime() - 100);
        entityData.set(T0, NEVER);
    }

    /** A plug that is open or opening shuts again, now, from its rim inward. */
    public void shut() {
        int now = (int) level().getGameTime();
        if (kind() != PLUG || openTicks(now) < 0 || entityData.get(T0) >= entityData.get(T1)) {
            return;
        }
        entityData.set(T0, now);
        Vec3 at = position();
        level().playSound(null, at.x, at.y, at.z, SoundEvents.SCULK_BLOCK_CHARGE, SoundSource.HOSTILE, 1.0f, 0.5f);
        // A wet clench from all sides: the sculk alone is lost under the hollow's hum.
        level().playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_BREAK, SoundSource.HOSTILE, 0.6f, 0.5f);
    }

    /** An ear's signal sets out along its cord, a plate is pressed or let go, twins begin or stop counting: {@link #T0}. */
    public void mark(boolean on) {
        entityData.set(T0, on ? (int) level().getGameTime() : NEVER);
    }

    /** It died (an ear whose block was broken), let go (twins both broken): {@link #T1}, now. */
    public void end() {
        if (!gone()) {
            entityData.set(T1, (int) level().getGameTime());
        }
    }

    /** A plate begins to swallow {@code stack} (a single one is shown), now. */
    /** An ear: its feelers cut ({@code tremor.hollow.events.FeelerRules}, two bits a feeler). */
    public void feelers(int cut) {
        entityData.set(HITS, cut);
    }

    /** A trap: a thing lies on it through its build-up ({@link #swallow} once its jaws meet on it; empty: taken away). */
    public void lay(ItemStack stack) {
        entityData.set(ITEM, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
    }

    public void swallow(ItemStack stack) {
        entityData.set(ITEM, stack.copyWithCount(1));
        entityData.set(T1, (int) level().getGameTime());
        entityData.set(HITS, hits() + 1);
    }

    /** Whole again, as laid (for a film's next take). */
    public void mend() {
        entityData.set(HITS, 0);
        entityData.set(T0, NEVER);
        entityData.set(T1, NEVER);
        released = false;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || kind() != BUD || !gone() || released) {
            return;
        }
        // Burst: once the slack has run its cord's length, what the cord held lets go (once).
        CompoundTag geom = geom();
        if (sinceGone(level().getGameTime()) >= PartRules.BURST_TICKS + geom.getDouble("length") / PartRules.SLACK_SPEED * 20) {
            released = true;
            if (geom.contains("target") && level().getEntity(geom.getInt("target")) instanceof HollowPart held) {
                held.open();
            }
        }
    }

    // ---- its box ----

    @Override
    protected AABB makeBoundingBox() {
        if (entityData == null) {
            return super.makeBoundingBox(); // still being made
        }
        CompoundTag geom = geom();
        if (kind() == PLUG && geom.contains("cells")) {
            int[] cells = geom.getIntArray("cells");
            int way = geom.getInt("way");
            AABB box = null;
            for (int i = 0; i + 2 < cells.length; i += 3) {
                AABB cell = new AABB(cells[i], cells[i + 1], cells[i + 2], cells[i] + 1, cells[i + 1] + 1, cells[i + 2] + 1);
                box = box == null ? cell : box.minmax(cell);
            }
            // Along the way, as far as its blocks reach and the camera's near plane past them: the eye of one pressed
            // against it stays outside (a veil of small blocks with its own blocks behind it: as thick as it is drawn).
            double out = geom.getBoolean("veil") ? -PartRules.PLUG_THIN : PartRules.PLUG_HALF - 0.5;
            return box == null ? super.makeBoundingBox() : box.inflate(Math.abs(SurfacePath.DX[way]) * out, 0,
                    Math.abs(SurfacePath.DZ[way]) * out);
        }
        if (kind() == TENTACLE && geom.contains("x0")) {
            return new AABB(geom.getDouble("x0"), geom.getDouble("y0"), geom.getDouble("z0"), geom.getDouble("x1"),
                    geom.getDouble("y1"), geom.getDouble("z1"));
        }
        if (kind() == BUD && geom.contains("face")) {
            int side = SurfacePath.side(geom.getLong("face"));
            double out = PartRules.BUD_OUT / 2, half = PartRules.BUD_HALF;
            double x = getX() + SurfacePath.DX[side] * out, y = getY() + SurfacePath.DY[side] * out;
            double z = getZ() + SurfacePath.DZ[side] * out;
            return new AABB(x - (SurfacePath.DX[side] != 0 ? out : half), y - (SurfacePath.DY[side] != 0 ? out : half),
                    z - (SurfacePath.DZ[side] != 0 ? out : half), x + (SurfacePath.DX[side] != 0 ? out : half),
                    y + (SurfacePath.DY[side] != 0 ? out : half), z + (SurfacePath.DZ[side] != 0 ? out : half));
        }
        return super.makeBoundingBox();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (entityData != null && (GEOM.equals(key) || KIND.equals(key))) {
            setBoundingBox(makeBoundingBox());
        }
    }

    /**
     * A boil is struck while it is whole (a knot is not: it bursts by itself), a tentacle while it stands; a plug is in
     * the way until it has withered open, a tentacle until it is cut through.
     */
    @Override
    public boolean isPickable() {
        return kind() == BUD && !gone() && !geom().getBoolean("self") || kind() == TENTACLE && !gone();
    }

    @Override
    public boolean canBeCollidedWith() {
        return kind() == PLUG ? !(openTicks(level().getGameTime()) > PartRules.PLUG_PASS)
                : kind() == TENTACLE ? !gone() : kind() == BUD && !gone() && !geom().getBoolean("soft");
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof Player player && !level().isClientSide) {
            if (isPickable()) {
                tremor.item.ToolWear.strike(player); // wears as on a mob
            }
            if (kind() == TENTACLE) {
                cut(player);
            } else {
                strike();
            }
        }
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
