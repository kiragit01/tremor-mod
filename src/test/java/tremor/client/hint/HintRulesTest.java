package tremor.client.hint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class HintRulesTest {
    private static final long NEVER = Long.MIN_VALUE;

    @Test
    void aKeyIsNamedAsKeyboardsPrintItWhateverTheLanguage() {
        assertEquals("Shift", HintRules.keyName("key.keyboard.left.shift", "Shift слева"));
        assertEquals("Shift", HintRules.keyName("key.keyboard.right.shift", "Right Shift"));
        assertEquals("Ctrl", HintRules.keyName("key.keyboard.left.control", "Left Control"));
        assertEquals("C", HintRules.keyName("key.keyboard.c", "C"));
        assertEquals("Caps lock", HintRules.keyName("key.keyboard.caps.lock", "Caps Lock"));
        assertEquals("Button 4", HintRules.keyName("key.mouse.4", "Button 4"));
    }

    @Test
    void theFirstTimeAfterItsBeat() {
        assertNull(HintRules.why(false, 10, 120, 1009, 1000, NEVER, false));
        assertEquals("met the first time", HintRules.why(false, 10, 120, 1010, 1000, NEVER, false));
    }

    @Test
    void learntOnlyAfterNothingDoneAWhile() {
        assertNull(HintRules.why(false, 10, 120, 1010, 1000, NEVER, true));
        assertNull(HintRules.why(false, 10, 120, 1119, 1000, NEVER, true));
        assertEquals("nothing done a while", HintRules.why(false, 10, 120, 1120, 1000, NEVER, true));
    }

    @Test
    void aStepDoneStartsTheWaitAnew() {
        assertNull(HintRules.why(false, 10, 120, 1150, 1000, 1100, true));
        assertEquals("nothing done a while", HintRules.why(false, 10, 120, 1220, 1000, 1100, true));
    }

    @Test
    void neverByItselfOnlyWhenDue() {
        assertNull(HintRules.why(false, -1, -1, 99999, 0, NEVER, false));
        assertEquals("due", HintRules.why(true, -1, -1, 0, 0, NEVER, true));
    }
}
