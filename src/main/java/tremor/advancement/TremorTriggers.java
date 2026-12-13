package tremor.advancement;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.advancements.critereon.PlayerTrigger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import tremor.Tremor;

/**
 * The moments the mod's advancements open at ({@code data/tremor/advancements}: the hints, the owner, 2026-11-26/27),
 * each a trigger of vanilla's own plain kind (as its {@code hero_of_the_village}), fired where the moment happens. A
 * hint for a place opens before the player needs it: the hollow's at the first Awakening, the raid's as a lair is found.
 */
public final class TremorTriggers {
    private static final List<PlayerTrigger> ALL = new ArrayList<>();

    /** A tremor's hill within the reach of its rustle ({@code tremor.entity.TremorManager}): heard or seen. */
    public static final PlayerTrigger TREMOR_NEAR = moment("tremor_near");
    /** The player is in the hollow (the owner, 2026-12-03: only once they are in it); the id stays "awakening" so
     *  the hollow's advancement already earned stays earned. */
    public static final PlayerTrigger HOLLOW = moment("awakening");
    /** The shards' ritual is called for the player. */
    public static final PlayerTrigger RITUAL = moment("ritual");
    /** In a living lair's ways: the raid's hint, before its heart is touched. */
    public static final PlayerTrigger LAIR = moment("lair");
    /** A lair's raid begins with the player in it. */
    public static final PlayerTrigger RAID = moment("raid");
    /** A tentacle of the grip tears away with the player in the raid: the escape's hint, before the node falls. */
    public static final PlayerTrigger TENTACLE = moment("tentacle");
    /** The player takes a lair's node: the lair closes behind them. */
    public static final PlayerTrigger ESCAPE = moment("escape");
    /** The player is out of the lair with its node. */
    public static final PlayerTrigger OUT = moment("out");
    /** A node under a thumper catches a tremor with the player by it ({@code tremor.entity.Traps}). */
    public static final PlayerTrigger TRAP = moment("trap");
    /** A lair closed on the player and the trial takes them. */
    public static final PlayerTrigger CAUGHT = moment("caught");
    /** The trial takes the player, any way, into the wasteland. */
    public static final PlayerTrigger WASTELAND = moment("wasteland");
    /** The player arrives in the Depth (its first frame is still: time to read). */
    public static final PlayerTrigger DEPTH = moment("depth");
    /** The player arrives on the belly's shore. */
    public static final PlayerTrigger SHORE = moment("shore");
    /**
     * A main nest dies quietly by its roots ({@code tremor.lair.MainNests}): all of them pulled out, the player among those
     * who pulled them ({@code nest_roots}); all of them tied with its own vine, the player among those who tied them
     * ({@code nest_tied}). The owner, 2026-12-05: «можно добавить достижения типа для стелс убийства где будет описано это».
     */
    public static final PlayerTrigger NEST_ROOTS = moment("nest_roots");
    public static final PlayerTrigger NEST_TIED = moment("nest_tied");

    private TremorTriggers() {
    }

    private static PlayerTrigger moment(String name) {
        PlayerTrigger trigger = new PlayerTrigger(new ResourceLocation(Tremor.MODID, name));
        ALL.add(trigger);
        return trigger;
    }

    /** Vanilla's triggers are a plain map on 1.20.1: filled on the main thread, not during the parallel mod loading. */
    public static void register(IEventBus modBus) {
        modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> ALL.forEach(CriteriaTriggers::register)));
    }

    /** {@code moment} for {@code player}; a test's stand-in (a fake player) has no advancements of its own. */
    public static void fire(PlayerTrigger moment, ServerPlayer player) {
        if (player != null && !(player instanceof FakePlayer)) {
            moment.trigger(player);
        }
    }
}
