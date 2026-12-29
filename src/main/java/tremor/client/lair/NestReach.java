package tremor.client.lair;

import java.lang.invoke.MethodHandleProxies;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Random;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestDrag;
import tremor.core.lair.NestHand;
import tremor.core.lair.NestHeart;
import tremor.core.lair.PetalFold;
import tremor.core.lair.TulipShape.Lump;
import tremor.network.TremorNestHeartPayload;
import tremor.network.TremorNestStrikePayload;
import tremor.network.TremorNetwork;
import tremor.sound.TremorSounds;

/**
 * A hand down a main nest's mouth for its heart ({@link NestHand}) as this client shows it. The attack or the use key
 * pressed with the heart in the crosshair down the open mouth: the player's own arm, the very one the game
 * draws in the view (with something in the main hand the other one, up from under the view, and the main hand goes on
 * holding it), goes from where it rests over the rim and down on the heart; the heart gives by jerks, drawn out on
 * strands of its flesh between it and the petals that part one by one; torn out it comes up before the eyes, beats there a
 * few times more, dries and crumbles, or, theirs to keep, is taken away whole. Let go before, the arm comes back and the
 * heart sinks. Their own hand answers the key at once, the server ({@code tremor.lair.NestHands}) only confirms it: the
 * times told are the same rules'. Everything drawn comes of a few numbers eased each frame ({@link Hand}), so that whatever
 * is told, nothing jumps. The camera only leans in a little over the rim, along its own way to the heart; no look is turned.
 * Render thread.
 */
final class NestReach {
    /** Its heart comes this far out of its bed before it tears (blocks); a hair between it and the hand's end. */
    static final float DRAWS = 0.46F, HAIR = 0.003F;
    /** The eye leans in as the arm goes down until it is this near the heart's bed (blocks), over so many ticks, back over so many. */
    private static final double LEANS = 1.22, LEANS_IN = 9, LEANS_BACK = 12;
    /** Ticks: the arm back out of the cup; the heart up before the eyes; its pace sinking back; crumbled away. */
    private static final double BACK = 8, UP = 10, SINKS = 3, CRUMBS = 18;
    /** The server not heard of after this long (ticks), the hand comes back out: it took no hold there. */
    private static final int UNHEARD = 12;
    /** It lets go once its owner is this far from the nest's middle (blocks; as the server) or looks this far from the heart (cosine). */
    private static final double NEAR = 1.9, ASIDE = 0.5;
    /** The arm over the rim before it goes down into the cup, this far back along its way (blocks). */
    private static final float OVER = 0.65F;
    /** The strands the heart hangs on: how many, the lumps of each and their size; what stays on it of one that parted (blocks). */
    private static final int STRANDS = 7, LUMPS = 7;
    private static final double THICK = 0.1, STUB = 0.16;
    /** Its colour dried, as the dead tulip's. */
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};

    /** The hand at a nest's heart as this client has it, kept with the nest's first strand. */
    static final class Hand {
        /** Whose it is (an entity id), what it does since when (client time) as drawn; the same as last told. */
        int who = -1, does = NestHand.NONE, toldWho = -1, told = NestHand.NONE;
        /** It is their off arm: the main hand holds something; the heart it tore out is theirs to keep. */
        boolean off, kept;
        double since;
        long toldSince = Long.MIN_VALUE;
        /** When the pull at the heart began and how long it went on (ticks): which of its strands have parted, and when. */
        double pullAt, pulled;
        /**
         * Eased, 0..1 each: the arm down in the cup, the heart out of its bed, the hand closed on it, brought up before the
         * eyes, the petals shut on the arm, the eye leant in, the free arm raised to strike them.
         */
        double arm, out, grip, up, fist, lean, free;
        /** Caught: how far the petals are struck through ({@link NestDrag#THROUGH}), when this client last saw them struck, as told. */
        int pried;
        double priedAt = Double.NEGATIVE_INFINITY;
        long priedTold = Long.MIN_VALUE;
        /** How far out the heart was as the hand last had it; how far its beat has run ahead (ticks); when last eased. */
        double had, hurried, at = Double.NaN;
        /** Half the heart's lit lump as last drawn (blocks). */
        double half = 0.17;
        /**
         * Where all is this frame, from the nest's middle on its floor: the hand's end and the arm's turn (its own y runs
         * from the shoulder to the hand), the heart's middle and turn; how the heart lies in the hand.
         */
        final Vector3f end = new Vector3f(), heart = new Vector3f();
        final Quaternionf turn = new Quaternionf(), lies = new Quaternionf(), held = new Quaternionf();
        /** How its player's body stands bent over the nest, seen from outside ({@link NestBent}); null: seen from their own eyes. */
        NestBent.Stance stance;
        /** Where the heart began to crumble or, kept, was gone, from the nest's middle (null: not yet), and its turn there. */
        Vector3f fell;
        final Quaternionf fellTurn = new Quaternionf();

        /** Whether its heart is not simply lying in its bed. */
        boolean moves() {
            return does != NestHand.TORN && (out > 1e-3 || grip > 0);
        }

        private void does(int what, double at) {
            if (what == NestHand.PULLS) {
                this.at = pullAt = at; // eased from now: nothing of it was drawn till here
                pulled = up = 0;
            } else if (what == NestHand.NONE) {
                out = grip = up = 0; // the nest grown back, its heart in it again
            }
            does = what;
            since = at;
            fell = null;
            kept = false;
        }
    }

    /** The nest this client's own hand is in, and its lair (null: none); whether the server has said so. */
    private static LairNests.Nest mine;
    private static WorldLairClient.Known mineIn;
    private static boolean heard;
    /** Which keys were down at the end of the last tick; the one that holds the hand in: it does nothing else till let go of, the hand done or not. */
    private static boolean useDown, attackDown;
    private static KeyMapping with;
    /** The field of view the world is drawn with (degrees), how much wider the arm is drawn at rest for it ({@link #rest}). */
    private static double fov = 70;
    private static float wide = 1;
    /**
     * What the hand holds whose arm is in the cup is out of the view (0..1, eased): what the off hand held as its arm went,
     * or something taken in the main hand while its arm was in: that arm goes out of the view, the thing comes in with it.
     * With Punchy it is that arm, whatever it holds ({@link #sunk}); so is a bare one once it has torn the heart out, as the
     * dark closes in on the hands ({@link tremor.client.echo.EchoView}).
     */
    private static double dip;
    /** Whether Punchy is there and has been told of {@link #sunk}. */
    static final boolean PUNCHY = punchy();
    /** Where the camera was put leaning this frame. */
    private static Vec3 leant;
    /** From the camera's own frame (x to the right, z behind it) to the world: 1.20.1's camera tells its turn the other way round. */
    private static final Quaternionf view = new Quaternionf();

    private NestReach() {
    }

    // ---- what it does: the key, what the server tells ----

    /**
     * The attack or the use key: pressed anew on the heart down the open mouth of a calm nest, the hand goes in; while it is
     * in, the keys do nothing else (caught, a blow is one at the petals: {@link NestHold#onInteraction}).
     */
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        boolean attack = event.isAttack();
        if (!attack && !event.isUseItem() || mc.player == null || mc.level == null) {
            return;
        }
        KeyMapping key = attack ? mc.options.keyAttack : mc.options.keyUse;
        int does = mine == null ? NestHand.LEAVES : mine.hand.does;
        if (key == with || does == NestHand.PULLS || does == NestHand.TORN || !attack && does != NestHand.LEAVES) {
            if (does == NestHand.PULLS) {
                with = key; // let go of and pressed again: it holds on
            }
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if ((attack ? attackDown : useDown) || WorldLairClient.KNOWN.isEmpty() || mc.player.isSpectator()) {
            return;
        }
        NestHold.Aim aim = NestHold.aim(mc);
        if (aim == null || aim.tentacle() != NestDrag.HEART || aim.nest().tulip.shown() > 0.1 || NestHold.blocked(mc, aim.distance())) {
            return;
        }
        LairNests.Nest nest = aim.nest();
        double now = mc.level.getGameTime();
        if (!NestHeart.bare(nest.breath(now), MainNest.anger(nest.anger, nest.angerAt, now), false)
                || across(aim.known(), nest, mc.player) > NestHand.RIM + 0.1) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        mine = nest;
        mineIn = aim.known();
        heard = false;
        with = key;
        nest.hand.who = mc.player.getId();
        nest.hand.off = !mc.player.getMainHandItem().isEmpty();
        nest.hand.does(NestHand.PULLS, now);
        tell(mc, nest.hand.off ? 3 : 2);
    }

    /** Each tick of their own hand: the key told while it is held; let go of, or no longer able to hold on, it comes out. */
    static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        useDown = mc.options.keyUse.isDown();
        attackDown = mc.options.keyAttack.isDown();
        if (with != null && !with.isDown()) {
            with = null;
        }
        if (mine == null) {
            return;
        }
        if (mc.player == null || mc.level == null || mineIn.level != mc.level) {
            reset();
            return;
        }
        Hand h = mine.hand;
        double now = mc.level.getGameTime();
        if (h.does == NestHand.PULLS) {
            Vec3 heart = middle(mineIn, mine).add(h.heart.x, h.heart.y, h.heart.z);
            boolean aside = heart.subtract(mc.player.getEyePosition()).normalize().dot(mc.player.getViewVector(1)) < ASIDE;
            // Let go of at once, it still goes down on the heart and only then comes back: one sees what it is for.
            if (with == null && now - h.since > NestHand.REACH || aside || !mc.player.isAlive()
                    || !h.off && !mc.player.getMainHandItem().isEmpty()
                    || across(mineIn, mine, mc.player) > NEAR || !heard && now - h.since > UNHEARD) {
                h.does(NestHand.LEAVES, now);
                tell(mc, 0);
            } else if (mc.player.tickCount % 2 == 0) {
                tell(mc, 1);
            }
        }
        if (h.arm <= 0 && dip <= 0 && h.does != NestHand.PULLS && h.does != NestHand.CAUGHT && (h.does != NestHand.TORN || now - h.since > NestHand.CRUMBLES)) {
            mine = null; // the arm is at rest again: the game draws it on
        }
    }

    private static void tell(Minecraft mc, int key) {
        if (mc.getConnection() != null) {
            TremorNetwork.sendToServer(new TremorNestStrikePayload(NestHold.id(mineIn), mine.cave, 0, NestDrag.HAND, key));
        }
    }

    /**
     * The server tells of the hand at {@code first}'s heart. Their own hand is ahead of it: what it already does is not
     * begun anew, a pull already let go of does not begin again.
     */
    static void told(WorldLairClient.Known known, LairNests.Nest first, TremorNestHeartPayload p, double now) {
        Hand h = first.hand;
        h.pried = p.pried();
        if (p.priedAt() != h.priedTold) {
            h.priedTold = p.priedAt();
            h.priedAt = p.priedAt() == Long.MIN_VALUE ? Double.NEGATIVE_INFINITY : now;
        }
        int does = p.handDoes() & ~(NestHand.OFF | NestHand.KEPT);
        if (p.hand() == h.toldWho && does == h.told && p.handSince() == h.toldSince) {
            return; // told for another reason
        }
        h.toldWho = p.hand();
        h.told = does;
        h.toldSince = p.handSince();
        if (first == mine && Minecraft.getInstance().player != null && p.hand() == Minecraft.getInstance().player.getId()) {
            heard = true;
            if (h.told == NestHand.PULLS || h.told == h.does) {
                return;
            }
        }
        h.who = p.hand();
        h.off = (p.handDoes() & NestHand.OFF) != 0;
        h.does(h.told, now - p.handSince() > 10 ? p.handSince() : now);
        h.kept = (p.handDoes() & NestHand.KEPT) != 0;
    }

    /** Leaving a world: no hand is anywhere. */
    static void reset() {
        mine = null;
        mineIn = null;
        with = null;
        dip = 0;
    }

    private static double across(WorldLairClient.Known known, LairNests.Nest nest, LocalPlayer player) {
        Vec3 m = middle(known, nest);
        return Math.hypot(player.getX() - m.x, player.getZ() - m.z);
    }

    private static Vec3 middle(WorldLairClient.Known known, LairNests.Nest nest) {
        return new Vec3(known.x + nest.at[0] + 0.5, known.y + nest.at[1], known.z + nest.at[2] + 0.5);
    }

    // ---- where all is, each frame ----

    /** Whether their own arm is drawn here in place of the game's: their hand at a nest, seen from their own eyes. */
    static boolean shown() {
        Minecraft mc = Minecraft.getInstance();
        return mine != null && mine.hand.arm > 0 && mc.player != null && mc.options.getCameraType().isFirstPerson()
                && mc.getCameraEntity() == mc.player;
    }

    /** Whether that arm is their main one, and Punchy, too old to be told ({@link #sunk}), would draw its own beside it. */
    static boolean shownMain() {
        return shown() && !mine.hand.off && !PUNCHY;
    }

    /** Which side the arm at a nest is on: 1 the right, -1 the left. */
    static float side(Hand h, AbstractClientPlayer p) {
        return p.getMainArm() == HumanoidArm.RIGHT != h.off ? 1 : -1;
    }

    /** The hand whose arm it is. */
    private static InteractionHand its(Hand h) {
        return h.off ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    /** The view's own width this frame: 1.20.1 asks for it before it sets the camera up. */
    static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) {
            fov = event.getFOV();
        }
    }

    /**
     * Their own hand in the first person view: eased on, the eye leant in over the rim along its way to the heart, the arm
     * and the heart placed by the camera as it stands then.
     */
    static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mine == null || mine.tulip == null || mc.player == null || mc.level == null
                || !mc.options.getCameraType().isFirstPerson() || mc.getCameraEntity() != mc.player) {
            return;
        }
        Camera camera = event.getCamera();
        view.rotationYXZ(Mth.PI - event.getYaw() * Mth.DEG_TO_RAD, -event.getPitch() * Mth.DEG_TO_RAD, -event.getRoll() * Mth.DEG_TO_RAD);
        Vec3 m = middle(mineIn, mine);
        Hand h = mine.hand;
        double now = mc.level.getGameTime() + event.getPartialTick();
        if (h.at == now && camera.getPosition().equals(leant)) {
            return; // asked twice in a frame
        }
        dip = toward(dip, h.arm > 0 && (PUNCHY || h.does == NestHand.TORN || !mc.player.getItemInHand(its(h)).isEmpty()) ? 1 : 0,
                Mth.clamp(now - h.at, 0, 5) / 4);
        ease(mine, m, now);
        Vec3 way = m.add(0, tremor.core.lair.TulipShape.HEART_UP, 0).subtract(camera.getPosition());
        double in = Math.max(0, way.length() - LEANS) * NestHold.smooth(h.lean);
        if (in > 0) {
            NestHold.place(camera, camera.getPosition().add(way.normalize().scale(in)));
        }
        leant = camera.getPosition();
        place(mine, camera.getPosition().subtract(m).toVector3f(), view, mc.player, (float) event.getPartialTick());
    }

    /** The hand at the heart of {@code first}'s nest, its middle at {@code m}, as it stands now: once a frame. */
    static void frame(LairNests.Nest first, Vec3 m, double now, float pt) {
        Hand h = first.hand;
        if (h.does == NestHand.NONE && h.arm <= 0 && h.out <= 0 || first == mine && shown() || Math.abs(h.at - now) < 1e-3) {
            return; // or placed this frame already: by their own view, or by the body as it was drawn
        }
        ease(first, m, now);
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(h.who) instanceof AbstractClientPlayer p) {
            NestBent.place(first, m, p, pt);
        }
    }

    private static void ease(LairNests.Nest first, Vec3 m, double now) {
        Hand h = first.hand;
        double dt = Double.isNaN(h.at) ? 1e3 : Mth.clamp(now - h.at, 0, 5), t = now - h.since, was = t - dt;
        h.at = now;
        boolean pulls = h.does == NestHand.PULLS, caught = h.does == NestHand.CAUGHT, torn = h.does == NestHand.TORN;
        boolean has = pulls || torn && t < (h.kept ? NestHand.GONE : NestHand.CRUMBLES);
        if (pulls) { // not torn before the server says so
            h.pulled = Math.min(now - h.pullAt, NestHand.TEARS - 0.5);
        } else if (torn) {
            h.pulled = NestHand.TEARS + t;
        }
        h.arm = toward(h.arm, has || caught || torn && t < NestHand.GONE ? 1 : 0, dt / (has || caught ? NestHand.REACH : BACK));
        h.grip = toward(h.grip, has && (torn || h.arm > 0.8) || caught ? 1 : 0, dt / (has ? 2.5 : 4));
        h.up = torn ? toward(h.up, 1, dt / UP) : h.arm <= 0 ? 0 : h.up;
        h.fist = toward(h.fist, caught ? 1 : 0, dt / (caught ? 2.5 : 8));
        h.free = toward(h.free, caught ? 1 : 0, dt / 5);
        h.lean = toward(h.lean, pulls || caught ? 1 : 0, dt / (pulls || caught ? LEANS_IN : LEANS_BACK));
        h.out += ((torn ? 1 : pulls ? NestHand.drawn(h.pulled) : 0) - h.out) * (1 - Math.exp(-dt / (has ? 0.5 : SINKS)));
        if (!has && h.out < 1e-3) {
            h.out = 0;
        }
        if (has || caught) { // caught with it, the hand is drawn in after the heart sinking back, up to the forearm
            h.had = h.out;
        }
        h.hurried += dt * 1.5 * h.grip; // it beats faster in the hand
        if (torn && dt < 5) {
            for (int b : NestHand.BEATS) {
                if (was < b && t >= b) {
                    sound(m, h, TremorSounds.LAIR_HEART_BEAT.get(), 0.6F, 1.6F - 0.008F * b);
                }
            }
            if (!h.kept && was < NestHand.CRUMBLES && t >= NestHand.CRUMBLES) {
                sound(m, h, TremorSounds.CRAWLER_CRACKLE.get(), 0.5F, 0.7F);
            }
        }
    }

    private static void sound(Vec3 m, Hand h, SoundEvent sound, float volume, float pitch) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            level.playLocalSound(m.x + h.heart.x, m.y + h.heart.y, m.z + h.heart.z, sound, SoundSource.HOSTILE, volume, pitch, false);
        }
    }

    private static double toward(double was, double to, double by) {
        return was + Mth.clamp(to - was, -by, by);
    }

    /**
     * Places the arm of {@code p} and the heart, the eyes at {@code eye} (from the nest's middle) looking as {@code view}
     * turns: from the arm at rest, as the game holds it in the view, over the rim and down along its own way from the
     * shoulder, the hand's end on the heart's face; the heart drawn up that way, then up before the eyes; kept, down out of
     * the view.
     */
    private static void place(LairNests.Nest first, Vector3f eye, Quaternionf view, AbstractClientPlayer p, float pt) {
        Hand h = first.hand;
        float f = side(h, p), c = across(p, f);
        float a = (float) NestHold.smooth(h.arm), u = (float) NestHold.smooth(h.up);
        // Caught, it is the other arm that strikes. The off arm rests under the view, and either with Punchy, whose arms rest elsewhere.
        Matrix4f rest = rest(p, f, pt, h.off ? 0 : p.getAttackAnim(pt) * (1 - a), h.off || PUNCHY ? 1 : dip);
        Vector3f from = rest.transformPosition(c, 10 / 16F, 0, new Vector3f());
        Vector3f way = from.sub(rest.transformPosition(c, -2 / 16F, 0, new Vector3f()), new Vector3f()).normalize();
        Quaternionf turn = rest.getNormalizedRotation(new Quaternionf()).premul(view);
        view.transform(way);
        view.transform(from).add(eye);
        Vector3f shoulder = view.transform(new Vector3f(f * Mth.lerp(u, 0.55F, 0.45F), Mth.lerp(u, -0.50F, -0.75F),
                Mth.lerp(u, 0.05F, -0.15F))).add(eye);
        Lump l = first.tulip.core.get(0);
        Vector3f bed = new Vector3f((float) l.x(), (float) l.y(), (float) l.z()), up = shoulder.sub(bed, new Vector3f()).normalize();
        Vector3f heart = new Vector3f(bed).fma(DRAWS * (float) h.had, up)
                .lerp(view.transform(new Vector3f(f * 0.10F, -0.10F - 1.4F * (float) taken(h), -0.80F)).add(eye), u);
        Vector3f along = heart.sub(shoulder, new Vector3f()).normalize();
        float half = (float) h.half + HAIR;
        Vector3f to = new Vector3f(heart).fma(-half, along), over = new Vector3f(to).fma(-OVER, along);
        h.end.set(from).mul((1 - a) * (1 - a)).fma(2 * a * (1 - a), over).fma(a * a, to);
        Vector3f dir = new Vector3f(way).lerp(along, a).normalize();
        h.turn.rotationTo(way, dir).mul(turn);
        h.stance = null;
        settle(h, l, bed, up, dir, half);
        wide = Mth.lerp(a, (float) (Math.tan(Math.toRadians(fov / 2)) / Math.tan(Math.toRadians(35))), 1);
    }

    /**
     * The heart, the lump {@code l} in its {@code bed}, once the hand is placed, going {@code dir} at {@code half} a heart's
     * size from its middle: drawn out of its bed along {@code up}, held in the hand, or falling out of it (kept, gone with it).
     */
    static void settle(Hand h, Lump l, Vector3f bed, Vector3f up, Vector3f dir, float half) {
        // The heart: in its bed or up out of it by itself; in the hand, the face it turned to it flat on the hand's end.
        Quaternionf lies = turn(l);
        if (h.grip <= 0) {
            Vector3f back = new Vector3f(dir).negate(), face = new Vector3f();
            for (int i = 0; i < 6; i++) {
                Vector3f n = lies.transform(new Vector3f(i / 2 == 0 ? 1 : 0, i / 2 == 1 ? 1 : 0, i / 2 == 2 ? 1 : 0).mul(i % 2 == 0 ? 1 : -1));
                if (i == 0 || n.dot(back) > face.dot(back)) {
                    face.set(n);
                }
            }
            h.held.set(h.turn).conjugate().mul(new Quaternionf().rotationTo(face, back)).mul(lies);
        }
        float g = (float) NestHold.smooth(h.grip);
        h.lies.set(lies).slerp(new Quaternionf(h.turn).mul(h.held), g);
        h.heart.set(bed).fma(DRAWS * (float) h.out, up).lerp(new Vector3f(h.end).fma(half, dir), g);
        if (h.does == NestHand.TORN && h.fell == null && h.at - h.since >= (h.kept ? NestHand.GONE : NestHand.CRUMBLES)) {
            h.fell = new Vector3f(h.heart);
            h.fellTurn.set(h.lies);
        }
    }

    /** How a lump of a heart lies in its bed, as the tulip turns it. */
    static Quaternionf turn(Lump l) {
        return new Quaternionf().rotationY(l.yaw()).rotateX(l.tilt()).rotateY(l.spin());
    }

    /** The middle of an arm across, in its own frame (blocks): slim ones are a pixel narrower. */
    private static float across(AbstractClientPlayer p, float f) {
        return -f * ("slim".equals(p.getModelName()) ? 0.5F : 1) / 16;
    }

    /**
     * Where the game itself draws the bare arm in the view (its {@code ItemInHandRenderer.renderPlayerArm}, the swing
     * included), from the camera's own frame to the arm's, {@code under} the view (0..1): ours starts there and ends there, so the two never jump apart.
     * The game draws it at a field of view of 70 whatever the world's: at rest ours is drawn that much wider ({@link #wide}).
     */
    private static Matrix4f rest(AbstractClientPlayer p, float f, float pt, float swing, double under) {
        PoseStack pose = new PoseStack();
        if (p instanceof LocalPlayer me) {
            pose.mulPose(Axis.XP.rotationDegrees((me.getViewXRot(pt) - Mth.lerp(pt, me.xBobO, me.xBob)) * 0.1F));
            pose.mulPose(Axis.YP.rotationDegrees((me.getViewYRot(pt) - Mth.lerp(pt, me.yBobO, me.yBob)) * 0.1F));
            pose.translate(0, -0.75 * under, 0);
        }
        bare(pose, f, swing);
        pose.translate(-f * 5 / 16, 2 / 16F, 0); // the arm on its body, hanging a little out from it
        pose.mulPose(Axis.ZP.rotation(f * 0.1F));
        return pose.last().pose();
    }

    /** The game's own placing of a bare arm in the view, on the right ({@code f} 1) or the left (-1), {@code swing} of its swing gone. */
    private static void bare(PoseStack pose, float f, float swing) {
        float r = Mth.sqrt(swing), s = Mth.sin(r * Mth.PI);
        pose.translate(f * (0.64F - 0.3F * s), 0.4F * Mth.sin(r * Mth.TWO_PI) - 0.6F, -0.4F * Mth.sin(swing * Mth.PI) - 0.72F);
        pose.mulPose(Axis.YP.rotationDegrees(f * 45));
        pose.mulPose(Axis.YP.rotationDegrees(f * s * 70));
        pose.mulPose(Axis.ZP.rotationDegrees(f * Mth.sin(swing * swing * Mth.PI) * -20));
        pose.translate(-f, 3.6F, 3.5F);
        pose.mulPose(Axis.ZP.rotationDegrees(f * 120));
        pose.mulPose(Axis.XP.rotationDegrees(200));
        pose.mulPose(Axis.YP.rotationDegrees(f * -135));
        pose.translate(f * 5.6F, 0, 0);
    }

    /**
     * What stands in the cup for its petals to lie against ({@link PetalFold}): the arm, once it is over the rim, and the
     * heart out of its bed.
     */
    static double[][] solids(Hand h) {
        double[][] all = new double[2][];
        int n = 0;
        if (h.arm > 0.55) {
            float along = mine != null && h == mine.hand && shown() ? 12 / 16F : 6 / 16F; // in their own view it is drawn on, past the shoulder
            Vector3f mid = h.turn.transform(new Vector3f(0, -along, 0)).add(h.end);
            all[n++] = box(mid, 2.25 / 16, along, 2.25 / 16, h.turn);
        }
        if (h.out > 0.05 && h.fell == null) {
            all[n++] = box(h.heart, h.half, h.half, h.half, h.lies);
        }
        return java.util.Arrays.copyOf(all, n);
    }

    /** The point the petals close on: the forearm of a hand caught, else the nest's middle. */
    static double[] on(Hand h) {
        Vector3f up = h.turn.transform(new Vector3f(0, -1, 0));
        return PetalFold.on(up.x, up.y, up.z, NestHold.smooth(h.fist));
    }

    /**
     * How far the petals holding an arm ease off it (a share of their way closed, {@link PetalFold#closed}): a little
     * between its squeezes, more the farther they are struck through, started back by each stroke.
     */
    static double loose(Hand h, double now) {
        return h.fist <= 0 ? 0 : NestHold.smooth(h.fist) * (0.05 * (1 - (h.does == NestHand.CAUGHT ? NestHand.squeeze(now - h.since) : 0))
                + 0.1 * h.pried / NestDrag.THROUGH + 0.3 * Math.exp(-Math.max(0, now - h.priedAt) / 3));
    }

    /** A box for petals to lie against ({@link PetalFold#box}) of these half sizes, turned as {@code turn}. */
    static double[] box(Vector3f mid, double hx, double hy, double hz, Quaternionf turn) {
        double[][] ways = new double[3][];
        for (int i = 0; i < 3; i++) {
            Vector3f v = turn.transform(new Vector3f(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0));
            ways[i] = new double[]{v.x, v.y, v.z};
        }
        return PetalFold.box(mid.x, mid.y, mid.z, hx, hy, hz, ways[0], ways[1], ways[2]);
    }

    // ---- drawing ----

    /** Whether {@code p}, a hand caught, strikes with the off hand: it holds something, the main hand nothing. */
    static boolean offStrikes(LocalPlayer p) {
        return mine != null && offStrikes(mine.hand, p);
    }

    static boolean offStrikes(Hand h, AbstractClientPlayer p) {
        return h.does == NestHand.CAUGHT && !h.off && p.getMainHandItem().isEmpty() && !p.getOffhandItem().isEmpty();
    }

    /** The hand of {@code p} at a nest as it is seen from outside, placed for now ({@link #frame}); null: none, or seen from their own eyes. */
    static Hand of(AbstractClientPlayer p, double now, float pt) {
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            for (int i = 0; nests != null && i < nests.length; i++) {
                LairNests.Nest nest = nests[i];
                if (nest != null && nest.tulip != null && nest.hand.who == p.getId() && nest.hand.arm + nest.hand.does > 0) {
                    frame(nest, middle(known, nest), now, pt);
                    return nest.hand;
                }
            }
        }
        return null;
    }

    /**
     * The game's own arm is not drawn while ours goes from its place and back to it; caught, the other arm comes up to
     * strike with what the main hand holds (what the off hand holds goes down for it). The off arm in the cup, only what it
     * held goes down for it: the main hand is as ever, and strikes.
     */
    static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (mine == null || p == null) {
            return;
        }
        boolean main = event.getHand() == InteractionHand.MAIN_HAND;
        if (mine.hand.off || !shown()) {
            if (event.getHand() == its(mine.hand) && dip > 0) {
                event.getPoseStack().translate(0, -0.75 * dip, 0);
            }
            return;
        }
        double free = raised(p);
        if (main) {
            event.setCanceled(true);
            if (free > 0) {
                free(event, p, free);
            }
        } else {
            event.getPoseStack().translate(0, -0.75 * free, 0);
        }
    }

    /** How far the free arm is up to strike with what the main hand holds, and what the off hand holds down for it (0..1). */
    private static double raised(LocalPlayer p) {
        return mine.hand.off || p.getMainHandItem().isEmpty() && !p.getOffhandItem().isEmpty() ? 0 : NestHold.smooth(mine.hand.free);
    }

    /**
     * Punchy draws both arms its own way, past {@link #onRenderHand}: the one with its shield stayed in the view while ours
     * went into the nest beside it (the owner, 2026-12-28: «косяк заметил с панчи опять же или панчи мувис доставание узла
     * когда две руки занято багает»). It asks here where {@code arm} is to be, and that one goes down out of the view with
     * what it holds, as {@link #onRenderHand} has it; both do as the echo's dark closes in on them, under a shader pack too
     * ({@link tremor.client.echo.EchoView#onRenderHand}). How much of the way there Punchy is to go.
     */
    private static float sunk(Object player, boolean left, float partialTick, Matrix4f arm) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (player != p) {
            return 0;
        }
        double down = NestHold.smooth(tremor.client.echo.EchoView.away(partialTick));
        float swing = 0;
        if (mine != null) {
            boolean in = left == (side(mine.hand, p) < 0);
            down += in ? NestHold.smooth(dip) : raised(p);
            // The off hand strikes as the game swings it: Punchy itself strikes only with the main one.
            swing = !in && p.swingingArm == InteractionHand.OFF_HAND ? p.getAttackAnim(partialTick) : 0;
        }
        float r = Mth.sqrt(swing);
        arm.translateLocal((left ? 0.4F : -0.4F) * Mth.sin(r * Mth.PI), (float) (0.2 * Mth.sin(r * Mth.TWO_PI) - 1.2 * down),
                -0.2F * Mth.sin(swing * Mth.PI));
        return down > 0 || swing > 0 ? 1 : 0;
    }

    /** Punchy told of {@link #sunk} through its own API, by reflection: the mod is built and runs without it. */
    private static boolean punchy() {
        try {
            Class<?> asks = Class.forName("punchy.api.PunchyApi$ExternalArmPose");
            Class.forName("punchy.api.PunchyApi").getMethod("externalArmPose", String.class, asks).invoke(null, "tremor",
                    MethodHandleProxies.asInterfaceInstance(asks, MethodHandles.lookup().findStatic(NestReach.class, "sunk",
                            MethodType.methodType(float.class, Object.class, boolean.class, float.class, Matrix4f.class))));
            return true;
        } catch (Exception | LinkageError e) {
            return false; // no Punchy, or one older than its API
        }
    }

    /** The free arm, {@code up} of the way in the view: what the game draws for the main hand, on its other side. */
    private static void free(RenderHandEvent event, LocalPlayer p, double up) {
        ItemStack held = p.getMainHandItem();
        float f = p.getMainArm() == HumanoidArm.RIGHT ? -1 : 1, swing = event.getSwingProgress(), r = Mth.sqrt(swing), s = Mth.sin(r * Mth.PI);
        PoseStack pose = event.getPoseStack();
        Minecraft mc = Minecraft.getInstance();
        pose.pushPose();
        pose.translate(0, -0.75 * (1 - up) - 0.6 * event.getEquipProgress(), 0);
        if (held.isEmpty()) {
            bare(pose, f, swing);
            PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(p);
            if (f > 0) {
                renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), p);
            } else {
                renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), p);
            }
        } else { // as its renderArmWithItem has a thing held
            pose.translate(f * (0.56F - 0.4F * s), 0.2F * Mth.sin(r * Mth.TWO_PI) - 0.52F, -0.2F * Mth.sin(swing * Mth.PI) - 0.72F);
            pose.mulPose(Axis.YP.rotationDegrees(f * (45 - 20 * Mth.sin(swing * swing * Mth.PI))));
            pose.mulPose(Axis.ZP.rotationDegrees(f * s * -20));
            pose.mulPose(Axis.XP.rotationDegrees(s * -80));
            pose.mulPose(Axis.YP.rotationDegrees(f * -45));
            mc.gameRenderer.itemInHandRenderer.renderItem(p, held, f > 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                    : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, f < 0, pose, event.getMultiBufferSource(), event.getPackedLight());
        }
        pose.popPose();
    }

    /**
     * Their own arm in the first person view, and the heart torn out in it: in the world, so that the petals lie before and
     * behind it. At rest and up before the eyes over everything, as the game's own hand (what is nearer than it would cut it).
     */
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !shown() || mine.tulip == null || mc.level == null) {
            return;
        }
        Hand h = mine.hand;
        LocalPlayer p = mc.player;
        float pt = event.getPartialTick(), f = side(h, p);
        Vec3 cam = event.getCamera().getPosition(), m = middle(mineIn, mine);
        PoseStack pose = event.getPoseStack(); // the camera's turn is in it, as the light on the arm's sides asks
        var buffers = mc.renderBuffers().bufferSource();
        int light = mc.getEntityRenderDispatcher().getPackedLightCoords(p, pt);
        light = lit(light, 8 * NestHold.smooth(h.arm) * (1 - NestHold.smooth(h.up))); // by the heart's light in the cup
        pose.pushPose();
        pose.mulPose(view);
        pose.scale(wide, wide, 1);
        pose.mulPose(view.conjugate(new Quaternionf()));
        pose.translate(m.x + h.end.x - cam.x, m.y + h.end.y - cam.y, m.z + h.end.z - cam.z);
        pose.mulPose(h.turn);
        arm(pose, buffers, light, p, f);
        // Reaching far, its shoulder's end would show: the sleeve runs on behind the eye, the same arm the other way round.
        pose.translate(0, -12 / 16F, 0);
        pose.mulPose(Axis.ZP.rotation(Mth.PI));
        pose.translate(0, 12 / 16F, 0);
        arm(pose, buffers, light, p, f);
        pose.popPose();
        double over = NestHold.smooth(h.up);
        GL11.glDepthRange(0, 1 - 0.1 * Math.max(over, 1 - NestHold.smooth((h.arm - 0.3) / 0.4)));
        buffers.endBatch();
        double now = (double) mc.level.getGameTime() + pt;
        if (h.does == NestHand.TORN) {
            GL11.glDepthRange(0, 1 - 0.1 * over);
            torn(buffers.getBuffer(RenderType.solid()), pose, mc.level, mine, m, cam, now);
            buffers.endBatch(RenderType.solid());
        }
        GL11.glDepthRange(0, 1);
    }

    /** The game's own drawing of a bare arm, sleeve and all, put where its end's middle is the frame's own middle. */
    private static void arm(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float f) {
        PlayerRenderer renderer = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p);
        pose.pushPose();
        pose.translate(-across(p, f), -10 / 16F, 0);
        pose.mulPose(Axis.ZP.rotation(-f * 0.1F)); // what it does to the arm on its body, undone
        pose.translate(f * 5 / 16, -2 / 16F, 0);
        NestHold.ours = p; // a pack that moves the player turned it at the shoulder: its two halves lay apart, a hole between
        if (f > 0) {
            renderer.renderRightHand(pose, buffers, light, p);
        } else {
            renderer.renderLeftHand(pose, buffers, light, p);
        }
        NestHold.ours = null;
        pose.popPose();
    }

    /** What the hand draws out of {@code nest}'s cup: the strands of its heart, and the heart once torn out. Quads. */
    static int draw(VertexConsumer out, PoseStack pose, ClientLevel level, WorldLairClient.Known known, LairNests.Nest nest,
                    Vec3 cam, double now) {
        Hand h = nest.hand;
        if (nest.tulip == null || nest.tulip.boxed < 3 * STRANDS || h.out <= 0) {
            return 0;
        }
        Vec3 m = middle(known, nest);
        boolean torn = h.does == NestHand.TORN;
        int n = torn && nest == mine && shown() ? 0 : strands(out, pose, level, nest, m, cam, now);
        return torn && !(nest == mine && shown()) ? n + heart(out, pose, level, nest, m, cam, now) : n;
    }

    private static void torn(VertexConsumer out, PoseStack pose, ClientLevel level, LairNests.Nest nest, Vec3 m, Vec3 cam, double now) {
        strands(out, pose, level, nest, m, cam, now);
        heart(out, pose, level, nest, m, cam, now);
    }

    /** How far the heart is taken away by the hand it is kept in (0 .. 1). */
    static double taken(Hand h) {
        return h.kept && h.does == NestHand.TORN ? NestHand.taken(h.at - h.since) : 0;
    }

    /** What of a heart kept is still seen: whole till it is out of its owner's view, then lost in the hand at its side. */
    private static double seen(Hand h) {
        return h.fell != null ? 0 : 1 - NestHold.smooth((taken(h) - 0.7) / 0.3);
    }

    /** How dry the heart torn out is, {@code t} ticks after (0 fresh .. 1 dead). */
    private static double dry(Hand h, double t) {
        return h.does != NestHand.TORN || h.kept ? 0 : NestHold.smooth((t - NestHand.BEATS[1]) / (NestHand.CRUMBLES - NestHand.BEATS[1]));
    }

    private static float tint(double dry, int c) {
        return (float) (1 - (1 - DEAD[c]) * dry);
    }

    /** The heart torn out: beating slower and slower, darkening; then fallen to pieces of itself, each its own way. */
    private static int heart(VertexConsumer out, PoseStack pose, ClientLevel level, LairNests.Nest nest, Vec3 m, Vec3 cam, double now) {
        Hand h = nest.hand;
        double t = now - h.since, dry = dry(h, t), beat = 0;
        if (h.kept ? seen(h) <= 0 : t > NestHand.CRUMBLES + CRUMBS) {
            return 0;
        }
        for (int i = 0; i < NestHand.BEATS.length; i++) {
            double b = (t - NestHand.BEATS[i]) / 6;
            beat += b <= 0 || b >= 1 ? 0 : (1 - 0.15 * i) * Math.sin(Math.PI * b);
        }
        double size = nest.tulip.core.get(0).size() * (1 + 0.12 * beat) * (1 - 0.12 * dry) * (h.kept ? seen(h) : 1);
        h.half = size / 2;
        BlockState state = TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 1);
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        float r = tint(dry, 0), g = tint(dry, 1), b = tint(dry, 2);
        Vector3f at = h.fell == null ? h.heart : h.fell;
        int light = lit(LevelRenderer.getLightColor(level, BlockPos.containing(m.x + at.x, m.y + at.y, m.z + at.z)),
                11 * (1 - dry) + 3 * beat * (1 - dry));
        pose.pushPose();
        pose.translate(m.x + at.x - cam.x, m.y + at.y - cam.y, m.z + at.z - cam.z);
        if (h.fell == null) {
            pose.mulPose(h.lies);
            pose.scale((float) size, (float) size, (float) size);
            pose.translate(-0.5, -0.5, -0.5);
            LairVeins.cube(out, pose.last(), model, state, light, r, g, b);
            pose.popPose();
            return 6;
        }
        Random random = new Random(nest.seed * 37 + 11);
        float[][] cuts = new float[3][];
        for (int i = 0; i < 3; i++) {
            cuts[i] = new float[]{0, 0.24F + 0.16F * random.nextFloat(), 0.6F + 0.16F * random.nextFloat(), 1};
        }
        for (int i = 0; i < 27; i++) {
            int x = i % 3, y = i / 3 % 3, z = i / 9;
            float[] lo = {cuts[0][x], cuts[1][y], cuts[2][z]}, hi = {cuts[0][x + 1], cuts[1][y + 1], cuts[2][z + 1]};
            Vector3f mid = new Vector3f(lo[0] + hi[0], lo[1] + hi[1], lo[2] + hi[2]).mul(0.5F);
            double s = Math.max(0, t - NestHand.CRUMBLES - 6 * random.nextDouble()), left = 1 - NestHold.smooth(s / (CRUMBS - 6));
            Vector3f off = h.fellTurn.transform(new Vector3f(mid).sub(0.5F, 0.5F, 0.5F)).mul((float) (0.05 * s));
            float roll = (random.nextFloat() - 0.5F) * 0.5F * (float) s;
            if (left <= 0.02) {
                continue;
            }
            pose.pushPose();
            pose.translate(off.x, 0.3 * off.y - 0.012 * s * s, off.z); // slowly, as dry flakes fall
            pose.mulPose(h.fellTurn);
            pose.scale((float) size, (float) size, (float) size);
            pose.translate(mid.x - 0.5F, mid.y - 0.5F, mid.z - 0.5F);
            pose.mulPose(Axis.of(new Vector3f(mid).sub(0.5F, 0.4F, 0.45F).normalize()).rotation(roll));
            pose.scale((float) left, (float) left, (float) left);
            pose.translate(-mid.x, -mid.y, -mid.z);
            LairVeins.part(out, pose.last(), model, state, lo, hi, light, r, g, b);
            pose.popPose();
        }
        pose.popPose();
        return 27 * 6;
    }

    /**
     * The strands the heart hangs on, one from each of {@link #STRANDS} petals' inner side to it: slack in its bed they lie
     * within the petals' feet, out of sight, and come taut as it is drawn up; each parts at its own moment
     * ({@link NestHand#PARTS}), its petal's end drawn back into the petal, the other left hanging off the heart. Quads.
     */
    private static int strands(VertexConsumer out, PoseStack pose, ClientLevel level, LairNests.Nest nest, Vec3 m, Vec3 cam, double now) {
        Hand h = nest.hand;
        double t = now - h.since, taut = NestHold.smooth(h.out / 0.3), dry = dry(h, t);
        double left = h.does != NestHand.TORN ? 1 : h.kept ? seen(h) : 1 - NestHold.smooth((t - NestHand.CRUMBLES) / 8);
        if (left <= 0) {
            return 0;
        }
        float[] b = nest.tulip.boxes;
        Random random = new Random(nest.seed * 71 + 5);
        Quaternionf bed = turn(nest.tulip.core.get(0)).conjugate();
        Vector3f down = new Vector3f(0, -1, 0), hand = h.turn.transform(new Vector3f(0, -1, 0)); // from the heart to the hand
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        // The heart's own flesh at the heart, duller on, the petal's at the petal.
        BlockState[] states = {flesh, flesh.setValue(LairVeinBlock.PULSE, 2), flesh.setValue(LairVeinBlock.PULSE, 1)};
        int n = 0;
        for (int j = 0; j < STRANDS; j++) {
            int foot = 7 * 3 * j, top = foot + 7;
            double a = nest.tulip.petals.get(j).a(), cut = 0.35 + 0.3 * random.nextDouble(), thick = THICK * (0.8 + 0.4 * random.nextDouble());
            double parted = h.pulled > NestHand.PARTS[j] ? now - h.pullAt - NestHand.PARTS[j] : -1;
            Vector3f lump = new Vector3f((float) (b[top] - m.x), (float) (b[top + 1] - m.y), (float) (b[top + 2] - m.z));
            Vector3f low = new Vector3f((float) (b[foot] - m.x), (float) (b[foot + 1] - m.y), (float) (b[foot + 2] - m.z));
            Vector3f root = new Vector3f((float) -Math.cos(a), 0.6F, (float) -Math.sin(a)).mul(0.38F * b[top + 3]).add(lump);
            // Its place on the heart, turning with it; held, on its sides round the hand: none under it, none out of sight.
            Vector3f off = h.lies.transform(bed.transform(new Vector3f((float) Math.cos(a), 0.3F, (float) Math.sin(a)).normalize()));
            off.fma(-(float) h.grip * off.dot(hand), hand).normalize();
            Vector3f own = new Quaternionf(h.lies).conjugate().transform(new Vector3f(off));
            Vector3f on = new Vector3f(off).mul((float) h.half / Math.max(Math.abs(own.x), Math.max(Math.abs(own.y), Math.abs(own.z)))).add(h.heart);
            Vector3f string = root.sub(on, new Vector3f());
            float length = string.length();
            string.normalize();
            double back = NestHold.smooth(parted / 5), limp = NestHold.smooth(parted / 7);
            Vector3f hangs = new Vector3f(string).lerp(new Vector3f(off).mul(0.5F).add(down).normalize(), (float) limp).normalize();
            for (int i = 0; i < LUMPS; i++) {
                double s = (i + 0.5) / LUMPS, size = thick * (1 - 0.35 * Math.sin(Math.PI * s) * Math.min(1, h.out));
                float yaw = random.nextFloat() * 6.28F, tilt = (random.nextFloat() - 0.5F) * 1.2F, spin = random.nextFloat() * 6.28F;
                Vector3f at;
                if (parted > 0 && s >= cut) { // its end left on the heart, limp
                    at = new Vector3f(on).fma((float) ((1 - s) * Mth.lerp(back, length, STUB / (1 - cut))), hangs);
                    size *= left;
                } else {
                    at = new Vector3f(root).lerp(on, (float) (s * (1 - Math.max(0, back))));
                    at.y -= (float) (0.05 * Math.sin(Math.PI * s) * (1 - Math.min(1, h.out)));
                    if (taut < 1) {
                        Vector3f slack = s < 0.5 ? new Vector3f(lump).lerp(low, (float) (2 * s)) : new Vector3f(low).lerp(h.heart, (float) (2 * s - 1));
                        at = slack.lerp(at, (float) taut);
                    }
                    size *= parted > 0 ? 1 - back : 1;
                }
                if (size > 0.01) { // lit by the heart, the more the nearer it
                    int light = lit(LevelRenderer.getLightColor(level, BlockPos.containing(m.x + at.x, m.y + at.y, m.z + at.z)),
                            (7 + 4 * s) * taut * (1 - dry));
                    pose.pushPose();
                    pose.translate(m.x + at.x - cam.x, m.y + at.y - cam.y, m.z + at.z - cam.z);
                    pose.mulPose(new Quaternionf().rotationY(yaw).rotateX(tilt).rotateY(spin));
                    pose.scale((float) size, (float) size, (float) size);
                    pose.translate(-0.5, -0.5, -0.5);
                    BlockState state = states[s > 0.55 ? 2 : s > 0.25 ? 1 : 0];
                    LairVeins.cube(out, pose.last(), Minecraft.getInstance().getBlockRenderer().getBlockModel(state), state, light,
                            tint(dry, 0), tint(dry, 1), tint(dry, 2));
                    pose.popPose();
                    n += 6;
                }
            }
        }
        return n;
    }

    /** {@code light} with at least {@code block} of a block's light in it (a fraction of a level eased). */
    private static int lit(int light, double block) {
        return light & 0xFFFF0000 | Math.max(light & 0xFFFF, (int) Math.round(16 * Mth.clamp(block, 0, 15)));
    }
}
