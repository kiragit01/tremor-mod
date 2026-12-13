package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * On Forge a copy's vertex is written straight into the game's buffer with its colour's own bytes (VertexList.write):
 * the very bytes 1.20.1's builder makes of the floats VertexList.put would hand it, since each of a channel's 256 values
 * comes back itself through {@code c / 255f * 255f} (the builder truncates that product to its byte).
 */
class VertexColourTest {
    @Test
    void everyChannelComesBackThroughTheFloat() {
        for (int c = 0; c < 256; c++) {
            assertEquals((byte) c, (byte) (int) (c / 255f * 255.0F), "channel " + c);
        }
    }
}
