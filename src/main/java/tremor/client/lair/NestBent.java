package tremor.client.lair;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.core.lair.NestHand;
import tremor.core.lair.NestLean;
import tremor.core.lair.TulipShape;

/**
 * A player with a hand at a main nest's heart ({@link NestReach}) as everyone but they see it, and they themselves from
 * outside: bent over the rim with that arm down the cup ({@link NestLean}), upright again with the heart held up before
 * them; caught, the other arm strikes the petals. The game's own body, drawn again with this pose put on just before it is
 * drawn, once the game has set it up (as {@link NestHold#onRenderPlayerFirst}). Nothing of the player themselves is moved.
 */
final class NestBent {
    /** A pixel of a player's model (blocks), and its feet below the model's own middle (pixels). */
    private static final float PIXEL = 0.9375F / 16, FEET = 1.501F * 16;
    /** The hand holding the heart up before its body: toward its side, down from the neck, before the chest (pixels). */
    private static final Vector3f BEFORE = new Vector3f(2.5F, 3, -9.5F);
    /** The same as it takes a heart it keeps away: down at its side (pixels). */
    private static final Vector3f ASIDE = new Vector3f(7, 12, -2);
    /** Its head turns this far from its body's front at most, and back from its trunk (degrees). */
    private static final float NECK = 75;

    /**
     * How the body stands this frame, bent all the way: its facing (degrees); each part's own joint and turn in the
     * model's frame, in the order of {@link NestHold#parts}; which of them is the free arm; the parts but the one in the
     * cup as boxes in the nest's frame, for its petals to stand clear of ({@link tremor.core.lair.PetalFold#fit}).
     */
    record Stance(float yaw, Vector3f[] at, Quaternionf[] turn, int free, double[][] boxes) {
    }

    /** The middles of the parts' cubes from their joints and their half sizes, a hair more for sleeves and trousers (pixels). */
    private static final float[][] CUBES = {{0, -4, 0, 4, 4, 4}, {0, 6, 0, 4, 6, 2}, {-1, 4, 0, 2, 6, 2}, {1, 4, 0, 2, 6, 2}, {0, 6, 0, 2, 6, 2}, {0, 6, 0, 2, 6, 2}};
    private static final float WORN = 0.25F;
    /** The game's own crouch: the parts' joints (pixels), its trunk's and arms' nod (radians); drawn {@code LOWER} pixels lower besides. */
    private static final float[][] CROUCH = {{0, 4.2F, 0}, {0, 3.2F, 0}, {-5, 5.2F, 0}, {5, 5.2F, 0}, {-1.9F, 12.2F, 4}, {1.9F, 12.2F, 4}};
    private static final float LOWER = 2 / 0.9375F, STOOPS = 0.5F, HANGS = 0.4F;
    /** So far down into it is one who crouches as he holds the heart up: lower, it would lie on the shut petals. */
    private static final float STAYS = 0.6F;

    /** Drawing a body again: not to be caught by {@link #onRenderPlayer} once more. */
    private static boolean drawing;

    private NestBent() {
    }

    /**
     * Places the body of {@code p}, the hand at the heart of {@code first}'s nest (its middle at {@code m}) and the heart,
     * as they stand now; all but the shoulder's own way is as in the player's own view ({@link NestReach}).
     */
    static void place(LairNests.Nest first, Vec3 m, AbstractClientPlayer p, float pt) {
        NestReach.Hand h = first.hand;
        float f = NestReach.side(h, p), px = PIXEL * p.getScale();
        float a = (float) NestHold.smooth(h.arm), u = (float) NestHold.smooth(h.up);
        float stays = p.isCrouching() ? STAYS : 0, low = stays * u;
        Vector3f feet = new Vector3f((float) (Mth.lerp(pt, p.xo, p.getX()) - m.x), (float) (Mth.lerp(pt, p.yo, p.getY()) - m.y),
                (float) (Mth.lerp(pt, p.zo, p.getZ()) - m.z));
        float own = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot), to = (float) Math.toDegrees(Math.atan2(feet.x, -feet.z));
        float yaw = own + Mth.wrapDegrees(to - own) * a;
        Quaternionf body = new Quaternionf().rotationY((180 - yaw) * Mth.DEG_TO_RAD).rotateZ(Mth.PI); // the model's frame, upside down as the game's
        TulipShape.Lump l = first.tulip.core.get(0);
        Vector3f bed = new Vector3f((float) l.x(), (float) l.y(), (float) l.z()), in = inside(bed, feet, body, px);
        float half = (float) h.half + NestReach.HAIR;
        Vector3f end = new Vector3f(in), up = new Vector3f(), hold = new Vector3f(BEFORE).lerp(ASIDE, (float) NestReach.taken(h))
                .mul(-f, 1, 1).add(0, stays * (CROUCH[0][1] + LOWER), 0);
        NestLean.Bow bow = null;
        for (int i = 0; i < 4; i++) { // the heart comes up toward the shoulder, the shoulder goes down as far as the heart asks
            bow = NestLean.bow(end.x, end.y, end.z, (int) f, 1 - u);
            shoulder(bow, f, low).sub(in, up).normalize();
            new Vector3f(in).fma((NestReach.DRAWS * (float) h.had + half) / px, up).lerp(hold, u, end);
        }
        Vector3f from = shoulder(bow, f, low), way = end.sub(from, new Vector3f());
        float drawn = Mth.clamp(way.length() - (float) NestLean.ARM, -3, (float) NestLean.DRAWN);
        way.normalize();
        Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), way);
        Vector3f arm = turn.transform(new Vector3f(f * (p.getSkin().model() == PlayerSkin.Model.SLIM ? 0.5F : 1), 0, 0))
                .add(from).fma(drawn, way);
        outside(new Vector3f(from).fma(drawn + (float) NestLean.ARM, way), feet, body, px, h.end);
        body.mul(turn, h.turn);
        NestReach.settle(h, l, bed, body.transform(up), body.transform(way), half);
        // The rest of it: the trunk bent and turned at its hips, the head, the free hand on its own knee, the legs standing
        // where they stood, the hips gone back over them.
        float back = (float) bow.back();
        Vector3f neck = new Vector3f(0, (float) bow.neckY(), (float) bow.neckZ());
        Quaternionf trunk = new Quaternionf().rotationX((float) bow.lean()).rotateY(-f * (float) bow.turn()),
                leg = new Quaternionf().rotationX((float) -Math.asin(back / 12));
        Vector3f free = trunk.transform(new Vector3f(f * 5, 2, 0)).add(neck);
        Quaternionf rests = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(f * 5.5F, 18, back - 1).sub(free).normalize());
        boolean right = f > 0;
        Vector3f[] at = {neck, neck, right ? arm : free, right ? free : arm, new Vector3f(-1.9F, 12, back), new Vector3f(1.9F, 12, back)};
        Quaternionf[] turns = {head(p, h, neck, (float) bow.lean(), inside(h.heart, feet, body, px), body, pt), trunk,
                right ? turn : rests, right ? rests : turn, leg, leg};
        double[][] boxes = new double[at.length - 1][];
        for (int i = 0, n = 0; i < at.length; i++) {
            if (i != (right ? 2 : 3)) {
                if (low > 0) {
                    at[i] = new Vector3f(CROUCH[i]).add(0, LOWER, 0).lerp(at[i], 1 - low);
                    turns[i] = i == 0 ? turns[i] : new Quaternionf().rotationX(i == 1 ? STOOPS : i < 4 ? HANGS : 0).slerp(turns[i], 1 - low);
                }
                float[] c = CUBES[i];
                Vector3f mid = outside(turns[i].transform(new Vector3f(c[0], c[1], c[2])).add(at[i]), feet, body, px, new Vector3f());
                boxes[n++] = NestReach.box(mid, (c[3] + WORN) * px, (c[4] + WORN) * px, (c[5] + WORN) * px, new Quaternionf(body).mul(turns[i]));
            }
        }
        h.stance = new Stance(yaw, at, turns, right ? 3 : 2, boxes);
    }

    /** Its head looks at the heart as its player does: as far off it as they look off it with their own eyes. */
    private static Quaternionf head(AbstractClientPlayer p, NestReach.Hand h, Vector3f neck, float lean, Vector3f heart, Quaternionf body, float pt) {
        float stands = p.getEyeHeight() / (PIXEL * p.getScale()), u = 1 - (float) NestHold.smooth(h.up), most = NECK * Mth.DEG_TO_RAD;
        float[] looks = angles(new Quaternionf(body).conjugate().transform(p.getViewVector(pt).toVector3f())),
                own = angles(new Vector3f(heart).sub(0, FEET - stands, 0)), now = angles(new Vector3f(heart).sub(neck).add(0, 4, 0));
        float nod = Mth.clamp(looks[1] + (now[1] - own[1]) * u, lean - most, Mth.HALF_PI);
        return new Quaternionf().rotationY(Mth.clamp(looks[0] + (now[0] - own[0]) * u, -most, most)).rotateX(nod);
    }

    /** The turn and the nod of a head looking that way in the model's frame (radians). */
    private static float[] angles(Vector3f way) {
        return new float[]{(float) Math.atan2(-way.x, -way.z), (float) Math.atan2(way.y, Math.sqrt(way.x * way.x + way.z * way.z))};
    }

    /** The middle of the reaching shoulder, {@code low} of the way down to a crouching body's. */
    private static Vector3f shoulder(NestLean.Bow bow, float f, float low) {
        return new Vector3f((float) bow.shoulder()[0], (float) bow.shoulder()[1], (float) bow.shoulder()[2])
                .lerp(new Vector3f(f * (CROUCH[2][0] - 1), CROUCH[2][1] + LOWER, 0), low);
    }

    /** A point from the nest's middle in the body model's own frame (pixels), and back. */
    private static Vector3f inside(Vector3f at, Vector3f feet, Quaternionf body, float px) {
        return new Quaternionf(body).conjugate().transform(at.sub(feet, new Vector3f())).div(px).add(0, FEET, 0);
    }

    private static Vector3f outside(Vector3f at, Vector3f feet, Quaternionf body, float px, Vector3f out) {
        return body.transform(at.sub(0, FEET, 0, out).mul(px)).add(feet);
    }

    /** First of all: such a body is not drawn as it was asked but again here, with its pose put on. */
    static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (drawing || mc.level == null || !(event.getEntity() instanceof AbstractClientPlayer p) || p.isDeadOrDying()) {
            return;
        }
        float pt = event.getPartialTick();
        NestReach.Hand h = NestReach.of(p, (double) mc.level.getGameTime() + pt, pt);
        if (h == null || h.arm <= 0 || h.stance == null) {
            return;
        }
        event.setCanceled(true);
        PlayerModel<AbstractClientPlayer> m = event.getRenderer().getModel();
        MultiBufferSource buffers = event.getMultiBufferSource();
        PoseStack stack = event.getPoseStack();
        float a = (float) NestHold.smooth(h.arm), yaw = p.yBodyRot, yawO = p.yBodyRotO;
        HumanoidArm main = p.getMainArm();
        boolean other = h.does == NestHand.CAUGHT && !h.off && !NestReach.offStrikes(h, p); // the free arm strikes, with what the main hand holds
        ItemStack put = h.off ? p.getOffhandItem() : ItemStack.EMPTY; // what the hand in the cup held is not seen in it
        Worn worn = new Worn(p, h.stance, a);
        drawing = true;
        stack.pushPose();
        try {
            p.yBodyRot = p.yBodyRotO = h.stance.yaw;
            if (other) {
                p.setMainArm(main.getOpposite());
            }
            if (!put.isEmpty()) {
                p.getInventory().offhand.set(0, ItemStack.EMPTY);
            }
            if (p.isCrouching()) { // the game draws a crouching body lower
                stack.translate(0, a * p.getScale() * 2 / 16, 0);
            }
            Vector3f left = stack.last().pose().transformDirection(new Vector3f(-1, 0, 0).rotateY((180 - h.stance.yaw) * Mth.DEG_TO_RAD));
            event.getRenderer().render(p, Mth.lerp(pt, p.yRotO, p.getYRot()), pt, stack, type -> {
                worn.on(p, m, stack, left, type);
                return buffers.getBuffer(type);
            }, event.getPackedLight());
        } finally {
            drawing = false;
            NestHold.ours = null;
            stack.popPose();
            worn.off(m);
            p.yBodyRot = yaw;
            p.yBodyRotO = yawO;
            if (other) {
                p.setMainArm(main);
            }
            if (!put.isEmpty()) {
                p.getInventory().offhand.set(0, put);
            }
        }
    }

    /** {@code part} moved and turned from where it stands to that place and that turn, {@code a} of the way. */
    static void toward(ModelPart part, float x, float y, float z, Quaternionf turn, float a) {
        Vector3f to = turn(part).slerp(turn, a).getEulerAnglesZYX(new Vector3f());
        part.setPos(Mth.lerp(a, part.x, x), Mth.lerp(a, part.y, y), Mth.lerp(a, part.z, z));
        part.setRotation(to.x, to.y, to.z);
    }

    private static Quaternionf turn(ModelPart part) {
        return new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot);
    }

    /** The pose on the game's model while one body is drawn. */
    private static final class Worn {
        private static final ResourceLocation WINGS = ResourceLocation.withDefaultNamespace("textures/entity/elytra.png");
        private final Stance stance;
        private final float a;
        private PartPose[] was;
        /** What is drawn hanging from its back, not of the model's own parts: its cape, its wings; how its trunk has moved. */
        private final Set<RenderType> behind;
        private Matrix4f moved;
        private PoseStack.Pose last;

        Worn(AbstractClientPlayer p, Stance stance, float a) {
            this.stance = stance;
            this.a = a;
            PlayerSkin skin = p.getSkin();
            behind = new java.util.HashSet<>(Set.of(RenderType.armorCutoutNoCull(WINGS)));
            if (skin.capeTexture() != null) {
                behind.add(RenderType.entitySolid(skin.capeTexture()));
                behind.add(RenderType.armorCutoutNoCull(skin.capeTexture()));
            }
            if (skin.elytraTexture() != null) {
                behind.add(RenderType.armorCutoutNoCull(skin.elytraTexture()));
            }
        }

        /** Something of the body of {@code p} is about to be drawn as {@code type}: the model is set up by now. */
        void on(AbstractClientPlayer p, PlayerModel<?> m, PoseStack stack, Vector3f left, RenderType type) {
            if (was == null) {
                ModelPart[] parts = NestHold.parts(m);
                // The free arm as the game swings it: a pack's own swing goes back from the petals on a body so bent.
                Quaternionf strikes = turn(parts[stance.free]);
                if (NestHold.letGo(m, p)) {
                    NestHold.turnBack(stack, left, a);
                }
                was = new PartPose[parts.length];
                for (int i = 0; i < parts.length; i++) {
                    was[i] = parts[i].storePose();
                }
                Matrix4f back = frame(m.body).invert();
                for (int i = 0; i < parts.length; i++) {
                    Quaternionf turn = stance.turn[i];
                    if (i == stance.free && m.attackTime > 0) { // striking: as the game swings it, from its place and back
                        turn = new Quaternionf(turn).slerp(strikes, (float) NestHold.smooth(Math.min(1, 6 * Math.min(m.attackTime, 1 - m.attackTime))));
                    }
                    toward(parts[i], stance.at[i].x, stance.at[i].y, stance.at[i].z, turn, a);
                }
                Matrix4f base = new Matrix4f(stack.last().pose());
                moved = new Matrix4f(base).mul(frame(m.body)).mul(back).mul(base.invert(new Matrix4f()));
                NestHold.dress(m);
            }
            if (behind.contains(type) && stack.last() != last) {
                last = stack.last();
                moved.mul(last.pose(), last.pose());
                new Matrix3f(moved).mul(last.normal(), last.normal());
            }
        }

        /** The model as the game had set it up: it is everyone's of that skin. */
        void off(PlayerModel<?> m) {
            ModelPart[] parts = NestHold.parts(m);
            for (int i = 0; was != null && i < parts.length; i++) {
                parts[i].loadPose(was[i]);
            }
        }

        private static Matrix4f frame(ModelPart part) {
            return new Matrix4f().translate(part.x / 16, part.y / 16, part.z / 16).rotate(turn(part));
        }
    }
}
