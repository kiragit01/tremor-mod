package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ColumnDryTest {
    @Test
    void underOilNothingRisesAndTheHillEasesDownToIt() {
        assertEquals(0, Column.dry(0), "the bed of a pool stays");
        assertEquals(1, Column.dry(Double.NaN), "no oil near: whole");
        assertEquals(1, Column.dry(Column.DRY_REACH), "whole at the reach");
        float last = 0;
        for (double d = 0; d <= Column.DRY_REACH; d += 0.25) {
            float now = Column.dry(d);
            assertTrue(now >= last && now - last < 0.2f, "smooth and rising at " + d);
            last = now;
        }
    }
}
