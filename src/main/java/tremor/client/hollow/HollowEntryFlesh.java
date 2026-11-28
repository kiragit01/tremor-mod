package tremor.client.hollow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.client.ClientBlackout;
import tremor.client.render.DeformationRenderer;
import tremor.core.shape.FleshDrain;
import tremor.core.shape.SwallowBlots;
import tremor.hollow.HollowCommands;
import tremor.hollow.HollowDimension;

/**
 * Coming into the hollow, everything round the player is the creature's flesh at first, and it drains away from the
 * player into the copied blocks ({@link FleshDrain}; the owner, 2026-11-27: the living thing had mimicked the place).
 * Client only, nothing in the world changes. The faces open to the air within {@link #REACH} blocks of the eyes are
 * found once the hollow is drawn under the black of the move in ({@link ClientHollow#toldDrawn}), their texels worked
 * out on a worker, and the whole flesh put on the GPU in rings by when each face starts to go, before the black lifts.
 * As the black lifts the front starts, a step a tick: a ring is dropped when the front reaches it, and only the faces
 * then letting go are meshed again, each step on a worker, and sent once a step (never a frame). Drawn in the solid
 * blocks' state just off the faces, under the hollow's web, as {@code HillReachPaint} draws its kept stains; where the
 * hollow's ground heaves, on the copies of its blocks, each frame (under them the kept flesh is hidden). All of it is
 * let go when the last texel is. It does not wait for anything and holds nothing back: the hollow's clock is the
 * server's. Main and render thread but for the working out.
 */
public final class HollowEntryFlesh {
    /** The flesh reaches this far from the eyes (blocks): past the hollow's fog at its widest. */
    private static final int REACH = 21;
    /** No more faces than this, the nearest kept. */
    private static final int MOST_FACES = 30000;
    /** The front starts once the black of the move in is thinner than this. */
    private static final double START_OPACITY = 0.12;
    /** A ring holds the faces that start to go within this many steps. */
    private static final int RING = 4;
    private static final float LIFT = 0.0015f;
    /** The flesh's textures and tones, by {@link FleshDrain#DARK} and on: as the plug's smear (Poses' looks). */
    private static final String[] TEXTURES = {"lair_vein_dim", "lair_vein_dim", "lair_vein_lit"};
    private static final float[] TONES = {0.55f, 0.9f, 0.62f};
    private static final Direction[] DIRECTIONS = Direction.values();

    private static final class Face {
        final int x, y, z, side, rows, light;
        final float drop;
        final byte[] tone = new byte[256], at = new byte[256];
        int first, last;
        /** Its rectangles once step {@link #cut} is shown, a tone each, for the copies (render thread). */
        int cut = Integer.MIN_VALUE;
        final int[][] rects = new int[3][];
        final int[] count = new int[3];

        Face(int x, int y, int z, int side, int rows, float drop, int light) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.rows = rows;
            this.drop = drop;
            this.light = light;
        }
    }

    /**
     * A mesh from a worker: its builder, to give back once it is sent (null: the job's rings' one, {@link Job#ringBytes});
     * null mesh: nothing to draw.
     */
    private record Built(BufferBuilder bytes, BufferBuilder.RenderedBuffer mesh, int quads, int shown, long nanos) {
    }

    /**
     * The workers' builders, given back once their meshes are sent or dropped: 1.20.1's {@code BufferBuilder} never
     * frees its memory, so they are kept for the next meshes instead of made and freed for each as 1.21.1's bytes are.
     */
    private static final ConcurrentLinkedQueue<BufferBuilder> BUILDERS = new ConcurrentLinkedQueue<>();

    private static BufferBuilder builder() {
        BufferBuilder bytes = BUILDERS.poll();
        return bytes != null ? bytes : new BufferBuilder(1 << 16);
    }

    private static final class Job {
        ClientLevel level;
        int ox, oy, oz, style;
        List<Face> faces;
        /** The faces by their block ({@link BlockPos#asLong}), for the copies. */
        final Map<Long, List<Face>> byBlock = new HashMap<>();
        TextureAtlasSprite[] sprites;
        final float[] shade = new float[6];
        CompletableFuture<Built[]> working;
        /** The one builder all the rings' meshes are in (set by the worker before {@link #working} completes). */
        BufferBuilder ringBytes;
        CompletableFuture<Built> next;
        VertexBuffer[] rings;
        int[] ringQuads;
        VertexBuffer live;
        int liveQuads, step = -1, shown = -1, last;
        // What it cost, told once at its end.
        long layNanos, workNanos, frameNanos, frameMost, meshNanos, meshMost;
        int frames, wholeQuads, liveMost, sent, lateTicks, ridden, riddenMost;
    }

    private static Job job;
    private static ClientLevel doneFor;
    private static int replays;

    private HollowEntryFlesh() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (job != null && job.level != mc.level) {
            close();
        }
        if (doneFor != mc.level) {
            doneFor = null;
        }
        if (mc.level == null || mc.player == null || !HollowDimension.is(mc.level)) {
            return;
        }
        if (replays != HollowCommands.entryReplays()) {
            replays = HollowCommands.entryReplays();
            close();
            doneFor = null;
        }
        if (job == null) {
            if (doneFor != mc.level && ClientHollow.toldDrawn()) {
                doneFor = mc.level;
                start(mc, mc.level);
            }
            return;
        }
        if (job.rings == null) {
            return; // still worked out, or not sent yet (the next frame)
        }
        if (job.step < 0 && ClientBlackout.opacity() >= START_OPACITY) {
            return;
        }
        job.step++;
        if (job.next == null) {
            Job j = job;
            int shown = j.step;
            job.next = CompletableFuture.supplyAsync(() -> live(j, shown), Util.backgroundExecutor());
        } else {
            job.lateTicks++; // the step before is still being meshed: this one is skipped, the next takes it up
        }
    }

    /** Finds the faces round the player and sets a worker to lay the flesh on them. */
    private static void start(Minecraft mc, ClientLevel level) {
        Job j = new Job();
        long began = System.nanoTime();
        Vec3 eye = mc.player.getEyePosition();
        j.level = level;
        j.ox = (int) Math.floor(eye.x);
        j.oy = (int) Math.floor(eye.y);
        j.oz = (int) Math.floor(eye.z);
        j.style = HollowCommands.entryPixels() ? FleshDrain.PIXELS : FleshDrain.STRANDS;
        j.faces = lay(level, j.ox, j.oy, j.oz);
        for (Face f : j.faces) {
            j.byBlock.computeIfAbsent(BlockPos.asLong(f.x, f.y, f.z), k -> new ArrayList<>(3)).add(f);
        }
        TextureAtlas atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        j.sprites = new TextureAtlasSprite[TEXTURES.length];
        for (int t = 0; t < TEXTURES.length; t++) {
            j.sprites[t] = atlas.getSprite(new ResourceLocation(Tremor.MODID, "block/" + TEXTURES[t]));
        }
        for (Direction d : DIRECTIONS) {
            j.shade[d.ordinal()] = level.getShade(d, true);
        }
        j.layNanos = System.nanoTime() - began;
        long seed = level.getGameTime() * 0x9E3779B97F4A7C15L ^ Double.doubleToLongBits(eye.x + 31 * eye.z);
        j.working = CompletableFuture.supplyAsync(() -> work(j, eye, seed), Util.backgroundExecutor());
        job = j;
    }

    /**
     * The faces open to the air that is reached from the eyes' cell within {@link #REACH} blocks of it, the nearest
     * first: of whole blocks (leaves and glass too), and of low ones lying on the ground whole (a slab, a layer of
     * snow), their tops where they are. Whatever else stands there (plants, fences, stairs) keeps its own look.
     */
    private static List<Face> lay(ClientLevel level, int cx, int cy, int cz) {
        int span = 2 * REACH + 1;
        boolean[] seen = new boolean[span * span * span];
        int[] queue = new int[span * span * span];
        int head = 0, tail = 0;
        int middle = (REACH * span + REACH) * span + REACH;
        seen[middle] = true;
        queue[tail++] = middle;
        List<Face> faces = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), cell = new BlockPos.MutableBlockPos();
        while (head < tail && faces.size() < MOST_FACES) {
            int c = queue[head++];
            int i = c / (span * span) - REACH, k = c / span % span - REACH, m = c % span - REACH;
            cell.set(cx + i, cy + k, cz + m);
            int light = -1;
            for (Direction d : DIRECTIONS) {
                int ni = i + d.getStepX(), nk = k + d.getStepY(), nm = m + d.getStepZ();
                if (ni * ni + nk * nk + nm * nm > REACH * REACH) {
                    continue;
                }
                pos.set(cx + ni, cy + nk, cz + nm);
                BlockState state = level.getBlockState(pos);
                boolean whole = state.isCollisionShapeFullBlock(level, pos);
                float low = whole || state.isAir() ? 0 : low(state.getShape(level, pos));
                if (whole || low > 0) {
                    if (light < 0) {
                        int packed = LevelRenderer.getLightColor(level, cell);
                        light = LightTexture.pack(Math.max(LightTexture.block(packed), HollowVein.LIGHT_FLOOR),
                                LightTexture.sky(packed));
                    }
                    Direction side = d.getOpposite();
                    boolean top = side == Direction.UP, flank = side.getAxis() != Direction.Axis.Y;
                    faces.add(new Face(pos.getX(), pos.getY(), pos.getZ(), side.ordinal(),
                            whole || !flank ? 16 : Math.round(low * 16), whole || !top ? 0 : 1 - low, light));
                }
                int n = ((ni + REACH) * span + nk + REACH) * span + nm + REACH;
                if (!whole && !seen[n]) {
                    seen[n] = true;
                    queue[tail++] = n;
                }
            }
        }
        return faces;
    }

    /** How high a block lying whole on the ground of its cell stands, if lower than the cell (a slab, a layer); else 0. */
    private static float low(VoxelShape shape) {
        if (shape.isEmpty() || shape.min(Direction.Axis.Y) > 1e-4 || shape.max(Direction.Axis.Y) > 1 - 1e-4
                || shape.min(Direction.Axis.X) > 1e-4 || shape.max(Direction.Axis.X) < 1 - 1e-4
                || shape.min(Direction.Axis.Z) > 1e-4 || shape.max(Direction.Axis.Z) < 1 - 1e-4) {
            return 0;
        }
        return (float) shape.max(Direction.Axis.Y);
    }

    /** The faces' texels, then the whole flesh's meshes, a ring each (a worker). */
    private static Built[] work(Job j, Vec3 eye, long seed) {
        long began = System.nanoTime();
        j.faces.parallelStream().forEach(f -> {
            int span = FleshDrain.face(f.x, f.y, f.z, f.side, f.rows, eye.x, eye.y, eye.z, REACH, seed, j.style, f.tone, f.at);
            f.first = span >> 8;
            f.last = span & 255;
        });
        int last = 0;
        for (Face f : j.faces) {
            last = Math.max(last, f.last);
        }
        j.last = last;
        Built[] rings = new Built[last / RING + 1];
        j.ringBytes = builder();
        for (int r = 0; r < rings.length; r++) {
            int ring = r;
            rings[r] = mesh(j, -1, f -> f.first / RING == ring, j.ringBytes, false);
        }
        j.workNanos = System.nanoTime() - began;
        return rings;
    }

    /** The mesh of the faces letting go once step {@code shown} is shown: what is left of each (a worker). */
    private static Built live(Job j, int shown) {
        return mesh(j, shown, f -> f.first / RING * RING <= shown && f.last > shown, builder(), true);
    }

    /** A mesh in {@code bytes}, which the mesh owns (given back with it) if {@code own}. */
    private static Built mesh(Job j, int shown, java.util.function.Predicate<Face> which, BufferBuilder bytes,
                              boolean own) {
        long began = System.nanoTime();
        BufferBuilder buffer = bytes;
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        int[] rows = new int[16], out = new int[4 * 256];
        int quads = 0;
        for (Face f : j.faces) {
            if (!which.test(f)) {
                continue;
            }
            for (byte t = 0; t < 3; t++) {
                if (FleshDrain.rows(f.tone, f.at, shown, t, rows) > 0) {
                    quads += emit(buffer, null, j, f, t, out, SwallowBlots.rects(rows, 0, out), f.x - j.ox, f.y - j.oy, f.z - j.oz, LIFT, null);
                }
            }
        }
        BufferBuilder.RenderedBuffer mesh = buffer.endOrDiscardIfEmpty();
        if (mesh == null && own) {
            BUILDERS.add(bytes);
        }
        return new Built(mesh == null || !own ? null : bytes, mesh, quads, shown, System.nanoTime() - began);
    }

    /**
     * {@code count} rectangles of texels of {@code f} in tone {@code t} at (ox, oy, oz), {@code lift} off the face
     * ({@code m}: the frame's matrix; null in a kept buffer's own blocks); on its block's copy, moved and grown as the
     * copy is, if the ground lifts it ({@code copy}; null: on the block). As the hills' stains are drawn.
     */
    private static int emit(VertexConsumer to, Matrix4f m, Job j, Face f, int t, int[] r, int count, float ox, float oy,
                            float oz, float lift, DeformationRenderer.Copy copy) {
        int side = f.side;
        Direction d = DIRECTIONS[side];
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float grown = 1;
        if (copy != null) {
            ox += (float) copy.dx();
            oy += (float) copy.dy();
            oz += (float) copy.dz();
            grown = 1 + 2 * copy.grow();
        }
        // Out past the face's edges as far as it lies off the face, so neighbouring faces meet at their corners.
        float spread = 1 + 2 * lift;
        int g = Math.min(255, Math.round(255 * TONES[t] * j.shade[side]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        TextureAtlasSprite sprite = j.sprites[t];
        for (int k = 0; k < count; k++) {
            int u0 = r[4 * k], v0 = r[4 * k + 1], u1 = r[4 * k + 2], v1 = r[4 * k + 3];
            for (int c = 0; c < 4; c++) {
                // Counter-clockwise seen from outside.
                float ca = (c == 1 || c == 2 ? u1 : u0) / 16f, cb = (c >= 2 ? v1 : v0) / 16f;
                float sa = 0.5f + (ca - 0.5f) * spread, sb = 0.5f + (cb - 0.5f) * spread;
                float px = ox + 0.5f + (o[0] + a[0] * sa + b[0] * sb - 0.5f) * grown + nx * lift;
                float py = oy + 0.5f + (o[1] + a[1] * sa + b[1] * sb - f.drop - 0.5f) * grown + ny * lift;
                float pz = oz + 0.5f + (o[2] + a[2] * sa + b[2] * sb - 0.5f) * grown + nz * lift;
                float u = sprite.getU(ca * 16), v = sprite.getV((1 - cb) * 16);
                if (m == null) {
                    put(to, px, py, pz, colour, u, v, OverlayTexture.NO_OVERLAY, f.light, nx, ny, nz);
                } else {
                    to.vertex(m, px, py, pz).color(colour).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY)
                            .uv2(f.light).normal(nx, ny, nz).endVertex();
                }
            }
        }
        return count;
    }

    /**
     * The flesh still on the faces of the blocks the hollow's ground lifts this frame (its beat through the floor, its
     * breathing walls), drawn on their copies; quads.
     */
    // shortcut: the sides a lifted copy bares past the blocks beside it stay bare (the web draws skirts there); add
    // them if a film shows gaps.
    private static int ride(Job j, Matrix4f view, Vec3 cam) {
        PoseStack stack = RenderSystem.getModelViewStack();
        stack.pushPose();
        stack.setIdentity();
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer to = buffers.getBuffer(RenderType.solid());
        int[] rows = new int[16], out = new int[4 * 256], quads = {0};
        DeformationRenderer.copied(key -> {
            List<Face> on = j.byBlock.get(key);
            if (on == null) {
                return;
            }
            for (Face f : on) {
                if (f.last <= j.shown) {
                    continue;
                }
                DeformationRenderer.Copy copy = DeformationRenderer.copy(f.x, f.y, f.z);
                if (copy == null) {
                    continue;
                }
                if (f.cut != j.shown) {
                    f.cut = j.shown;
                    for (byte t = 0; t < 3; t++) {
                        f.count[t] = FleshDrain.rows(f.tone, f.at, j.shown, t, rows) == 0 ? 0 : SwallowBlots.rects(rows, 0, out);
                        f.rects[t] = Arrays.copyOf(out, 4 * f.count[t]);
                    }
                }
                float ox = (float) (f.x - cam.x), oy = (float) (f.y - cam.y), oz = (float) (f.z - cam.z);
                float lift = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / 16);
                for (int t = 0; t < 3; t++) {
                    quads[0] += emit(to, view, j, f, t, f.rects[t], f.count[t], ox, oy, oz, lift, copy);
                }
            }
        });
        // The copies' own depth bias (DeformationRenderer's polygon offset): on a copy far off, the lift alone lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        stack.popPose();
        RenderSystem.applyModelViewMatrix();
        return quads[0];
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Job j = job;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || j == null) {
            return;
        }
        long began = System.nanoTime();
        if (j.rings == null) {
            Built[] made = j.working.getNow(null);
            if (made == null) {
                return;
            }
            j.rings = new VertexBuffer[made.length];
            j.ringQuads = new int[made.length];
            for (int r = 0; r < made.length; r++) {
                j.rings[r] = send(null, made[r]);
                j.ringQuads[r] = made[r].quads;
                j.wholeQuads += made[r].quads;
            }
            BUILDERS.add(j.ringBytes); // all its meshes sent
        }
        Built next = j.next == null ? null : j.next.getNow(null);
        if (next != null) {
            // The step's mesh in, and the rings it took over out, in the same frame.
            j.next = null;
            j.live = send(j.live, next);
            j.liveQuads = next.quads;
            j.liveMost = Math.max(j.liveMost, next.quads);
            j.shown = next.shown;
            j.sent++;
            j.meshNanos += next.nanos;
            j.meshMost = Math.max(j.meshMost, next.nanos);
            for (int r = 0; r < j.rings.length && r * RING <= j.shown; r++) {
                if (j.rings[r] != null) {
                    j.rings[r].close();
                    j.rings[r] = null;
                }
            }
            if (j.shown >= j.last) {
                close();
                return;
            }
        }
        draw(j, event.getPoseStack().last().pose(), event.getCamera().getPosition());
        int ridden = ride(j, event.getPoseStack().last().pose(), event.getCamera().getPosition());
        j.ridden += ridden;
        j.riddenMost = Math.max(j.riddenMost, ridden);
        if (j.step >= 0) {
            long spent = System.nanoTime() - began;
            j.frames++;
            j.frameNanos += spent;
            j.frameMost = Math.max(j.frameMost, spent);
        }
    }

    /** {@code built} put on the GPU in {@code kept} (made if null; closed and null if there is nothing to draw). */
    private static VertexBuffer send(VertexBuffer kept, Built built) {
        if (built.mesh == null) {
            if (kept != null) {
                kept.close();
            }
            return null;
        }
        if (kept == null) {
            kept = new VertexBuffer(VertexBuffer.Usage.STATIC);
        }
        kept.bind();
        kept.upload(built.mesh); // which lets the builder's mesh go
        VertexBuffer.unbind();
        if (built.bytes != null) {
            BUILDERS.add(built.bytes);
        }
        return kept;
    }

    /** The rings not yet reached and the faces letting go, in the solid blocks' state, a little over the faces. */
    private static void draw(Job j, Matrix4f view, Vec3 cam) {
        RenderType state = RenderType.solid();
        state.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader != null) {
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(0f, -2f);
            Matrix4f at = new Matrix4f(view).translate((float) (j.ox - cam.x), (float) (j.oy - cam.y), (float) (j.oz - cam.z));
            for (VertexBuffer ring : j.rings) {
                if (ring != null) {
                    ring.bind();
                    ring.drawWithShader(at, RenderSystem.getProjectionMatrix(), shader);
                }
            }
            if (j.live != null) {
                j.live.bind();
                j.live.drawWithShader(at, RenderSystem.getProjectionMatrix(), shader);
            }
            VertexBuffer.unbind();
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
        }
        state.clearRenderState();
    }

    /** Lets everything go: the GPU's buffers, a mesh still on its way, the faces. Tells what it cost if it ran. */
    private static void close() {
        Job j = job;
        job = null;
        if (j == null) {
            return;
        }
        if (j.rings != null) {
            Arrays.stream(j.rings).filter(r -> r != null).forEach(VertexBuffer::close);
        } else {
            j.working.thenAccept(made -> {
                Arrays.stream(made).forEach(HollowEntryFlesh::free);
                BUILDERS.add(j.ringBytes);
            });
        }
        if (j.live != null) {
            j.live.close();
        }
        if (j.next != null) {
            j.next.thenAccept(HollowEntryFlesh::free);
        }
        if (j.step >= 0) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Hollow entry flesh (%s): %d faces found in %.1f ms on the main "
                            + "thread, laid in %.1f ms on a worker, %d quads whole in %d rings; drained in %d ticks to step "
                            + "%d of %d (%s): %d frames, %.3f ms a frame on average, %.3f ms at most (drawing and sending); "
                            + "%d step meshes sent, %d quads at most, %.2f ms each on a worker on average, %.2f at most; "
                            + "%d ticks a mesh was late; on the ground's copies %d quads a frame on average, %d at most; "
                            + "everything let go",
                    j.style == FleshDrain.PIXELS ? "pixels" : "strands", j.faces.size(), j.layNanos / 1e6,
                    j.workNanos / 1e6, j.wholeQuads, j.rings == null ? 0 : j.rings.length, j.step, j.shown, j.last,
                    j.shown >= j.last ? "all of it" : "CUT SHORT, the level left", j.frames,
                    j.frameNanos / 1e6 / Math.max(1, j.frames), j.frameMost / 1e6, j.sent, j.liveMost,
                    j.meshNanos / 1e6 / Math.max(1, j.sent), j.meshMost / 1e6, j.lateTicks,
                    j.ridden / Math.max(1, j.frames), j.riddenMost));
        }
    }

    private static void free(Built built) {
        if (built.mesh != null) {
            built.mesh.release();
            if (built.bytes != null) {
                BUILDERS.add(built.bytes);
            }
        }
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
