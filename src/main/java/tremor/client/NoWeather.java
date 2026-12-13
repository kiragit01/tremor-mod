package tremor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.event.TickEvent;
import tremor.depth.Depth;
import tremor.hollow.HollowDimension;
import tremor.wasteland.Wasteland;

/**
 * No weather in the mod's own dimensions (the hollow, the wasteland, the Depth). Their time of day is their own
 * ({@code fixed_time}), but the game keeps one rain for the overworld and every dimension with a sky, and tells the
 * client how hard it rains there: in an overworld storm their light and fog went darker, and a shader pack fogged them
 * over (the owner, 2026-12-13: «иногда будто есть баг что то ли туман то ли более темное окружение при шейдерах в
 * измерении пустоши или глубины»). So the client holds their rain and thunder at nothing before each tick and each
 * frame, whatever came in between. None of their biomes rains, so the server's own rain there changes nothing.
 */
public final class NoWeather {
    private NoWeather() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            clear();
        }
    }

    public static void onRenderFrame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            clear();
        }
    }

    private static void clear() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && (HollowDimension.is(level) || Wasteland.is(level) || Depth.is(level))) {
            level.setRainLevel(0);
            level.setThunderLevel(0);
        }
    }
}
