package tremor.core.behavior;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * The pack (the owner, 2026-12-10): when the creature hears two players or more running or jumping at places far
 * apart, at HUNTING or the peak, it calls more of itself at once, each one sent to scout one of those places and after
 * a player of its own («одна тварь может быть в курсе что одна гонится за другим и что она может искать другого»); they
 * close on one player who alone makes much noise and flow into one («могут и объединиться если один игрок много
 * шумит»); and a catch with other players about spends only part of it, the rest hunting on («тварь умная и сама может
 * решить насколько этого игрока накажет, но ... как минимум одна тварь должна остаться»). With one player none of this
 * happens. What it knows is only what it heard: where and when each player was heard, and how much noise each made.
 * The pure part ({@code tremor.entity.Packs} is the rest); every number provisional. Plain Java.
 */
public final class Pack {
    /** Players heard farther apart than this (blocks, horizontally) are at two places: each is scouted on its own. */
    public static final double FAR = 24;
    /** Running or jumping heard within this long (seconds) counts toward a call by ear. */
    public static final double CALL_WINDOW = 10;
    /** A pack calls by ear again no sooner than this (seconds). */
    public static final double CALL_AGAIN = 30;
    /** After a call by ear its scouts scout this long (seconds) before the pack may close on one loud player. */
    public static final double SCOUT_SECONDS = 20;
    /** A player heard within this long (seconds) is about: a catch then spends only part of the creature. */
    public static final double ABOUT = 30;
    /** ...and one heard within this long is heard now: then the hollow, not the trial. */
    public static final double NOW = 3;
    /** The noise a player makes (what went into the ground, loudness times footing, summed) halves this often (s). */
    public static final double NOISE_HALF_LIFE = 4;
    /**
     * One player alone makes much noise when his is at least this (some seconds of running: steady running on earth
     * keeps it about 150, walking about 45)...
     */
    public static final double LOUD = 100;
    /** ...and at least this many times anyone else's; the pack stays on him until his falls under half of that. */
    public static final double LOUDER = 3;
    /** A catch that leaves some of it behind takes this much into the trial (huge: the trial needs it)... */
    public static final int TRIAL = Mass.HUGE;
    /** ...or at least and at most this much into the hollow (the owner: «пусть тратит 2 или 3»). */
    public static final int HOLLOW_MIN = 2, HOLLOW_MAX = 3;

    private Pack() {
    }

    /**
     * What the pack knows of one player.
     *
     * @param player         who (compared with {@code equals})
     * @param x              where it heard them last
     * @param secondsAgo     how long ago that was
     * @param loudSecondsAgo how long ago it heard them run or jump last ({@link #running}), infinite for never
     * @param noise          how much noise they made lately ({@link #noise})
     */
    public record Heard(Object player, double x, double y, double z, double secondsAgo, double loudSecondsAgo,
                        double noise) {
    }

    /** A place to scout: where {@code player} was heard last. */
    public record Place(Object player, double x, double y, double z) {
    }

    /**
     * What a catch spends of the creature: {@code spent} of its mass goes with the player (the hollow then has as many
     * hearts, the trial from {@link Mass#HUGE}), the rest stays and hunts on.
     */
    public record Catch(int spent, boolean trial) {
    }

    /**
     * Whether a player's sound is running or jumping: a sprinting step or a mount's, a landing, a fall ({@code event}
     * and {@code note} as {@code tremor.hearing.Vibration} names them). Walking, voices, blocks are not.
     */
    public static boolean running(String event, String note) {
        return switch (event) {
            case "hit_ground", "fall" -> true;
            case "step" -> note != null && (note.contains("sprinting") || note.contains("mount"));
            default -> false;
        };
    }

    /** {@code noise} as it is {@code seconds} later ({@link #NOISE_HALF_LIFE}). */
    public static double noise(double noise, double seconds) {
        return seconds <= 0 ? noise : noise * Math.pow(0.5, seconds / NOISE_HALF_LIFE);
    }

    /**
     * Where a pack calls scouts to: the players heard running or jumping within {@link #CALL_WINDOW}, grouped by place
     * (within {@link #FAR} of a group's first, the latest heard first); with two places or more, one place for each
     * group none of {@code after} is in (the players its members are after), where its latest heard player was. Empty
     * with one place or none: one player, or players together, call nobody.
     */
    public static List<Place> scouts(List<Heard> heard, Collection<?> after) {
        List<Heard> loud = new ArrayList<>();
        for (Heard h : heard) {
            if (h.loudSecondsAgo() <= CALL_WINDOW) {
                loud.add(h);
            }
        }
        loud.sort(Comparator.comparingDouble(Heard::secondsAgo));
        List<List<Heard>> groups = new ArrayList<>();
        for (Heard h : loud) {
            List<Heard> into = null;
            for (List<Heard> group : groups) {
                if (Math.hypot(group.get(0).x() - h.x(), group.get(0).z() - h.z()) <= FAR) {
                    into = group;
                    break;
                }
            }
            if (into == null) {
                groups.add(into = new ArrayList<>());
            }
            into.add(h);
        }
        List<Place> places = new ArrayList<>();
        if (groups.size() < 2) {
            return places;
        }
        for (List<Heard> group : groups) {
            if (group.stream().noneMatch(h -> after.contains(h.player()))) {
                Heard first = group.get(0);
                places.add(new Place(first.player(), first.x(), first.y(), first.z()));
            }
        }
        return places;
    }

    /**
     * The player the pack closes on, or null: of two players known or more, the one whose noise is at least
     * {@link #LOUD} and {@link #LOUDER} times anyone else's; {@code now} (the one it is on, or null) it stays on while
     * his noise is still the most and at least half of that. Never with one player known: nothing changes then.
     */
    public static Object loud(List<Heard> heard, Object now) {
        if (heard.size() < 2) {
            return null;
        }
        Heard top = null;
        double second = 0;
        for (Heard h : heard) {
            if (top == null || h.noise() > top.noise()) {
                second = top == null ? 0 : top.noise();
                top = h;
            } else {
                second = Math.max(second, h.noise());
            }
        }
        double share = top.player().equals(now) ? 0.5 : 1;
        return top.noise() >= LOUD * share && top.noise() >= LOUDER * share * second ? top.player() : null;
    }

    /**
     * What a catch by a creature of {@code mass} spends, {@code others} other players about (heard within
     * {@link #ABOUT}), one of them heard now ({@code othersNow}, {@link #NOW}). Alone, or a lone one of mass 1, all of
     * it, as ever (the owner: «если тварь одна, то пусть она съедает и уходит»): from {@link Mass#HUGE} into the trial.
     * With others about: from five up, hearing none of them now, {@link #TRIAL} into the trial and the rest hunts on;
     * else the hollow, never the trial (four with others about: «в изнанку»): one of two («одна тварь забирает его не
     * изнанку просто на одно сердце а вторая ищет другого»), else two or three, one of it kept for each other player
     * where it can be, and at least one always kept («пусть тратит 2 или 3 даже если позволяет размер ещё одну тварь
     * оставить»).
     */
    public static Catch spend(int mass, int others, boolean othersNow) {
        if (others <= 0 || mass <= 1) {
            return new Catch(mass, Mass.huge(mass));
        }
        if (mass > TRIAL && !othersNow) {
            return new Catch(TRIAL, true);
        }
        int spent = mass == 2 ? 1 : Math.max(HOLLOW_MIN, Math.min(HOLLOW_MAX, mass - others));
        return new Catch(Math.min(spent, mass - 1), false);
    }
}
