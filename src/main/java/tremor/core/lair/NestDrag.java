package tremor.core.lair;

import tremor.core.shape.NestStrand;

/**
 * A main nest's strand takes a player as a film (the owner, 2026-12-03: «как игрока хватает лоза и тянет за ноги ...
 * к основному гнезду ... и в воздухе держит верх ногами, и ты должен ножницами или мечом/топором обрубить сверху
 * щупальца которые тебя держат»): its end coils round both legs ({@link #COIL}), the strand draws back toward its nest
 * along its own way pulling the player feet first over the floor ({@link #arc}), at the nest its tentacles rise and
 * lift them by the feet, head down ({@link #GROW}, {@link #LIFT}), and hold them there until the tentacles are struck
 * through ({@link #strike}); then they drop and stand up ({@link #DROP}). Ticks from the grab. Plain Java: the server
 * keeps the time and counts the strikes, every client draws from the same numbers.
 */
public final class NestDrag {
    /** The strand's end coils round the legs over this long (ticks), the player standing. */
    public static final int COIL = 12;
    /** Pulled off their feet onto their back over this long (ticks) as the drag sets off. */
    public static final int FALL = 10;
    /**
     * The drag's pace (blocks a tick: 3.5 a second, steady), reached and left over this long (ticks) at its two ends. The
     * owner, 2026-12-04: «не надо рывками, его должно быстро тянуть просто не ровно как по рельсам».
     */
    public static final double PACE = 0.175;
    public static final int EASE = 10;
    /** At the nest its tentacles grow up to the feet over this long (ticks), then lift the player over this long. */
    public static final int GROW = 12, LIFT = 18;
    /** Hung this long (ticks) and not free, the nest wakes its cave. */
    public static final int WAKE = 120;
    /** Cut free: they fall onto their back, lie, stand up (ticks each). */
    public static final int DROP_FALL = 8, DROP_LIE = 6, DROP_STAND = 14, DROP = DROP_FALL + DROP_LIE + DROP_STAND;
    /**
     * So many tentacles hold the feet; the strand hauling them is struck as one more ({@link #hits} of this); a stroke at
     * the heart in the tulip's open cup is told as this one ({@code tremor.core.lair.NestHeart}), at one of its snakes as
     * this one and on ({@link NestSnake}); a blow on its shut cup's petals as {@link #PETAL} (heard right at it); a bare
     * hand at its heart as {@link #HAND} ({@link NestHand}; its {@code at}: 2 the use key pressed, 1 held on, 0 let go).
     */
    public static final int TENTACLES = 3, HAUL = 3, HEART = 4, SNAKE = 5, PETAL = 8, HAND = 9;
    /**
     * The hauling strand lifts off the floor this far ahead of the legs (blocks of its way) and its lifted end up to the
     * coil counts as this much of it: where a stroke {@code at} blocks from the legs along it falls on its way ({@link #cutArc}).
     */
    public static final double LAND = 0.9, COME = 1.0;

    /** Where on the way a stroke {@code at} blocks from the legs along the hauling strand falls, its feet {@code arc} along the way. */
    public static double cutArc(double arc, double at) {
        double lift = Math.max(0, arc - LAND);
        return Math.max(0, Math.min(lift, lift - (at - COME)));
    }
    /**
     * A part of the creature's flesh struck (a tentacle, a strand, a snake; a hollow's strand, boil or feeler) is through
     * at {@link #THROUGH}: each blow takes its damage of the part's life ({@link #strike(int, double, double)}), as a blow
     * at a mob does, so a better weapon cuts sooner (point 9 of briefs/fixes-nests.md; the owner, 2026-12-06: «игрок с
     * деревянным мечом и с незеритовым должны одинаково бить по количеству, наверное это странно, ведь игрок
     * прокачивается»); one player's strikes count {@link #GAP} ticks apart at the closest (4 a second), so that weak
     * blows in a hurry never cut sooner than full swings.
     */
    public static final int THROUGH = 240, GAP = 5;
    /** An iron sword's full swing (its attack): the measure the parts' lives are set by. Shears cut as one. */
    public static final double IRON = 6;
    /**
     * The life of a snake of a nest's tulip, a hollow's boil, an ear's feeler (what took three blade strikes before):
     * three full swings of an iron sword or of shears, two of a netherite sword or an iron axe, four of a wooden or a
     * stone sword, sixteen of a bare hand (a boil and a feeler count a hand's blows their own way).
     */
    public static final double STRAND_LIFE = 16;
    /**
     * The life of a hollow's boil of the parts' three blows: three full swings of an iron sword, two of a diamond or a
     * netherite one (the owner, 2026-12-06: «Нарыв алмазный пусть уже будет 2»), four of a wooden one, three of a stone one;
     * an overgrown way's boil of fewer blows so much less ({@code HollowPart#life}).
     */
    public static final double BOIL_LIFE = 14;
    /**
     * A strand hauling someone to its nest (the owner's numbers, 2026-12-06: «железный 3 удара, алмаз, незерит 2 удара,
     * ножницы 1 удар, рукой 7 ударов»): its life by a weapon's damage (iron 3, diamond and netherite 2, wooden 4, stone
     * 3), and a bare hand's and shears' own blows.
     */
    public static final double HAUL_LIFE = 14;
    public static final int HAUL_HAND = 7, HAUL_SHEARS = 1;
    /**
     * A strand clinging to someone's legs in a lair's closing (his numbers: «железным мечом пусть будет 2 клика, ножницами
     * 1, рукой 4»): iron 2, wooden and stone 3 by damage, a bare hand's and shears' own blows.
     */
    public static final double CLING_LIFE = 12;
    public static final int CLING_HAND = 4, CLING_SHEARS = 1;
    /**
     * A tentacle holding a hung player is cut through by blows taking this much of it ({@link #blow}): a full swing of an
     * iron sword (6), of shears (as an iron sword) or of an axe cuts one, a wooden sword's two, a bare hand's six; a swing
     * not come back takes less. Point 8 of briefs/fixes-nests.md (the hung one needed 9 blade blows to get free and only
     * 7 to kill the heart, so nobody cut the tentacles); the owner, 2026-12-06: «Но вообще мне механика да, делаем так».
     */
    public static final double TENTACLE_LIFE = 6;
    /**
     * The player hangs this far from the nest's middle (blocks of the way), outside its tulip's open cup ({@link #CUP}),
     * their feet this high over the floor; cut free, their feet go back along the way as the body falls, at most this far
     * (blocks), so the head lands where it hung, clear of the nest, and they lie and stand up on the floor they were
     * dragged over ({@link #back}). The owner, 2026-12-03: «падает он пока плохо прям в само гнездо»; 2026-12-04, on the
     * tulip: «если несколько игроков будет сразу, то наверное будет корректно держать игрока вне чаши».
     */
    public static final double HANG_OFF = 2.5, FEET_UP = 3.24, DROP_BACK = 1.6;
    /** The tulip's petals, open as a cup, reach this far from its middle (blocks across): nobody stands or hangs nearer. */
    public static final double CUP = 1.95;

    /** The feet's arc along the way at the grab and where the drag ends; how long it takes (ticks). */
    public final double from, to;
    public final int drag;
    /** The drag's speeding up (and slowing down) and its top pace (blocks a tick): a short one never reaches the pace. */
    private final double ramp, top;

    public NestDrag(double from, double to) {
        this.from = from;
        this.to = Math.min(from, to);
        double length = this.from - this.to;
        if (length >= PACE * EASE) {
            ramp = EASE;
            top = PACE;
            drag = (int) Math.ceil(length / PACE + EASE);
        } else {
            ramp = Math.sqrt(length * EASE / PACE); // the same speeding up, half the time each way
            top = PACE * ramp / EASE;
            drag = (int) Math.ceil(2 * ramp);
        }
    }

    /** When the drag sets off, ends, the player hangs (ticks from the grab). */
    public int off() {
        return COIL;
    }

    public int end() {
        return COIL + drag;
    }

    public int hang() {
        return COIL + drag + GROW + LIFT;
    }

    /** The feet's arc along the way {@code t} ticks after the grab: still, eased in, at the pace, eased out, still. */
    public double arc(double t) {
        double s = t - COIL, length = from - to;
        if (s <= 0 || length <= 0) {
            return from;
        }
        double whole = length / top + ramp; // speeding up and slowing down take half as long again as the pace would
        if (s >= whole) {
            return to;
        }
        double a = top / ramp, gone;
        if (s < ramp) {
            gone = a * s * s / 2;
        } else if (s <= whole - ramp) {
            gone = top * ramp / 2 + top * (s - ramp);
        } else {
            double left = whole - s;
            gone = length - a * left * left / 2;
        }
        return from - Math.min(length, gone);
    }

    /**
     * Where along {@code way} (its nest's middle cell {@code at}) the drag ends: the first point this far
     * ({@link #HANG_OFF}) from the nest's middle across; the tip {@code tip} if it is not out so far.
     */
    public static double hangArc(NestStrand.Way way, int[] at, double tip) {
        for (double arc = 0; arc < tip; arc += NestStrand.STEP) {
            double[] p = way.point(arc);
            if (Math.hypot(p[0] - at[0] - 0.5, p[2] - at[2] - 0.5) >= HANG_OFF) {
                return arc;
            }
        }
        return tip;
    }

    /** Two bodies a nest's strands hang at once hang at least this far apart (blocks across), at most this much past {@link #HANG_OFF}. */
    public static final double APART = 1.5;

    /**
     * The same, at least {@link #APART} across from each of {@code taken} (where the nest's other strands hang theirs,
     * {x, z} as the way's points): the first such arc out to {@link #HANG_OFF} and {@link #APART} more from the nest's
     * middle, else the one in that ring farthest from them; the tip if it is not out so far.
     */
    public static double hangArc(NestStrand.Way way, int[] at, double tip, java.util.List<double[]> taken) {
        double best = -1, bestFar = -1;
        for (double arc = 0; arc < tip; arc += NestStrand.STEP) {
            double[] p = way.point(arc);
            double off = Math.hypot(p[0] - at[0] - 0.5, p[2] - at[2] - 0.5);
            if (off < HANG_OFF) {
                continue;
            }
            if (off > HANG_OFF + APART) {
                break;
            }
            double far = Double.MAX_VALUE;
            for (double[] t : taken) {
                far = Math.min(far, Math.hypot(p[0] - t[0], p[2] - t[1]));
            }
            if (far >= APART) {
                return arc;
            }
            if (far > bestFar) {
                bestFar = far;
                best = arc;
            }
        }
        return best >= 0 ? best : hangArc(way, at, tip);
    }

    /**
     * The held player's own view rolled (degrees): upside down while their body hangs head down and the view is in their
     * eyes ({@code eyes}: how far, 0..1), eased in with the lift ({@code tilt}: degrees tipped back, head down at 180)
     * and out with the drop. The owner, 2026-12-03: «может тогда вместо инверсии попробовать перевернуть прям полностью
     * изображение?»
     */
    public static double roll(double tilt, double eyes) {
        double k = Math.max(0, Math.min(1, (tilt - 90) / 90));
        return 180 * k * k * (3 - 2 * k) * Math.max(0, Math.min(1, eyes));
    }

    /**
     * The mouse's turn and nod ({@code yaw}, {@code pitch}: degrees as the game gave them) turned with a view rolled
     * {@code roll} degrees ({@link #roll}), so that the look goes across the screen the way the mouse goes: upside down,
     * down on the mouse is still down on the screen, not up, and right is right. The owner, 2026-12-08: «управление по
     * моему инвенртировано когда весишь верх ногами. типа мыфшку вниз опускаешь а взгляд вверх».
     */
    public static double[] mouse(double yaw, double pitch, double roll) {
        double r = Math.toRadians(roll), c = Math.cos(r), s = Math.sin(r);
        return new double[]{yaw * c - pitch * s, yaw * s + pitch * c};
    }

    /**
     * How far the tentacles have turned the body they hang about the upright (degrees, from the way's facing; half a turn:
     * its chest to them) {@code s} ticks after they began, just before it is up: half a turn one way or the other in one
     * easy twist, eased in and out over {@link #TWIST} ticks or a little more, carried a few degrees past by its weight and
     * settling back; then it stays facing them, swaying a few degrees as a weight on them. Its way and its pace are its
     * own by the nest's {@code seed} and the hold's {@code holdAt}, the same on every client. The owner, 2026-12-04:
     * «когда щупальца его разворачивают, то тогда он уже может их рубить и тд»; on the three pulls it was: «я не понял
     * зачем эти рывки, щупальца ведь легко типа перекрутят игрока».
     */
    public static double turned(long seed, long holdAt, double s) {
        if (s <= 0) {
            return 0;
        }
        java.util.Random r = new java.util.Random(tremor.core.math.SeedMix.of(seed, holdAt));
        double way = r.nextBoolean() ? 180 : -180, twist = TWIST + 5 * r.nextDouble(), past = 0.025 + 0.015 * r.nextDouble();
        double settle = 10 + 4 * r.nextDouble(), phase = 2 * Math.PI * r.nextDouble();
        // The weight swells past through the twist's second half, furthest just after it, and settles back.
        double swell = 0.5 * twist, peak = twist + 3;
        double done = smoother(s / twist) + past * (smooth((s - swell) / (peak - swell)) - smooth((s - peak) / settle));
        double at = peak + settle;
        return way * done + 4 * smooth((s - at) / 20) * Math.sin(2 * Math.PI * (s - at) / 61 + phase);
    }

    /** The tentacles' twist of the hung body takes this long at least (ticks; up to 5 more by the seed). */
    public static final double TWIST = 18;

    /**
     * A hit on a hung body swings it from its feet as a weight on a rope, away from the side the hit came from: a hit as
     * hard as vanilla's (its knockback 0.4: a sword's stroke, a tick's bite, a snake's strike) swings it out some
     * {@link #SWING} degrees, a harder one up to {@link #SWING_MOST}, a swing every {@link #SWING_PERIOD} ticks, its reach
     * halving every {@link #SWING_HALF} ticks (under a degree some 2.5 s on); with a slight twist about its own long axis,
     * out to some {@link #TWIST_HIT} degrees, dying out sooner. Hits one on another add up to {@link #SWAY_MOST} degrees
     * of swing at most, {@link #TWIST_MOST} of twist. The owner, 2026-12-05: «а можно ли сделать чтоб его будто
     * покачивало от удара пока он висит?»; «ну качать получается от ног к телу, но наверное не сильно чтоб игрока не
     * укачало, может даже чтоб слегка могло покрутить от центральной оси вправо влево, но так чтоб он мог дотянуться
     * центром экрана до щупалец/сердца».
     */
    public static final double SWING = 7, SWING_MOST = 11, SWING_PERIOD = 40, SWING_HALF = 14, TWIST_HIT = 4,
            TWIST_PERIOD = 30, TWIST_HALF = 10, SWAY_MOST = 12, TWIST_MOST = 6;
    /** A vanilla hit's knockback, the measure of a hit's swing. */
    public static final double KNOCK = 0.4;

    /** How far (degrees) a hit {@code strength} hard (its knockback) has swung the body out {@code s} ticks after it. */
    public static double swing(double s, double strength) {
        return wave(s, Math.min(SWING_MOST, SWING * strength / KNOCK), SWING_PERIOD, SWING_HALF);
    }

    /** How far (degrees) a hit {@code strength} hard has twisted the body about its long axis {@code s} ticks after it. */
    public static double twist(double s, double strength) {
        return wave(s, Math.min(TWIST_HIT * SWING_MOST / SWING, TWIST_HIT * strength / KNOCK), TWIST_PERIOD, TWIST_HALF);
    }

    /** A swing from rest {@code s} ticks after a push, its first reach out {@code most}, its period and half-life (ticks). */
    private static double wave(double s, double most, double period, double half) {
        if (s <= 0) {
            return 0;
        }
        // The first reach out comes a little before a quarter period, where the damped sine peaks.
        double w = 2 * Math.PI / period, d = Math.log(2) / half, peak = Math.atan(w / d) / w;
        return most * Math.exp(-d * (s - peak)) * Math.sin(w * s) / Math.sin(w * peak);
    }

    private static double smoother(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * t * (t * (6 * t - 15) + 10);
    }

    /**
     * Lying on its back, a body is this long from its feet to its hips, its legs, and from its hips to its hands over
     * its head, its trunk (blocks). The trunk rests on the edge under its middle, about {@link #TRUNK_MIDDLE} along it,
     * rising at most {@link #RISE} (degrees) over a step behind it and dipping at most {@link #DIP} toward lower ground;
     * the legs droop off an edge over {@link #DROOP} of the slide, as they would fall, and rise onto a step at once.
     */
    public static final double LEGS = 0.70, TRUNK = 1.30, TRUNK_MIDDLE = 0.55, DIP = 15, RISE = 40, DROOP = 0.35;

    /**
     * How a body lying on its back, dragged feet first along {@code way} with its feet at {@code arc}, lies on the
     * ground under it instead of at its feet's height: {its trunk's slope (degrees, head up), how far its hips are raised
     * off the way's floor under them (blocks), how far its legs are turned at the hips toward the floor from the trunk's
     * line (degrees; less than none: up)}, its hips {@link #LEGS} along the way behind its feet. The trunk lies as a
     * straight plank would on the highest ground under it, resting on the edge under its middle; the legs lie on what is
     * ahead of the hips or hang. Dragged off a step the legs hang down over its edge while the trunk still lies on the
     * step, its hips at the edge; then the trunk slides off after them, the hips going down in front of the step and the
     * trunk on its edge (at most {@link #RISE}), the legs on the floor. Up a step the legs rise onto it first and the
     * trunk follows over the edge, its head dipping a little over the lower ground. Never in the ground but for the very
     * top of the head sliding off a step's face; eased over each edge, of the way's own heights, the same on every
     * client. The owner, 2026-12-03: «пока щупальца тащит к гнезду, то верхняя половину игрока может проваливаться в
     * блоки ... было бы круто если бы тело слегка адаптировалось под рельеф»; 2026-12-04: «игрок ещё взлетает на
     * перепадах высот», «ну и в обратную сторону тоже может, типа ноги выше на блок а тело ниже. учитывать это.»
     */
    public static double[] lying(NestStrand.Way way, double arc) {
        double hips = arc + LEGS, slope = 0, raise = 0;
        for (int j = -2; j <= 2; j++) { // over half a block of the slide, so an edge met tips it, never jerks it
            double[] t = trunk(way, hips + 0.12 * j);
            slope += t[0] / 5;
            raise += t[1] / 5;
        }
        double droop = 0;
        for (int j = 0; j < 8; j++) { // as the hips were a moment ago: off an edge no faster than legs would fall
            droop += legs(way, hips + DROOP * j / 7, raise) / 8;
        }
        return new double[]{slope, raise, Math.min(legs(way, hips, raise), droop) - slope};
    }

    /** The trunk's {slope, raise} with its hips at {@code arc} alone: a plank on the upper hull of the ground behind them. */
    private static double[] trunk(NestStrand.Way way, double arc) {
        double[] f = way.along(arc);
        double[] hs = new double[96], ys = new double[96];
        int n = 1; // the hips' own floor, at 0, 0
        for (double s = 0.05; s < TRUNK + 4 && n < hs.length; s += 0.05) {
            double[] p = way.along(arc + s);
            double h = Math.hypot(p[0] - f[0], p[2] - f[2]), dy = p[1] - f[1];
            if (h >= TRUNK) {
                break;
            }
            if (dy > 0) {
                dy *= 1 - smooth((h - TRUNK + 0.4) / 0.4); // the very top eased, so it slides off a step, never drops
            }
            int i = n++;
            for (; i > 1 && (hs[i - 1] > h || hs[i - 1] == h && ys[i - 1] > dy); i--) { // by distance: the way may wind
                hs[i] = hs[i - 1];
                ys[i] = ys[i - 1];
            }
            hs[i] = h;
            ys[i] = dy;
        }
        int m = 0; // the ground's upper hull, what a plank lying on it touches (in place: m <= i)
        for (int i = 0; i < n; i++) {
            while (m >= 2 && (hs[m - 1] - hs[m - 2]) * (ys[i] - ys[m - 2]) - (ys[m - 1] - ys[m - 2]) * (hs[i] - hs[m - 2]) >= 0) {
                m--;
            }
            hs[m] = hs[i];
            ys[m++] = ys[i];
        }
        if (m < 2) {
            return new double[]{0, 0};
        }
        double angle = 0;
        for (int c = 0; c < 7; c++) { // the hull's edges under its middle
            double at = TRUNK_MIDDLE - 0.3 + 0.1 * c;
            int k = 1;
            while (k < m - 1 && hs[k] < at) {
                k++;
            }
            angle += Math.toDegrees(Math.atan2(ys[k] - ys[k - 1], hs[k] - hs[k - 1])) / 7;
        }
        double slope = Math.max(-DIP, Math.min(RISE, angle)), tan = Math.tan(Math.toRadians(slope)), raise = 0;
        for (int i = 0; i < m; i++) {
            raise = Math.max(raise, ys[i] - hs[i] * tan); // on the ground under it, never in it
        }
        return new double[]{slope, raise};
    }

    /**
     * The angle (degrees down from level toward the feet; less than none: up) of the legs from hips raised {@code raise}
     * over the way's floor at {@code hips}: as far down as they go before they touch what is ahead of them within their
     * length, at most straight down; up as far as a step in their way makes them.
     */
    private static double legs(NestStrand.Way way, double hips, double raise) {
        double[] h = way.along(hips), fs = new double[32], gs = new double[32];
        int n = 0;
        for (double s = 0.05; s < LEGS + 0.6 && n < fs.length; s += 0.05) {
            double[] p = way.along(hips - s);
            double f = Math.hypot(p[0] - h[0], p[2] - h[2]);
            if (f > LEGS + 0.06) {
                break;
            }
            fs[n] = f;
            gs[n++] = p[1] - h[1] - raise;
        }
        double lo = -88;
        for (double a = 88; a > -88; a -= 4) {
            if (clears(fs, gs, n, a)) {
                lo = a;
                break;
            }
        }
        double hi = Math.min(88, lo + 4);
        for (int i = 0; i < 4 && hi > lo; i++) {
            double mid = (lo + hi) / 2;
            if (clears(fs, gs, n, mid)) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** Whether legs at {@code angle} from the hips keep out of the ground ahead ({@code fs} on from the hips, {@code gs} up). */
    private static boolean clears(double[] fs, double[] gs, int n, double angle) {
        double r = Math.toRadians(angle), reach = LEGS * Math.cos(r), tan = Math.tan(r), end = -LEGS * Math.sin(r);
        for (int i = 0; i < n; i++) {
            if (fs[i] < 0.03) {
                continue; // the step's face the hips are against: the legs lie along it
            }
            if (fs[i] <= reach ? -fs[i] * tan < gs[i] - 0.01 : fs[i] <= reach + 0.06 && end < gs[i] - 0.01) {
                return false; // the legs through the ground there, or their end on it
            }
        }
        return true;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * How far back along the way from where they hung the feet are {@code u} ticks after the drop: as far as the falling
     * body's head swings out over them (it tips onto its back over {@link #DROP_FALL}, eased), then lying, still.
     */
    public static double back(double u) {
        double k = Math.max(0, Math.min(1, u / DROP_FALL));
        return DROP_BACK * Math.sin(Math.PI / 2 * k * k * (3 - 2 * k));
    }

    /**
     * What a blow takes from a part of the creature's flesh, by the weapon's damage and not its kind: as a blow at a mob,
     * the weapon's {@code attack} as far as the swing has come back ({@code charge} 0..1), half again {@code critical}
     * ({@link NestHeart#damage}), and its enchantments' {@code bonus} (Sharpness) as far as the swing has come back, as
     * vanilla adds it. The owner, 2026-12-06: «игрок с деревянным мечом и с незеритовым должны одинаково бить по
     * количеству, наверное это странно, ведь игрок прокачивается».
     */
    public static double blow(double attack, double bonus, double charge, boolean critical) {
        return NestHeart.damage(attack, charge, critical) + Math.max(0, bonus) * Math.max(0, Math.min(1, charge));
    }

    /**
     * How far through ({@link #THROUGH}) a part that takes {@code life} of blows' damage is, struck so far {@code hits},
     * after a blow of {@code damage}: a step at the least.
     */
    public static int strike(int hits, double damage, double life) {
        return Math.min(THROUGH, hits + Math.max(1, (int) Math.ceil(THROUGH * damage / life - 1e-9)));
    }

    /** The blows of {@code damage} each that a part of {@code life} takes to go through. */
    public static int blows(double damage, double life) {
        int hits = 0, n = 0;
        while (hits < THROUGH) {
            hits = strike(hits, damage, life);
            n++;
        }
        return n;
    }

    /** The hits of tentacle {@code k} of {@code packed} (8 bits each), and {@code packed} with them {@code hits}. */
    public static int hits(int packed, int k) {
        return packed >>> 8 * k & 0xFF;
    }

    public static int hits(int packed, int k, int hits) {
        return packed & ~(0xFF << 8 * k) | (hits & 0xFF) << 8 * k;
    }

    /** Whether every tentacle of {@code packed} is struck through. */
    public static boolean free(int packed) {
        for (int k = 0; k < TENTACLES; k++) {
            if (hits(packed, k) < THROUGH) {
                return false;
            }
        }
        return true;
    }
}
