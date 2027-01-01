package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static tremor.core.behavior.NightEvent.MIMIC;
import static tremor.core.behavior.NightEvent.PATIENT;
import static tremor.core.behavior.NightEvent.PROCESSION;
import static tremor.core.behavior.NightEvent.STORM;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NightEventTest {
    private static final int ALL = NightEvent.values().length;

    @Test
    void noRepeatsUntilAllWereSeenThenANewRound() {
        Set<List<NightEvent>> rounds = new HashSet<>();
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            List<NightEvent> seen = List.of(), nights = new ArrayList<>();
            for (int night = 0; night < 3 * ALL; night++) {
                NightEvent tonight = NightEvent.order(List.of(seen), random).get(0);
                nights.add(tonight);
                seen = NightEvent.read(NightEvent.write(NightEvent.after(seen, tonight))); // out of the game and back
            }
            for (int round = 0; round < 3; round++) {
                assertEquals(EnumSet.allOf(NightEvent.class),
                        EnumSet.copyOf(nights.subList(round * ALL, (round + 1) * ALL)), nights.toString());
            }
            for (int night = 1; night < nights.size(); night++) {
                assertNotEquals(nights.get(night - 1), nights.get(night), "the same two nights running: " + nights);
            }
            rounds.add(nights.subList(0, ALL));
        }
        assertTrue(rounds.size() > 15, "shuffled: " + rounds.size() + " of 24 orders");
    }

    @Test
    void whatCannotHappenHereGivesWayAndStays() {
        Random random = new Random(7);
        // Never a lair within reach: every night has its event, the procession still first in line.
        List<NightEvent> seen = List.of(), nights = new ArrayList<>();
        for (int night = 0; night < 7; night++) {
            NightEvent tonight = NightEvent.order(List.of(seen), random).stream().filter(e -> e != PROCESSION)
                    .findFirst().orElseThrow();
            nights.add(tonight);
            seen = NightEvent.after(seen, tonight);
        }
        assertEquals(EnumSet.of(STORM, MIMIC, PATIENT), EnumSet.copyOf(nights.subList(0, 3)));
        assertEquals(nights.subList(0, 3), nights.subList(3, 6)); // the one seen longest ago first
        assertEquals(PROCESSION, NightEvent.order(List.of(seen), random).get(0)); // a lair at last
        assertTrue(NightEvent.after(seen, PROCESSION).size() == ALL); // and the round is over
    }

    @Test
    void sharedByPlayersNearEachOther() {
        for (int seed = 0; seed < 50; seed++) {
            List<NightEvent> order = NightEvent.order(List.of(List.of(STORM, MIMIC), List.of(PATIENT)), new Random(seed));
            assertEquals(PROCESSION, order.get(0)); // the one neither has seen
            order = NightEvent.order(List.of(List.of(), List.of(STORM)), new Random(seed));
            assertEquals(STORM, order.get(ALL - 1));
        }
    }

    @Test
    void whatWasSavedByAnotherVersion() {
        assertEquals(List.of(), NightEvent.read(""));
        assertEquals(List.of(MIMIC, STORM), NightEvent.read("mimic gone storm mimic"));
    }

    @Test
    void onceBetweenDuskAndMidnight() {
        Set<Integer> moments = new HashSet<>();
        for (long day = 0; day < 100; day++) {
            int moment = NightEvent.moment(42, day);
            assertTrue(moment >= NightEvent.DUSK && moment < NightEvent.LATEST);
            assertEquals(moment, NightEvent.moment(42, day)); // the same after leaving the game
            moments.add(moment / 500);
            assertFalse(NightEvent.due(moment - 1, moment));
            assertTrue(NightEvent.due(moment, moment));
            assertFalse(NightEvent.due(NightEvent.MIDNIGHT, moment));
        }
        assertEquals(9, moments.size()); // all over the evening
    }
}
