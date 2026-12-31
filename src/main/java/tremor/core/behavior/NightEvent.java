package tremor.core.behavior;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.stream.Collectors;

/**
 * What a night of horror mode ({@code spawn.horror}) brings, one of these near each player ({@code
 * tremor.entity.NightEvents}; the owner agreed, 2026-12-25, to «Не все твари разом, а каждую ночь одно редкое событие
 * рядом с тобой: гроза, шествие, пересмешник или терпеливая. Без повторов, пока не увидишь все»), and in what order, as
 * plain rules. What a player has seen in their round is a list, the first seen first. A new one: a constant here, its
 * beginning and its coming about in {@code NightEvents}. Every number provisional.
 */
public enum NightEvent {
    STORM(64), PROCESSION(40), MIMIC(32), PATIENT(48);

    /** Its moment lies between these (ticks into the day: dusk, 23:00); what cannot begin then is tried until midnight. */
    public static final int DUSK = 12500, LATEST = 17000, MIDNIGHT = 18000;

    /** Come about within this many blocks of a player, it is seen by them. */
    public final double near;

    NightEvent(double near) {
        this.near = near;
    }

    /** Its name in commands and saves. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The moment (ticks into the day) of the night of {@code day} in the world of {@code seed}: one for all in it. */
    public static int moment(long seed, long day) {
        return DUSK + new SplittableRandom(seed * 31 + day).nextInt(LATEST - DUSK);
    }

    /** Whether {@code timeOfDay} (ticks into the day) lies between tonight's {@code moment} and midnight. */
    public static boolean due(long timeOfDay, int moment) {
        return timeOfDay >= moment && timeOfDay < MIDNIGHT;
    }

    /**
     * What to try tonight, first to last, for players near each other who have seen {@code seen} (a list each): what
     * nobody of them has, shuffled; then the rest, the longest ago first (nothing else can happen here: better that
     * again than an empty night). A round that is over begins anew, not with what ended it.
     */
    public static List<NightEvent> order(Collection<List<NightEvent>> seen, Random random) {
        List<NightEvent> order = new ArrayList<>(List.of(values()));
        Collections.shuffle(order, random);
        order.sort(Comparator.comparingInt(event -> seen.stream().mapToInt(s -> place(s, event)).sum()));
        return order;
    }

    /** Where {@code event} waits behind the unseen ones (0) for one who has seen {@code seen}. */
    private static int place(List<NightEvent> seen, NightEvent event) {
        return !over(seen) ? seen.indexOf(event) + 1 : event == seen.get(seen.size() - 1) ? 1 : 0;
    }

    private static boolean over(List<NightEvent> seen) {
        return seen.size() == values().length;
    }

    /** {@code seen} once {@code event} is seen too: the last of them, the first of a new round if that one was over. */
    public static List<NightEvent> after(List<NightEvent> seen, NightEvent event) {
        List<NightEvent> now = over(seen) ? new ArrayList<>() : new ArrayList<>(seen);
        now.remove(event);
        now.add(event);
        return now;
    }

    /** {@code seen} as it is saved. */
    public static String write(List<NightEvent> seen) {
        return seen.stream().map(NightEvent::id).collect(Collectors.joining(" "));
    }

    /** What {@link #write} saved; a name not known (another version's) is left out. */
    public static List<NightEvent> read(String saved) {
        return Arrays.stream(saved.split(" ")).flatMap(id -> Arrays.stream(values()).filter(e -> e.id().equals(id)))
                .distinct().toList();
    }
}
