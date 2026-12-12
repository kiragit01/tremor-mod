package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class TraitTest {
    @Test
    void oneInEightIsAMimicAndOneInEightPatientWhateverTheNumbersInARow() {
        Map<Trait, Integer> count = new EnumMap<>(Trait.class);
        for (int i = 1; i <= 80_000; i++) {
            count.merge(Trait.of(i), 1, Integer::sum);
        }
        assertEquals(10_000, count.get(Trait.MIMIC), 500);
        assertEquals(10_000, count.get(Trait.PATIENT), 500);
        // Tremors spawned one after another (numbers in a row) are not all of one trait, nor all of none.
        int mimics = 0;
        for (int i = 1; i <= 64; i++) {
            mimics += Trait.of(i) == Trait.MIMIC ? 1 : 0;
        }
        assertTrue(mimics >= 3 && mimics <= 14, "mimics among the first 64: " + mimics);
        assertEquals(Trait.of(12345), Trait.of(12345)); // the same tremor, the same trait
    }
}
