package tremor.core.behavior;

/**
 * How the main creature grows over a player's own played days (the owner, 2026-12-06: «делай рост главной твари»; the
 * numbers of the note on its growth, the reach sooner by his word: «дальность хвата игрока чтоб чуть быстрее наверное
 * повышалась»). The days are the game's own play-time statistic of the player (20 minutes a day, kept over a death),
 * so a newcomer on an old server starts at level 0, which is the creature as it always was. A tremor takes the level
 * of the player it hunts. Every number it changes is in the table below, one value per level (the owner: a full
 * table, no vague words); a value of the config tuned by hand grows by the same ratio, and the difficulty's own
 * factors still come on top. Plain Java.
 * <p>
 * Where the later parts of the growth would hook in (not built): a faster hunt, in the stage speed of
 * {@code TremorMind.motion}; traps, where it leaves its listeners ({@code Listeners.lost}); the pack, at the natural
 * spawn too, with {@code Joining} told to keep them apart; a new level's advancement, where {@code GrowthLevels} reads a
 * player's level; the respite after a won hollow, a lower level there for a while.
 */
public final class Growth {
    /** The highest level. */
    public static final int MAX = 4;
    /** On the mod's calm difficulty it grows no further than this. */
    public static final int CALM_MAX = 2;
    /** A played day: 20 minutes of the game's play-time statistic (ticks). */
    public static final long DAY_TICKS = 24000;
    /** The played day each level begins on. */
    static final int[] DAYS = {0, 4, 10, 20, 35};

    // THE TABLE: one value per level 0..4, as at the default config (level 0 is the config's own). A value of the config
    // tuned by hand is grown by the same ratio (row[level] / row[0]), the listeners by the same number more. The note
    // notes/tremorgrowth-HANDOFF.md has this table in words: keep the two the same.
    /** Its anger cools three times as fast after this long without a sound (s): {@code behavior.quietAfterSeconds}. */
    static final double[] QUIET_SECONDS = {20, 30, 30, 40, 40};
    /** Hunting, it finds nobody at the sound: it searches this far round it (blocks), {@code behavior.huntSearchRadius}... */
    static final double[] SEARCH_RADIUS = {8, 10, 10, 10, 10};
    /** ...for this long after the sound (s), {@code behavior.huntSearchSeconds}. */
    static final double[] SEARCH_SECONDS = {20, 30, 30, 30, 30};
    /** At the top of its anger it seeks a player this long before it calms down (s): {@code awakening.seekSeconds}. */
    static final double[] SEEK_SECONDS = {35, 35, 35, 45, 45};
    /** It calls one more after hunting this long (s): {@code summon.afterSeconds}. */
    static final double[] CALL_SECONDS = {45, 45, 40, 35, 35};
    /** The chance it lies in wait for a player coming unseen: {@code ambush.chance} (the difficulty's factor on top)... */
    static final double[] AMBUSH_CHANCE = {0.35, 0.35, 0.40, 0.40, 0.45};
    /** ...and how long after lying in wait it does not again (s): {@code ambush.cooldownSeconds}. */
    static final double[] AMBUSH_SECONDS = {90, 90, 75, 75, 60};
    /**
     * Calm, it goes for a sound heard at least this loud: {@code behavior.dormantReactLoudness}. A sneaking or still
     * player stays silent, wool and carpets still soak it up: a newcomer's ways out, never touched.
     */
    static final double[] CALM_EAR = {0.35, 0.35, 0.30, 0.30, 0.25};
    /** The most listeners it leaves where it lost the player, and keeps: {@code listeners.count}... */
    static final int[] LISTENERS = {3, 3, 4, 4, 5};
    /** ...never more than the config allows at all. */
    static final int LISTENERS_MOST = 8;
    /**
     * It catches a player this near (blocks): {@code awakening.catchDistance}; a merged one's as much farther as its
     * hill is wider, as ever. Sooner than the note had it (3.5 on the first level), by his word: a quarter more on the
     * first level already, where a player first feels it, then by half blocks to the note's 5, so that its hill drawn
     * out toward the player ({@link #stretch}) is never longer than 5/3 of itself.
     */
    static final double[] REACH = {3, 3.75, 4.25, 4.75, 5};
    /** With a merged one's own it reaches no farther than this many times the catch distance (6 of 3). */
    static final double REACH_CAP = 2;
    /**
     * What a thrown thing (an item, a projectile) landing weighs for it when it heard one land within
     * {@link #DECOY_SECONDS} before ({@code SECOND}), or two ({@code THIRD}, and every one after): the arrow trick
     * stops working twice in a row.
     */
    static final double[] DECOY_SECOND = {1, 1, 0.5, 0.5, 0.5};
    static final double[] DECOY_THIRD = {1, 1, 0.25, 0.25, 0.25};
    public static final double DECOY_SECONDS = 30;
    /**
     * Hunting, it crawls this fast on the surface on Normal (blocks a second): {@code movement.speed} times the HUNTING
     * stage's factor (the owner: at the top she catches one running away with jumps, so the player is pushed to sneak;
     * early on as fast as a sprint-jumper or a little slower, later catching him). Level 4 just under a sprint-jumper
     * (some 7.1 to 7.4). Depth, the Nether, the difficulty and a merged one's weight multiply it as ever...
     */
    static final double[] HUNT_SPEED = {4.8, 5.4, 6.0, 6.5, 7.0};
    /** ...and at the peak of its anger (AWAKENING), always faster than a sprint-jumper («скорость последней фазы»). */
    static final double[] PEAK_SPEED = {7.5, 7.7, 7.9, 8.2, 8.5};
    /** Hunting, it is never faster than this share of its peak at the same level and place. */
    static final double HUNT_OF_PEAK = 0.9;
    /**
     * It learns to tell the player from the mobs (the owner: «игрока она будет лучше слышать а мобов слабее сильно,
     * чтобы меньше отвлекаться»): what a mob makes (its steps, its falls) reaches it this many times as loud as it
     * does today, on top of its calm ear opening for everything ({@link #CALM_EAR}): at level 4 a mob must be some 1.8
     * times as loud as today to draw it calm, while a player is some 1.4 times easier to hear. What a heard mob angers
     * it ({@code hearing.mobAngerFactor}) stays as it is, of a quieter sound.
     */
    static final double[] MOB_EAR = {1, 1, 1, 1, 1}; // undone 2026-12-07: «чтоб тварь не "слышала хуже мобов"», the swallow instead
    /**
     * A resonance arrow's ringing (its miss into the ground) draws it to itself this many times as much as today, while
     * it angers it as much as ever (the owner: «пусть резонансные стрелы тварь тоже в начале очень хорошо слышит и
     * агрится, а дальше слабее на них отвлекается, но агрится также типа сильно»): as a lure, how loud the brain takes
     * it and how much it weighs against the sound it remembers.
     */
    static final double[] RESONANCE_DRAW = {1.0, 0.85, 0.7, 0.55, 0.4};
    /**
     * A player ringing (under the resonance effect: struck by a resonance arrow) reaches it this many times as loud as
     * today (the owner: «кто-то под эффектом резонанса ... она его тоже очень хорошо слышит и очень быстро идёт его
     * убивать типа в последней стадии»)...
     */
    static final double[] RINGING_LOUD = {1, 1, 1, 1, 1};
    /** ...and once it hears one, its anger goes straight to the top (it seeks them at its peak speed). */
    static final boolean[] RINGING_PEAK = {true, true, true, true, true};
    /**
     * A ringing mob too (the owner: «чтоб мобы под резонансом тоже её бесили как игрок под резонансом», «она идет их
     * съедать типа так как он громко резонирует»): straight to the top, and it goes for the mob and takes it; as loud
     * as today, {@link #MOB_EAR} not on it.
     */
    static final boolean[] RINGING_MOB_PEAK = {true, true, true, true, true};
    /**
     * Once it has caught a player, the zone closes this many times as soon as today (the owner: «пусть фаза
     * пробуждения будет тоже уменьшаться сильно, типа тварь быстрее учиться хватать игрока»; then «может даже меньше
     * давал на самых последних фазах»): of {@code awakening.buildupSeconds} as the difficulty makes it (7 s on Normal:
     * 7, 6.3, 5.6, 4.2, 2.8 s), never under a second. On the calm difficulty too by the player's own level, not held
     * at {@link #CALM_MAX} (his word: «по поводу спокойной я бы тоже засасывал игрока на каких-то фазах»). The zone's
     * radius, the drag at the feet and the swallow as ever.
     */
    static final double[] BUILDUP = {1, 0.9, 0.8, 0.6, 0.4};
    /** The shortest build-up (ticks), as the difficulty has it. */
    static final int BUILDUP_LEAST = 20;
    /**
     * The hill drawn out toward its prey grows or goes back by this much of its stretch a second at most: the whole
     * 2/3 of level 4 in a third of a second, so that it keeps up with a hill closing at its peak speed (7.5 blocks a
     * second over the 5 blocks it is drawn out in) and never lags behind the catch.
     */
    static final double STRETCH_RATE = 2;
    /**
     * The swallow (the owner, 2026-12-07: «с третьей или четвертой фазы открывается возможность поглотить под землю
     * мобов в радиусе от неё»): the ground round it gives way this far (blocks), every mob in it goes under and a player
     * in it sinks; 0: it cannot yet.
     */
    static final double[] SWALLOW_RADIUS = {0, 0, 0, 8, 12};
    /**
     * A player in it may walk out for this long (s); then the ground holds them and they are taken as by its ambush. A
     * walker (4.3 blocks a second) from the middle is out of the mud in 2.0 s at radius 8 and 2.9 s at 12.
     */
    static final double[] SWALLOW_SECONDS = {0, 0, 0, 4, 4};
    /** Not again for this long after (s). */
    static final double[] SWALLOW_COOLDOWN = {0, 0, 0, 120, 120};
    /** It swallows after taking this many mobs... */
    static final int[] SWALLOW_MOBS = {0, 0, 0, 3, 3};
    /** ...within this long (s); and at once on taking a mob while it is after a player. */
    static final double[] SWALLOW_WINDOW = {0, 0, 0, 600, 600};
    /**
     * Its circle stays open while somebody in it is pulled, and this long (s) after nobody is (or from the start, nobody
     * in it): a player who steps in meanwhile is taken too, their own time from then (the owner, 2026-12-10: «учитывать
     * всех игроков в круге даже если чел после случайно зашел, то там время для него сначала начинается ... а тварь
     * если замечает что в кругу никого нет может быстрее его завершать»).
     */
    static final double[] SWALLOW_EMPTY = {0, 0, 0, 2, 2};
    /**
     * The stalactite crawlers grow by the level of the player they hear (the owner, 2026-12-07: «пусть сталактитники
     * будут слышать дальше со временем и сразу кидать больше сталактитов, ну и может урон и пробивную способность тоже
     * повышают»): they hear this much farther, {@code stalactites.hearingRange}...
     */
    static final double[] CRAWLER_EAR = {1, 1.15, 1.3, 1.5, 1.75};
    /** ...drop this many stalactites the first time, one more every time after (as today)... */
    static final int[] CRAWLER_FIRST = {1, 1, 2, 2, 3};
    /** ...up to this many at once... */
    static final int[] CRAWLER_MOST = {5, 5, 6, 6, 7};
    /** ...strike this hard (hearts x2), {@code stalactites.damage}... */
    static final double[] CRAWLER_DAMAGE = {6, 6, 7, 8, 9};
    /** ...and one landing breaks this many blocks under it, and one more half the time. */
    static final int[] CRAWLER_SMASH = {1, 1, 1, 2, 2};
    /**
     * The main creature grows quicker at its other skills (the owner: «с повышением фаз будет также быстрее стряхивать
     * листву, быстрее строиться вверх, быстрее копаться до игрока»): the wait before it shakes a tree and the time the
     * crown takes to fall, this much of today...
     */
    static final double[] CROWN = {1, 0.9, 0.8, 0.7, 0.6};
    /** ...its pillar rises this many times as fast (blocks set off more often, sliding quicker)... */
    static final double[] BUILD_SPEED = {1, 1.15, 1.3, 1.5, 1.75};
    /** ...and it gnaws through a wall in this much of the time: the wait before it starts, and every block. */
    static final double[] GNAW = {1, 0.9, 0.8, 0.65, 0.5};
    /**
     * It dives straight through this much rock at most (blocks; the owner, 2026-12-10: «с первого уровня тварь сможет
     * нырять только на 2 блока вглубь, в остальных ситуациях если она слышит звук она до него копается если нет
     * маршрута. ну и дальше от уровня её способность нырять тоже растет»): deeper, it eats its way ({@code Gnaw}). The
     * one row whose level 0 is not today's ({@link #DIVE_TODAY}): his first level is the start, and nothing dives
     * deeper earlier than later. With the growth off it dives as the config says.
     */
    static final int[] DIVE = {2, 2, 3, 4, 5};
    /** {@code movement.maxDiveDepth} by default (blocks): what {@link #DIVE} is the share of. */
    static final int DIVE_TODAY = 4;
    /**
     * Choosing where to go, a mob's sound has to weigh this many times what it did to draw it off a player's (the
     * owner, 2026-12-10: «с уровнями она игрока чуть лучше отличала от мобов, типа звук игрока более приоритетен чем
     * от мобов», and «слух прокачивается так что слышит лучше и отличает звуки лучше»): heard as loud and angering as
     * much as ever ({@link #MOB_EAR} stays 1), only weighed less against what the brain remembers; a ringing mob's not.
     */
    static final double[] PLAYER_FIRST = {1, 1.25, 1.5, 2, 2.5};
    /**
     * One coming by itself is born big with this chance, by the level of the player it comes for (the owner, 2026-12-24:
     * «чтоб со временем в игре спавнилась более большая тварь по дефолту»; 2026-12-25: «Норм»)...
     */
    static final double[] BORN_BIG = {0, 0.1, 0.2, 0.3, 0.4};
    /** ...as heavy as 2 up to this many joined ({@link Mass}), each as likely: never huge, that one is gathered. */
    static final int[] BORN_MOST = {1, 2, 2, 3, 3};

    private Growth() {
    }

    /** How heavy one coming by itself is born at {@code level} ({@link #BORN_BIG}): {@code roll} and {@code size} 0..1. */
    public static int bornMass(int level, double roll, double size) {
        int l = capped(level, false);
        return roll < BORN_BIG[l] ? 2 + (int) (size * (BORN_MOST[l] - 1)) : 1;
    }

    /** The level of a player who has played {@code playTicks} (the game's statistic), held at {@link #CALM_MAX} on calm. */
    public static int level(long playTicks, boolean calm) {
        int level = 0;
        while (level < MAX && playTicks >= DAYS[level + 1] * DAY_TICKS) {
            level++;
        }
        return capped(level, calm);
    }

    /** {@code level} within 0..{@link #MAX}, and on the calm difficulty no higher than {@link #CALM_MAX}. */
    public static int capped(int level, boolean calm) {
        return Math.max(0, Math.min(calm ? CALM_MAX : MAX, level));
    }

    /** The played day {@code level} begins on. */
    public static int day(int level) {
        return DAYS[capped(level, false)];
    }

    /** Its stage behaviour at {@code level}: longer searching, slower cooling, a keener ear when calm. */
    public static BehaviorParams behavior(BehaviorParams p, int level) {
        int l = capped(level, false);
        if (l == 0) {
            return p;
        }
        return new BehaviorParams(p.alertAt(), p.huntAt(), p.awakenAt(), p.hysteresis(), p.decayPerSecond(),
                p.quietAfterSeconds() * ratio(QUIET_SECONDS, l), p.quietDecayFactor(),
                p.dormantReactLoudness() * ratio(CALM_EAR, l), p.alertFreezeSeconds(), p.alertLoseInterestSeconds(),
                p.huntSearchRadius() * ratio(SEARCH_RADIUS, l), p.huntSearchSeconds() * ratio(SEARCH_SECONDS, l),
                p.wanderPauseSeconds(), p.minWanderDistance(), p.seekSearchRadius(), p.wanderKeepAway());
    }

    /**
     * The factor on its speed in {@code stage} at {@code level}, of today's: HUNTING by {@link #HUNT_SPEED}, but never
     * past {@link #HUNT_OF_PEAK} of its peak there ({@code hunting} and {@code peak}: the two stages' speed factors as
     * configured), nor slower than today; AWAKENING by {@link #PEAK_SPEED}; any other stage 1.
     */
    public static double speed(Stage stage, int level, double hunting, double peak) {
        return switch (stage) {
            case HUNTING -> Math.max(1, Math.min(ratio(HUNT_SPEED, level),
                    HUNT_OF_PEAK * peak * ratio(PEAK_SPEED, level) / hunting));
            case AWAKENING -> ratio(PEAK_SPEED, level);
            default -> 1;
        };
    }

    /** The build-up of an Awakening (ticks) at {@code level}, of {@code ticks} as the difficulty makes it today. */
    public static int buildupTicks(int ticks, int level) {
        return Math.max(Math.min(ticks, BUILDUP_LEAST), (int) Math.round(ticks * BUILDUP[capped(level, false)]));
    }

    /** How loud a ringing player reaches it at {@code level}, of today ({@link #RINGING_LOUD}). */
    public static double ringingLoud(int level) {
        return RINGING_LOUD[capped(level, false)];
    }

    /** Whether hearing a ringing player sends its anger to the top at {@code level} ({@link #RINGING_PEAK}). */
    public static boolean ringingPeak(int level) {
        return RINGING_PEAK[capped(level, false)];
    }

    /** Whether hearing a ringing mob sends its anger to the top at {@code level} ({@link #RINGING_MOB_PEAK}). */
    public static boolean ringingMobPeak(int level) {
        return RINGING_MOB_PEAK[capped(level, false)];
    }

    /** How much a resonance arrow's ringing draws it at {@code level}, of today ({@link #RESONANCE_DRAW}). */
    public static double resonanceDraw(int level) {
        return RESONANCE_DRAW[capped(level, false)];
    }

    /** How loud a mob's sound reaches it at {@code level}, of how loud it reaches it today ({@link #MOB_EAR}). */
    public static double mobEar(int level) {
        return MOB_EAR[capped(level, false)];
    }

    /** How long it seeks at the top of its anger (seconds), from {@code awakening.seekSeconds}. */
    public static int seekSeconds(int configured, int level) {
        return (int) Math.round(configured * ratio(SEEK_SECONDS, level));
    }

    /** After how long of hunting it calls one more (seconds), from {@code summon.afterSeconds}. */
    public static double callAfter(double configured, int level) {
        return configured * ratio(CALL_SECONDS, level);
    }

    /** The chance to lie in wait, from {@code ambush.chance} (the difficulty's factor comes on top). */
    public static double ambushChance(double configured, int level) {
        return Math.min(1, configured * ratio(AMBUSH_CHANCE, level));
    }

    /** How long after lying in wait it does not again (seconds), from {@code ambush.cooldownSeconds}. */
    public static int ambushPause(int configured, int level) {
        return (int) Math.round(configured * ratio(AMBUSH_SECONDS, level));
    }

    /** The most listeners it leaves and keeps, from {@code listeners.count} (0, none at all, stays 0). */
    public static int listeners(int configured, int level) {
        return configured <= 0 ? configured
                : Math.max(configured, Math.min(LISTENERS_MOST, configured + LISTENERS[capped(level, false)] - LISTENERS[0]));
    }

    /**
     * How far its hill reaches a player at {@code level} (blocks): {@code catchDistance} times {@code massScale} (a
     * merged one's wider hill) as ever, times the level's factor, but grown no farther than {@link #REACH_CAP} times
     * the catch distance (a merged one already that far keeps its own).
     */
    public static double reach(double catchDistance, double massScale, int level) {
        double own = catchDistance * massScale;
        return Math.max(own, Math.min(own * ratio(REACH, level), catchDistance * REACH_CAP));
    }

    /**
     * How far out its hill's near side is drawn toward its prey at {@code distance} (horizontally, blocks) so that it is
     * never caught "from nowhere": 1 (not at all) from twice its {@code reach} on, the whole {@code reach / own} (its
     * reach over that of its hill as drawn, {@code own}) from {@code reach} in, eased between. At the catch the hill's
     * edge lies at the player's feet where a hill of level 0 has it at 3 blocks.
     */
    public static double stretch(double reach, double own, double distance) {
        double full = reach / own;
        if (!(full > 1) || !(distance < 2 * reach)) {
            return 1;
        }
        double t = Math.max(0, Math.min(1, (2 * reach - distance) / reach));
        return 1 + (full - 1) * t * t * (3 - 2 * t);
    }

    /** The stretch drawn after {@code dt} seconds on its way from {@code shown} to {@code target}: nothing jumps. */
    public static double ease(double shown, double target, double dt) {
        double step = STRETCH_RATE * dt;
        return shown < target ? Math.min(target, shown + step) : Math.max(target, shown - step);
    }

    /**
     * What a thrown thing landing weighs for it at {@code level} when it heard {@code before} of them land within
     * {@link #DECOY_SECONDS}: whole for the first, {@link #DECOY_SECOND} for the second, {@link #DECOY_THIRD} on.
     */
    public static double decoyWeight(int level, int before) {
        int l = capped(level, false);
        return before <= 0 ? 1 : before == 1 ? DECOY_SECOND[l] : DECOY_THIRD[l];
    }

    /** How far a stalactite crawler hears a player of {@code level} ({@link #CRAWLER_EAR}): {@code range} grown. */
    public static double crawlerRange(double range, int level) {
        return range * CRAWLER_EAR[capped(level, false)];
    }

    /** The farthest a crawler hears anyone (blocks), of {@code range}. */
    public static double crawlerRangeMost(double range) {
        return range * CRAWLER_EAR[MAX];
    }

    /** How many stalactites a crawler drops on its {@code attempt}-th try (from 0) after a player of {@code level}. */
    public static int crawlerDrop(int level, int attempt) {
        int l = capped(level, false);
        return Math.min(CRAWLER_MOST[l], CRAWLER_FIRST[l] + Math.max(0, attempt));
    }

    /** How hard a crawler's stalactite strikes, dropped after a player of {@code level}: {@code damage} grown. */
    public static double crawlerDamage(double damage, int level) {
        return damage * ratio(CRAWLER_DAMAGE, level);
    }

    /** How many blocks under it a crawler's stalactite breaks at least, dropped after a player of {@code level}. */
    public static int crawlerSmash(int level) {
        return CRAWLER_SMASH[capped(level, false)];
    }

    /** The wait before it shakes a tree, or the time the crown takes to fall, {@code ticks} today, at {@code level}. */
    public static int crownTicks(int ticks, int level) {
        return (int) Math.max(1, Math.round(ticks * CROWN[capped(level, false)]));
    }

    /** How many times as fast its pillar rises at {@code level}. */
    public static double buildSpeed(int level) {
        return BUILD_SPEED[capped(level, false)];
    }

    /** The wait before it gnaws, or the time a block takes, {@code ticks} today, at {@code level}. */
    public static long gnawTicks(long ticks, int level) {
        return Math.max(1, Math.round(ticks * GNAW[capped(level, false)]));
    }

    /** How much a mob's sound (not a ringing one) weighs in its choice at {@code level}: {@link #PLAYER_FIRST}'s share. */
    public static double mobPick(int level) {
        return 1 / PLAYER_FIRST[capped(level, false)];
    }

    /**
     * How deep it dives at {@code level} (blocks), {@code depth} the config's ({@code movement.maxDiveDepth}): the
     * table's share of it ({@link #DIVE}), at most {@code most} (what its graph can hold).
     */
    public static int diveDepth(int depth, int level, int most) {
        return Math.min(most, (int) Math.round(depth * (double) DIVE[capped(level, false)] / DIVE_TODAY));
    }

    /** {@code row[level] / row[0]}: what the level makes of a value of the config. */
    static double ratio(double[] row, int level) {
        return row[capped(level, false)] / row[0];
    }

    /** How far round it the ground gives way when it swallows at {@code level} (blocks); 0: it cannot. */
    public static double swallowRadius(int level) {
        return SWALLOW_RADIUS[capped(level, false)];
    }

    /** How long a player in its swallow may walk out at {@code level} (s). */
    public static double swallowSeconds(int level) {
        return SWALLOW_SECONDS[capped(level, false)];
    }

    /** How long it does not swallow again after a swallow at {@code level} (ticks). */
    public static long swallowCooldownTicks(int level) {
        return Math.round(SWALLOW_COOLDOWN[capped(level, false)] * 20);
    }

    /** How far back the mobs it took count toward a swallow at {@code level} (ticks). */
    public static long swallowWindowTicks(int level) {
        return Math.round(SWALLOW_WINDOW[capped(level, false)] * 20);
    }

    /**
     * Whether a swallow's circle at {@code level} stays open at {@code now}, nobody in it pulled since {@code emptySince}
     * (-1: somebody is): for {@link #SWALLOW_EMPTY} after.
     */
    public static boolean swallowOpen(int level, long emptySince, long now) {
        return emptySince < 0 || now - emptySince < Math.round(SWALLOW_EMPTY[capped(level, false)] * 20);
    }

    /**
     * Whether it swallows, having just taken a mob, at {@code level}: angry at a player ({@code angry}), or it has taken
     * {@code eaten} mobs within {@link #SWALLOW_WINDOW}, this one too.
     */
    public static boolean swallows(int level, boolean angry, int eaten) {
        int l = capped(level, false);
        return SWALLOW_RADIUS[l] > 0 && (angry || eaten >= SWALLOW_MOBS[l]);
    }

    /** Whether a heard event is a thrown thing landing: an item's ({@code item_land}) or a projectile's. */
    public static boolean decoy(String event) {
        return "item_land".equals(event) || "projectile_land".equals(event);
    }
}
