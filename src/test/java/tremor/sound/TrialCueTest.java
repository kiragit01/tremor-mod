package tremor.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The trial's cues against what the game will load for them: sounds.json and the sound files are made by
 * {@code tools/sounds/synth_trial.py} from its own table of cues, which must be this one.
 */
class TrialCueTest {
    private static final Pattern EVENT = Pattern.compile("\"trial\\.([a-z_]+)\\.([a-z])\":\\s*\\{\\s*\"sounds\":\\s*\\[(.*?)\\]", Pattern.DOTALL);
    private static final Pattern FILE = Pattern.compile("tremor:(trial/[a-z0-9_]+)\"");

    /** The files of every event {@code trial.<cue>.<variant>} of sounds.json, by {@code <cue>.<variant>}. */
    private static Map<String, List<String>> events() throws IOException {
        String json;
        try (InputStream in = TrialCueTest.class.getResourceAsStream("/assets/tremor/sounds.json")) {
            assertNotNull(in, "missing sounds.json");
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, List<String>> events = new LinkedHashMap<>();
        Matcher event = EVENT.matcher(json);
        while (event.find()) {
            List<String> files = new ArrayList<>();
            Matcher file = FILE.matcher(event.group(3));
            while (file.find()) {
                files.add(file.group(1));
            }
            events.put(event.group(1) + "." + event.group(2), files);
        }
        return events;
    }

    @Test
    void everyCueHasItsEventsAndFiles() throws IOException {
        Map<String, List<String>> events = events();
        Set<String> wanted = new HashSet<>();
        for (TrialCue cue : TrialCue.values()) {
            for (char variant : cue.variants.toCharArray()) {
                String key = cue.id + "." + variant;
                wanted.add(key);
                List<String> files = events.get(key);
                assertNotNull(files, "sounds.json has no event trial." + key);
                String mix = TrialCue.MIXES.get(key);
                if (mix != null) {
                    assertEquals(mix.length(), files.size(), "files of the mix trial." + key);
                    for (char of : mix.toCharArray()) {
                        assertTrue(cue.variants.indexOf(of) >= 0 && TrialCue.MIXES.get(cue.id + "." + of) == null,
                                "trial." + key + " mixes a variant it does not have: " + of);
                        assertTrue(files.contains("trial/" + cue.id + "_" + of), "trial." + key + " lacks " + of);
                    }
                    assertEquals("trial." + key, cue.event(variant));
                    continue;
                }
                assertEquals(cue.takes, files.size(), "takes of trial." + key);
                for (int take = 0; take < cue.takes; take++) {
                    String file = "trial/" + cue.id + "_" + variant + (cue.takes > 1 ? String.valueOf(take + 1) : "");
                    assertTrue(files.contains(file), "trial." + key + " lacks " + file + ": " + files);
                    assertNotNull(TrialCueTest.class.getResource("/assets/tremor/sounds/" + file + ".ogg"), "missing " + file + ".ogg");
                }
                assertEquals("trial." + key, cue.event(variant));
            }
        }
        assertEquals(wanted, events.keySet(), "sounds.json has trial events of no cue");
    }

    @Test
    void everyCueIsWhole() {
        Set<String> ids = new HashSet<>();
        for (TrialCue cue : TrialCue.values()) {
            assertTrue(ids.add(cue.id), cue.id + " twice");
            assertEquals(cue, TrialCue.byId(cue.id));
            assertTrue(cue.variants.matches("[a-z]+"), cue.id + ": variants " + cue.variants);
            assertTrue(cue.variants.indexOf(cue.pick) >= 0, cue.id + " picks a variant it does not have");
            assertTrue(cue.takes >= 1, cue.id + ": takes");
            assertTrue(cue.volume > 0 && cue.volume <= 1, cue.id + ": volume " + cue.volume);
            // A loop fades in and out; only a loop does.
            assertEquals(cue.loop, cue.fade > 0, cue.id + ": a loop's fade");
            // A variant the cue does not have is its picked one: a stale choice never plays nothing.
            assertEquals(cue.event(cue.pick), cue.event('?'));
        }
        assertEquals(null, TrialCue.byId("no_such_cue"));
    }

    @Test
    void whatIsHeardInTheDarkIsATaking() {
        // Sounds heard through the black are not faded by it, so each must be short and end by itself before the
        // move it comes with: only the takings, and the going into the light. Never a loop, never a thing of a place
        // that would be cut by the move.
        for (TrialCue cue : TrialCue.values()) {
            if (cue.dark) {
                assertTrue(!cue.loop, cue.id + " is heard in the dark and loops");
                assertTrue(cue.range >= 0, cue.id + " is heard in the dark and follows a thing");
            }
        }
    }
}
