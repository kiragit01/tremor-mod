package tremor.core.hearing;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StepEchoTest {
    private static final int EVERY = 8;

    /** Somebody walks along x, a step every {@link #EVERY} ticks, and stands from {@code stands} on. */
    private static List<StepEcho.Step<String>> walk(long seed, long stands, long until) {
        StepEcho<String> echo = new StepEcho<>(new Random(seed), 0);
        List<StepEcho.Step<String>> heard = new ArrayList<>();
        for (long t = 0; t < until; t++) {
            double x = 0.2 * Math.min(t, stands);
            if (t % EVERY == 0 && t < stands) {
                echo.took("grass", x, 64, 0, t);
            }
            StepEcho.Step<String> step = echo.tick(t);
            if (step != null) {
                heard.add(new StepEcho.Step<>(step.sound(), step.x(), step.y(), step.z(), t));
            }
        }
        return heard;
    }

    @Test
    void theyAreTheirOwnStepsASecondLateWhereTheyTookThem() {
        for (long seed = 0; seed < 50; seed++) {
            List<StepEcho.Step<String>> heard = walk(seed, Long.MAX_VALUE, StepEcho.GAP_MAX + 200);
            assertTrue(heard.size() >= StepEcho.STEPS_MIN, "it comes within the longest gap: " + heard.size());
            assertTrue(heard.get(0).at() >= StepEcho.GAP_MIN, "not at once: " + heard.get(0).at());
            for (int i = 0; i < Math.min(heard.size(), StepEcho.STEPS_MIN); i++) {
                StepEcho.Step<String> s = heard.get(i);
                assertEquals(0.2 * (s.at() - StepEcho.LATE), s.x(), 1e-9, "where they were a second ago");
                assertEquals(i == 0 ? s.at() : heard.get(i - 1).at() + EVERY, s.at(), "in their own time");
            }
        }
    }

    @Test
    void oneWhoStopsHearsOneStepMoreAtTheirBack() {
        for (long seed = 0; seed < 50; seed++) {
            long begins = walk(seed, Long.MAX_VALUE, StepEcho.GAP_MAX + 200).get(0).at();
            long stands = begins + 3 * EVERY;
            List<StepEcho.Step<String>> heard = walk(seed, stands, stands + 400);
            long lastTaken = (stands - 1) / EVERY * EVERY;
            StepEcho.Step<String> late = heard.get(heard.size() - 2), more = heard.get(heard.size() - 1);
            assertEquals(lastTaken + StepEcho.LATE, late.at(), "their last step, a second late");
            assertEquals(late.at() + StepEcho.PAUSE, more.at(), "and one more");
            assertEquals(late.x(), more.x());
        }
    }
}
