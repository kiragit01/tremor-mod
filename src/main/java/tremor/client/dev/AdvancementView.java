package tremor.client.dev;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * Autotests only: the advancement screen on the mod's tab for its stills ({@code probe advancements[-<name>]}), the
 * mouse off the tree or over advancement {@code tremor:<name>} so that vanilla draws its title and description; and
 * the game's language ({@code probe lang-<code>}), for stills in both.
 */
public final class AdvancementView {
    private AdvancementView() {
    }

    public static String lang(String code) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.languageCode = code;
        mc.getLanguageManager().setSelected(code);
        mc.reloadResourcePacks(); // as the language screen does (not saved: the run's options stay as they were)
        return "probe: language " + code + ", resources reloading";
    }

    /** {@code what}: {@code advancements} (the mouse off the tree) or {@code advancements-<name>}. */
    public static String show(String what) {
        Minecraft mc = Minecraft.getInstance();
        ClientAdvancements all = mc.player.connection.getAdvancements();
        AdvancementHolder root = all.get(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "root"));
        if (root == null) {
            return "probe: the mod's advancement tab is not open to this player yet";
        }
        if (!(mc.screen instanceof AdvancementsScreen)) {
            mc.setScreen(new AdvancementsScreen(all));
        }
        AdvancementsScreen screen = (AdvancementsScreen) mc.screen;
        all.setSelectedTab(root, true);
        String name = what.startsWith("advancements-") ? what.substring("advancements-".length()) : null;
        AdvancementNode node = name == null ? null : all.getTree().get(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, name));
        AdvancementWidget widget = node == null ? null : screen.getAdvancementWidget(node);
        double guiX = 1, guiY = 1; // off the tree
        if (widget != null) {
            // The tab as it centres itself on its first frame (AdvancementTab.drawContents), nothing dragged since.
            int[] box = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
            bounds(screen, all.getTree().get(root), box);
            int scrollX = 117 - (box[1] + box[0]) / 2, scrollY = 56 - (box[3] + box[2]) / 2;
            guiX = (screen.width - AdvancementsScreen.WINDOW_WIDTH) / 2 + 9 + scrollX + widget.getX() + 13;
            guiY = (screen.height - AdvancementsScreen.WINDOW_HEIGHT) / 2 + 18 + scrollY + widget.getY() + 13;
        }
        try {
            // The mouse as the game reads it, moved without the system's cursor (whatever the window's focus).
            set("xpos", (guiX + 0.5) * mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth());
            set("ypos", (guiY + 0.5) * mc.getWindow().getScreenHeight() / mc.getWindow().getGuiScaledHeight());
        } catch (ReflectiveOperationException e) {
            return "probe: the mouse could not be moved: " + e;
        }
        return "probe: advancements" + (name == null ? "" : widget == null ? ", " + name + " not shown" : ", over " + name);
    }

    /** The tab's tree as its widgets fill it: {minX, maxX, minY, maxY}, as AdvancementTab adds them up. */
    private static void bounds(AdvancementsScreen screen, AdvancementNode node, int[] box) {
        AdvancementWidget widget = screen.getAdvancementWidget(node);
        if (widget != null) {
            box[0] = Math.min(box[0], widget.getX());
            box[1] = Math.max(box[1], widget.getX() + 28);
            box[2] = Math.min(box[2], widget.getY());
            box[3] = Math.max(box[3], widget.getY() + 27);
        }
        for (AdvancementNode child : node.children()) {
            bounds(screen, child, box);
        }
    }

    private static void set(String field, double value) throws ReflectiveOperationException {
        java.lang.reflect.Field f = net.minecraft.client.MouseHandler.class.getDeclaredField(field);
        f.setAccessible(true);
        f.setDouble(Minecraft.getInstance().mouseHandler, value);
    }
}
