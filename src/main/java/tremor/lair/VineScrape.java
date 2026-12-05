package tremor.lair;

import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorVinePayload;

/**
 * The vine of a world lair's own web: shears no longer take it, before the lair is shut or after (it counts as half dead;
 * the owner, 2026-12-04: «"стой" я про лозу которую можно добывать. А обычная лоха пусть везде так и будет»): vine comes
 * from a living nest's strand alone ({@code MainNests}, cut with shears). The web itself lies, looks and dries as before;
 * the faces 2.1.0's shears took off are still kept with the lair ({@link Lair#scraped}) and told to its clients, which
 * thin its web out there ({@code tremor.client.lair.LairVeins}).
 */
final class VineScrape {
    private VineScrape() {
    }

    /** What the clients of {@code lair} are told of the faces of its web the shears took off. */
    static TremorVinePayload told(Lair lair) {
        return new TremorVinePayload(-1_000_000 - lair.id, lair.scraped.toLongArray());
    }
}
