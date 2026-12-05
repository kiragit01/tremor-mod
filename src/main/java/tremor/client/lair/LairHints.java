package tremor.client.lair;

import java.util.List;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.Tags;
import tremor.client.hint.SpotHints;
import tremor.core.lair.NestDrag;

/**
 * The lair's things hinted ({@link SpotHints}): the tentacles holding a hung player, told by {@link NestHold#draw}'s
 * one call as drawn. Shears, a sword or an axe cut a nest's tentacle in 3 strikes, a bare hand in 8
 * ({@code MainNests.strike}).
 */
final class LairHints {
    private LairHints() {
    }

    /** NestHold's one call each frame: tentacle {@code k} of {@code nest} as drawn ({x, y, z, size, .., along} a lump). */
    static void tentacle(LairNests.Nest nest, int k, List<double[]> lumps, double now) {
        if (!SpotHints.on() || nest.freeAt >= 0 || nest.drag == null || now - nest.holdAt < nest.drag.hang()) {
            return;
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.HUNG, nest, k);
        int n = lumps.size(), gash = 0;
        s.points(n, true);
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double[] l = lumps.get(i);
            s.at[3 * i] = l[0];
            s.at[3 * i + 1] = l[1];
            s.at[3 * i + 2] = l[2];
            s.aim[i] = Math.max(0.28, l[3] * 1.6); // NestHold.aim's own test
            if (Math.abs(l[8] - 0.5) < nearest) { // its middle, where the gash opens
                nearest = Math.abs(l[8] - 0.5);
                gash = i;
            }
        }
        s.anchor = gash;
        cutting(s, NestDrag.hits(nest.hits, k));
    }

    /** What cuts a nest's tentacle or strand, the strikes it takes, how far through it is. */
    private static void cutting(SpotHints.Spot s, int hits) {
        s.tool = SpotHints.carried(t -> t.is(Tags.Items.TOOLS_SHEAR) || t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        s.strikes = (int) Math.ceil(NestDrag.THROUGH / (double) (s.tool.isEmpty() ? NestDrag.BARE : NestDrag.TOOL));
        s.done = Math.min(1, hits / (double) NestDrag.THROUGH);
    }
}
