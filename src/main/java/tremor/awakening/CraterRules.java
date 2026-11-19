package tremor.awakening;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * What the crater of a defeat or of an escape through the edge (SPEC 9 "Исходы", 12) digs out of the real world, and
 * what it fills in so that nothing gets into it: plain Java, unit-tested directly. The world is seen through
 * {@link Cells}; what a block is to the crater ({@link Cell}) is decided by {@code Craters}, which carves and fills
 * without updating the neighbours (nothing next to the crater pops off, falls or flows because of it) and sees what it
 * carved as air and what it filled as a whole block.
 * <p>
 * The crater is a set of {@link Column}s (from a {@link Shape}: the funnel of a {@link CraterShape}, or a
 * {@link RiftShape}; planned a place at a time by a {@link Plan}), each carved from its {@link #carveTop top} down to its
 * bottom: a column of open ground from the swallow point's height, a hill, a tree or the thin roof of a cave from its
 * top within {@code reachUp} blocks over that height, anything under a thicker roof (a tunnel, a cave, a cliff) from
 * that height, under the roof; a column the shape leaves a lip over ({@link Shape#roofAt}: an overhang of a rift) that
 * many blocks under its top. The {@link Dig} goes from the highest layer down, the columns the shape wants sooner
 * sooner ({@link Shape#delayAt}), a chunk of 16 by 16 blocks at a time in passes of {@value Dig#PASS} layers, so the
 * ground caves in from the top while each tick changes blocks in few chunk sections. The plan and the dig are spread
 * over ticks a step at a time by a {@link Digging}, which stops only between two steps.
 * <p>
 * A kept block (a block entity, {@code #tremor:protected}, an unbreakable or burning block, the spawn protection, what
 * is not loaded) is never carved, nor is a block fixed to it (a whole block or anything to bump into touching it): it
 * ends its column for good (nothing below it is carved either), so a kept block stands on a pillar of the ground under
 * it; but a rift's hangs in the air ({@link Shape#hangs}). A fluid in the crater (a pond, a stream, the edge of a lake, the water the player stood in) is carved like the
 * rest, no column stops at it: the fluid around is plugged at its own blocks (below), and the walls of the crater keep
 * their shape.
 * <p>
 * After each block carved (also each block of air in the crater, a cave crossing it), the crater is closed again, so
 * it is a closed bowl, open only at the top, at every moment of the dig (a server stopping in the middle leaves a
 * shallower crater, as safe as a finished one):
 * <ul>
 *   <li>a fluid beside it is filled in ({@link Works#seal}): each block of a fluid that touches the crater becomes
 *   ground, a plug where the fluid was, and nothing flows into the crater, ever; so does a fluid under it (higher
 *   than the swallow point, in the crater, its plug is carved next);</li>
 *   <li>under it, below the swallow point's height, lies a block that holds ({@link #holds}), or it is filled in: the
 *   bottom is solid, nothing falls into a cave below; unless the column was open from the swallow point's height down
 *   to there (air or a plant over a slope that lies lower than the crater's bottom: the column goes on down through
 *   it, and nothing is filled in). Higher up (a hill, a tree) what is under it is carved next;</li>
 *   <li>beside it, below the swallow point's height, lies no cavity: air or a plant there that was not open from that
 *   height down is filled in (the crater never opens into a cave or a hollow beside it);</li>
 *   <li>over the top of a column carved under a roof, sand, gravel or a fluid is filled in (nothing falls or flows in
 *   from above).</li>
 * </ul>
 * A column carved down to its bottom on ground that holds is {@link Works#bottomed} (the rubble goes on it).
 */
public final class CraterRules {
    private CraterRules() {
    }

    /** What a block of the real world is to the crater. */
    public enum Cell {
        /** Air: nothing to carve. */
        AIR,
        /** Nothing to bump into (a plant, a flower, a torch, fire, a cobweb...): carved; holds nothing. */
        PLANT,
        /** Something to bump into, not a whole block (a slab, stairs, a fence, a carpet...): carved; holds nothing. */
        LOOSE,
        /** A whole block: carved; holds. */
        SOLID,
        /** A whole block that falls when nothing holds it (sand, gravel...): carved; holds if it is held itself. */
        FALLING,
        /** Holds a fluid (also a waterlogged block). */
        FLUID,
        /**
         * Never carved nor filled: is in {@code #tremor:protected} or cannot be broken, lies in the spawn protection,
         * outside the world (the build height, the world border) or in a chunk that is not loaded.
         */
        KEEP
    }

    /** The world as the crater sees it. */
    @FunctionalInterface
    public interface Cells {
        Cell at(int x, int y, int z);
    }

    /** Where each column of a crater is carved from, as its {@link Plan} asks: mostly {@link #carveTop}. */
    @FunctionalInterface
    public interface Tops {
        /** The highest block the crater carves in the column at {@code x, z} ({@link Column#top}). */
        int at(int x, int z);
    }

    /**
     * What a dig carves under the swallow point, column by column: the funnel of a crater ({@link CraterShape}) or a
     * rift ({@link RiftShape}).
     */
    public interface Shape {
        /** No column lies farther than this from the swallow point on either axis. */
        int reach();

        /** Blocks its deepest column goes down below the swallow point's height. */
        int depth();

        /** Blocks the column {@code dx, dz} from the swallow point goes down below its height; 0 where none is dug. */
        int depthAt(int dx, int dz);

        /** Layers of rubble put on the bottom of the column. */
        int rubbleAt(int dx, int dz);

        /**
         * Blocks under its top ({@link Tops}) the column begins: the ground over it is left standing as a lip (an
         * overhang). 0 for none.
         */
        default int roofAt(int dx, int dz) {
            return 0;
        }

        /** Layers the column waits after the first ones begin: the order the ground caves in ({@link Dig}). */
        int delayAt(int dx, int dz);

        /**
         * Whether a kept block hangs in the air: its column goes on under it, and the blocks touching it go too, so no
         * pillar of ground is left under it. Else it ends its column for good (a crater's).
         */
        default boolean hangs() {
            return false;
        }
    }

    /** What the dig does to the world; the world must see each change at once. */
    public interface Works {
        /** The block at {@code x, y, z} goes: it is {@link Cell#AIR} afterwards. */
        void carve(int x, int y, int z);

        /**
         * The block at {@code x, y, z} is filled in with ground: it is {@link Cell#SOLID} afterwards. It closes off the
         * block of the crater at {@code fromX, fromY, fromZ} beside it (air by now).
         */
        void seal(int x, int y, int z, int fromX, int fromY, int fromZ);

        /** {@code column} is carved down to its bottom, and the block under it holds. */
        void bottomed(Column column);
    }

    /**
     * The highest block of the column at {@code x, z} the crater carves: the highest block that is not air and has air
     * above it, from {@code top} (the swallow point's height) up to {@code top + reachUp} (the top of a hill, a tree, a
     * thin roof); {@code top} itself if there is none (open ground lower than the swallow point, or a roof thicker than
     * that: the column is carved from {@code top}, under it).
     */
    public static int carveTop(Cells cells, int x, int z, int top, int reachUp) {
        Cell above = cells.at(x, top + reachUp + 1, z);
        for (int y = top + reachUp; y >= top; y--) {
            Cell cell = cells.at(x, y, z);
            if (cell != Cell.AIR && above == Cell.AIR) {
                return y;
            }
            above = cell;
        }
        return top;
    }

    /** Whether the block at {@code x, y, z} holds what lies on it: a whole block, sand or gravel only if held itself. */
    public static boolean holds(Cells cells, int x, int y, int z) {
        Cell cell = cells.at(x, y, z);
        if (cell == Cell.SOLID || cell == Cell.KEEP) {
            return true;
        }
        if (cell != Cell.FALLING) {
            return false;
        }
        Cell below = cells.at(x, y - 1, z);
        return below == Cell.SOLID || below == Cell.FALLING || below == Cell.LOOSE || below == Cell.KEEP;
    }

    /**
     * Whether the block at {@code x, y, z} and every block above it up to {@code top} is air or a plant: open to where
     * the player stood, not a cavity.
     */
    static boolean openFromTop(Cells cells, int x, int y, int z, int top) {
        for (int at = y; at <= Math.max(y, top); at++) {
            Cell cell = cells.at(x, at, z);
            if (cell != Cell.AIR && cell != Cell.PLANT) {
                return false;
            }
        }
        return true;
    }

    /** Whether a kept block lies on any of the six faces of the block. */
    static boolean touchesKeep(Cells cells, int x, int y, int z) {
        return cells.at(x, y + 1, z) == Cell.KEEP || cells.at(x, y - 1, z) == Cell.KEEP
                || cells.at(x + 1, y, z) == Cell.KEEP || cells.at(x - 1, y, z) == Cell.KEEP
                || cells.at(x, y, z + 1) == Cell.KEEP || cells.at(x, y, z - 1) == Cell.KEEP;
    }

    /** A column of the crater: carved from {@link #top} down to {@link #bottom}, unless something stops it first. */
    public static final class Column {
        public final int x;
        public final int z;
        /** The highest block carved ({@link #carveTop}). */
        public final int top;
        /** The lowest block carved: the block under it is the floor. */
        public final int bottom;
        /** Layers it waits after the first columns begin ({@link Shape#delayAt}). */
        public final int delay;
        /** The next height to carve, the highest first; below {@link #bottom} once the column is through. */
        private int next;
        /** Something that may not go stopped the column at {@link #next}. */
        private boolean ended;
        /**
         * The blocks of the column from the swallow point's height down to the last one carved were all air or plants
         * before the dig: what lies under them is open to where the player stood, not a cavity.
         */
        private boolean open = true;

        public Column(int x, int z, int top, int bottom) {
            this(x, z, top, bottom, 0);
        }

        public Column(int x, int z, int top, int bottom, int delay) {
            this.x = x;
            this.z = z;
            this.top = top;
            this.bottom = bottom;
            this.delay = delay;
            this.next = top;
        }

        /** Whether the block at height {@code y} of the column has been carved (or went through as air). */
        public boolean carved(int y) {
            return y > next && y <= top;
        }

        /** Whether something that may not go stopped the column. */
        public boolean ended() {
            return ended;
        }

        /** Whether the column is carved down to its bottom. */
        public boolean through() {
            return !ended && next < bottom;
        }
    }

    /**
     * The columns of a crater under the swallow point: those of its {@link Shape}, the nearest to the centre first (in
     * the order of {@link CraterShape#columns}), each from the top the world gives it ({@link Tops}), or that many blocks
     * under it as the shape leaves a lip ({@link Shape#roofAt}). Planned a place of the shape's square at a time
     * ({@link #step}), so that a large crater, or one under a roof (where the top of each column is looked for block by
     * block), is planned over as many ticks as it takes.
     */
    public static final class Plan {
        private final Shape shape;
        private final int x;
        private final int y;
        private final int z;
        /** Width of the shape's square, centred on the swallow point. */
        private final int side;
        /**
         * The places of the square in the order they are planned: the square of their distance from the centre in the
         * high half, so the nearest come first, and their index in the square (row by row) in the low half, so that
         * places as far come in rows.
         */
        private final long[] places;
        private final List<Column> columns = new ArrayList<>();
        /** The next place to look at. */
        private int next;

        /** The plan of the columns of {@code shape} under the swallow point {@code x, y, z} (the player's feet). */
        public Plan(Shape shape, int x, int y, int z) {
            this.shape = shape;
            this.x = x;
            this.y = y;
            this.z = z;
            int reach = shape.reach();
            side = 2 * reach + 1;
            places = new long[side * side];
            for (int index = 0; index < places.length; index++) {
                int dx = index % side - reach;
                int dz = index / side - reach;
                places[index] = (long) (dx * dx + dz * dz) << 32 | index;
            }
            Arrays.sort(places);
        }

        /**
         * Looks at the next place of the square: if the crater goes down there, plans its column from the top
         * {@code tops} gives it. False once every place has been looked at.
         */
        public boolean step(Tops tops) {
            if (done()) {
                return false;
            }
            int index = (int) places[next++];
            int dx = index % side - shape.reach();
            int dz = index / side - shape.reach();
            int depth = shape.depthAt(dx, dz);
            if (depth > 0) {
                int top = tops.at(x + dx, z + dz) - shape.roofAt(dx, dz);
                if (top >= y - depth) {
                    columns.add(new Column(x + dx, z + dz, top, y - depth, shape.delayAt(dx, dz)));
                }
            }
            return true;
        }

        /** Whether every place has been looked at. */
        public boolean done() {
            return next >= places.length;
        }

        /** How many places have been looked at. */
        public int looked() {
            return next;
        }

        /** How many places the shape's square has. */
        public int places() {
            return places.length;
        }

        /** The dig of the columns planned (all of them once {@link #done}); asked once. */
        public Dig dig() {
            return new Dig(y, columns, shape.hangs());
        }
    }

    /**
     * A crater from its plan to the end of its dig, spread over ticks (SPEC 16): {@link #run} takes a step at a time,
     * a place of the {@link Plan} or a block of the {@link Dig}, for as long as the tick allows, and the next run goes
     * on where it stopped. It stops only between two steps, and every step of the dig leaves the crater closed: stopped
     * after any tick, or for good, the crater is a closed bowl, only shallower.
     */
    public static final class Digging {
        private final Plan plan;
        /** Null while the columns are planned. */
        private Dig dig;

        public Digging(Plan plan) {
            this.plan = plan;
        }

        /**
         * Takes steps while {@code more} says so (asked before each): plans the next place, or, once the plan is made,
         * digs the next block ({@link Dig#step}). True if it stopped because {@code more} said no, false once there
         * is nothing left to do.
         */
        public boolean run(Cells cells, Tops tops, Works works, BooleanSupplier more) {
            while (more.getAsBoolean()) {
                if (dig == null) {
                    if (!plan.step(tops)) {
                        dig = plan.dig();
                    }
                } else if (!dig.step(cells, works)) {
                    return false;
                }
            }
            return true;
        }

        /** The dig goes on in the next chunk ({@link Dig#nextChunk}); nothing while the columns are planned. */
        public void nextChunk() {
            if (dig != null) {
                dig.nextChunk();
            }
        }

        public Plan plan() {
            return plan;
        }

        /** The dig, or null while the columns are planned. */
        public Dig dig() {
            return dig;
        }
    }

    /**
     * The dig of a crater: its columns, each from its top down to its bottom. A block's layer is how far it lies under
     * the highest top, plus the delay of its column ({@link Column#delay}): the ground caves in from the top down, and
     * sooner where the shape wants it sooner. It goes a chunk (16 by 16 blocks) at a time, in a chunk a layer at a time,
     * its columns in their order (the nearest to the centre first), on in the next chunk when asked ({@link #nextChunk}),
     * the chunks whose blocks begin first first: so the blocks dug between two asks lie in one chunk while it has any
     * (the client rebuilds every chunk section a changed block is in, and those beside it it touches; a crater dug a
     * layer at a time across its whole width changed blocks in some four sections a tick). A chunk goes no further than
     * the pass ({@value #PASS} layers) all of them are in; once none has a block left in it, the next pass begins: no
     * chunk is more than a pass ahead of another. A block at a time ({@link #step}).
     */
    public static final class Dig {
        /** Layers of a pass: a chunk gets as many ahead of the next for a moment. */
        public static final int PASS = 4;
        private final boolean hangs;
        private final int top;
        private final List<Column> columns;
        private final Map<Long, Column> byPosition = new HashMap<>();
        /** The columns by the chunk they lie in, the chunk whose blocks begin first first. */
        private final List<List<Column>> chunks;
        private final int lowest;
        private final int highest;
        private final int passes;
        /** The pass: the blocks of layers below {@code (pass + 1) * PASS} may go. */
        private int pass;
        /** The chunk being dug, and in each chunk the next layer and the next of its columns to look at. */
        private int chunk;
        private final int[] layers;
        private final int[] indices;

        /**
         * @param top     the swallow point's height (the block the player's feet were in)
         * @param columns the crater's columns, the nearest to the centre first
         */
        public Dig(int top, List<Column> columns) {
            this(top, columns, false);
        }

        /** As {@link #Dig(int, List)}; {@code hangs}: a kept block hangs in the air ({@link Shape#hangs}). */
        public Dig(int top, List<Column> columns, boolean hangs) {
            this.hangs = hangs;
            this.top = top;
            this.columns = List.copyOf(columns);
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            Map<Long, List<Column>> byChunk = new LinkedHashMap<>();
            for (Column column : this.columns) {
                byPosition.put(key(column.x, column.z), column);
                byChunk.computeIfAbsent(key(column.x >> 4, column.z >> 4), k -> new ArrayList<>()).add(column);
                low = Math.min(low, column.bottom);
                high = Math.max(high, column.top);
            }
            lowest = low;
            highest = high;
            int last = -1;
            for (Column column : this.columns) {
                last = Math.max(last, layerOf(column, column.bottom));
            }
            passes = this.columns.isEmpty() ? 0 : last / PASS + 1;
            chunks = new ArrayList<>(byChunk.values());
            chunks.sort(Comparator.comparingInt(this::firstLayer));
            layers = new int[chunks.size()];
            indices = new int[chunks.size()];
        }

        /** The layer of the block at height {@code y} of {@code column}: when it goes. */
        public int layerOf(Column column, int y) {
            return highest - y + column.delay;
        }

        /** The first layer of any column of {@code chunk}. */
        private int firstLayer(List<Column> chunk) {
            int first = Integer.MAX_VALUE;
            for (Column column : chunk) {
                first = Math.min(first, layerOf(column, column.top));
            }
            return first;
        }

        /** The pass being dug (from 0; {@link #passes} once the dig is over). */
        public int pass() {
            return pass;
        }

        public int passes() {
            return passes;
        }

        /** The lowest block any column goes down to. */
        public int lowest() {
            return lowest;
        }

        /** The highest block any column is carved from. */
        public int highest() {
            return highest;
        }

        public List<Column> columns() {
            return columns;
        }

        /** The crater's column at {@code x, z}, or null. */
        public Column column(int x, int z) {
            return byPosition.get(key(x, z));
        }

        /** Whether a kept block hangs in the air ({@link Shape#hangs}) rather than ending its column. */
        public boolean hangs() {
            return hangs;
        }

        /** Whether every column is through or stopped. */
        public boolean done() {
            return pass >= passes;
        }

        /**
         * Looks at the next block of the dig: carves it or stops its column, then closes the crater around it; false
         * once there is nothing left to look at.
         */
        public boolean step(Cells cells, Works works) {
            // The chunks one after another, from this one, none with a block left in the pass.
            int idle = 0;
            while (pass < passes) {
                if (step(cells, works, chunk)) {
                    return true;
                }
                chunk = (chunk + 1) % chunks.size();
                if (++idle >= chunks.size()) {
                    pass++;
                    idle = 0;
                }
            }
            return false;
        }

        /** Digs the next block of chunk {@code c} in this pass; false if it has none left. */
        private boolean step(Cells cells, Works works, int c) {
            List<Column> in = chunks.get(c);
            for (; layers[c] < (pass + 1) * PASS; layers[c]++, indices[c] = 0) {
                while (indices[c] < in.size()) {
                    Column column = in.get(indices[c]++);
                    int y = highest + column.delay - layers[c];
                    if (!column.ended && y <= column.top && y >= column.bottom) {
                        dig(cells, works, column, y);
                        return true;
                    }
                }
            }
            return false;
        }

        /** The dig goes on in the next chunk. */
        public void nextChunk() {
            if (!chunks.isEmpty()) {
                chunk = (chunk + 1) % chunks.size();
            }
        }

        private void dig(Cells cells, Works works, Column column, int y) {
            int x = column.x;
            int z = column.z;
            Cell cell = cells.at(x, y, z);
            boolean ground = cell != Cell.AIR && cell != Cell.PLANT;
            if (hangs && cell == Cell.KEEP) {
                // A rift leaves it hanging in the air, no pillar of ground under it (the owner, 2026-11-19).
                if (y <= top) {
                    column.open = false;
                }
                column.next = y - 1;
                return;
            }
            if (cell == Cell.KEEP || ground && !hangs && touchesKeep(cells, x, y, z)) {
                column.ended = true;
                return;
            }
            if (cell != Cell.AIR) {
                works.carve(x, y, z);
            }
            if (y <= top && ground) {
                column.open = false;
            }
            column.next = y - 1;
            // Under it, below the swallow point's height: a block that holds (a fluid is plugged), or, open from the
            // top, the air over a slope (the column goes on through it, unfilled). Higher up, what is under it goes
            // next; a fluid there is plugged all the same, and its plug carved next (no water lies open in the crater).
            Cell under = cells.at(x, y - 1, z);
            boolean openBelow = column.open && (under == Cell.AIR || under == Cell.PLANT);
            if (under == Cell.FLUID
                    || y - 1 < top && !openBelow && under != Cell.KEEP && !holds(cells, x, y - 1, z)) {
                works.seal(x, y - 1, z, x, y, z);
            }
            side(cells, works, x + 1, y, z, x, z);
            side(cells, works, x - 1, y, z, x, z);
            side(cells, works, x, y, z + 1, x, z);
            side(cells, works, x, y, z - 1, x, z);
            if (y == column.top && cell != Cell.AIR) {
                // The roof over a column carved under it.
                Cell over = cells.at(x, y + 1, z);
                if (over == Cell.FLUID || over == Cell.FALLING) {
                    works.seal(x, y + 1, z, x, y, z);
                }
            }
            if (y == column.bottom && holds(cells, x, y - 1, z)) {
                works.bottomed(column);
            }
        }

        /**
         * Closes the crater at the side of the block at {@code fromX, y, fromZ}, carved (or gone through as air): a
         * fluid or a cavity at {@code x, y, z} is filled in. A fluid in a column of the crater that has not got there
         * yet is filled in all the same (that column carves the plug when it gets there, unless it has stopped).
         */
        private void side(Cells cells, Works works, int x, int y, int z, int fromX, int fromZ) {
            Column column = byPosition.get(key(x, z));
            if (column != null && column.carved(y)) {
                return;
            }
            Cell cell = cells.at(x, y, z);
            if (cell == Cell.FLUID
                    || (cell == Cell.AIR || cell == Cell.PLANT) && y < top && !open(cells, column, x, y, z)) {
                works.seal(x, y, z, fromX, y, fromZ);
            }
        }

        /**
         * Whether the block at {@code x, y, z} (air or a plant, below the swallow point's height, not carved) was open to
         * where the player stood before the dig: if it lies in a column of the crater that has not got there yet, that
         * column's blocks above it were all air or plants: those it carved (its {@code open}) and those it has not got
         * to yet, as they are (a column of another chunk may be a pass behind); otherwise the blocks above it are now.
         */
        private boolean open(Cells cells, Column column, int x, int y, int z) {
            if (column != null && !column.ended && y <= column.top && y >= column.bottom) {
                return column.open && openFromTop(cells, x, y + 1, z, Math.min(column.next, top));
            }
            return openFromTop(cells, x, y, z, top);
        }

        private static long key(int x, int z) {
            return (long) x << 32 | (z & 0xFFFFFFFFL);
        }
    }
}
