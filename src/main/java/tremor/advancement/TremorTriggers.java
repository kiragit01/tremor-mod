package tremor.advancement;

import net.minecraft.advancements.CriterionTrigger;
import net.minecraft.advancements.critereon.PlayerTrigger;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import tremor.Tremor;

/**
 * The moments the mod's advancements open at ({@code data/tremor/advancement}: the hints, the owner, 2026-11-26/27),
 * each a trigger of vanilla's own plain kind (as its {@code hero_of_the_village}), fired where the moment happens. A
 * hint for a place opens before the player needs it: the hollow's at the first Awakening, the raid's as a lair is found.
 */
public final class TremorTriggers {
    private static final DeferredRegister<CriterionTrigger<?>> TRIGGERS = DeferredRegister.create(Registries.TRIGGER_TYPE,
            Tremor.MODID);

    /** A tremor's hill within the reach of its rustle ({@code tremor.entity.TremorManager}): heard or seen. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> TREMOR_NEAR = moment("tremor_near");
    /** The player is in the hollow (the owner, 2026-12-03: only once they are in it); the id stays "awakening" so
     *  the hollow's advancement already earned stays earned. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> HOLLOW = moment("awakening");
    /** The shards' ritual is called for the player. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> RITUAL = moment("ritual");
    /** In a living lair's ways: the raid's hint, before its heart is touched. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> LAIR = moment("lair");
    /** A lair's raid begins with the player in it. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> RAID = moment("raid");
    /** A tentacle of the grip tears away with the player in the raid: the escape's hint, before the node falls. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> TENTACLE = moment("tentacle");
    /** The player takes a lair's node: the lair closes behind them. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> ESCAPE = moment("escape");
    /** The player is out of the lair with its node. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> OUT = moment("out");
    /** A node under a thumper catches a tremor with the player by it ({@code tremor.entity.Traps}). */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> TRAP = moment("trap");
    /** A lair closed on the player and the trial takes them. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> CAUGHT = moment("caught");
    /** The trial takes the player, any way, into the wasteland. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> WASTELAND = moment("wasteland");
    /** The player arrives in the Depth (its first frame is still: time to read). */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> DEPTH = moment("depth");
    /** The player arrives on the belly's shore. */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> SHORE = moment("shore");
    /**
     * A main nest dies quietly by its roots ({@code tremor.lair.MainNests}): all of them pulled out, the player among those
     * who pulled them ({@code nest_roots}); all of them tied with its own vine, the player among those who tied them
     * ({@code nest_tied}). The owner, 2026-12-05: «можно добавить достижения типа для стелс убийства где будет описано это».
     */
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> NEST_ROOTS = moment("nest_roots");
    public static final DeferredHolder<CriterionTrigger<?>, PlayerTrigger> NEST_TIED = moment("nest_tied");

    private TremorTriggers() {
    }

    private static DeferredHolder<CriterionTrigger<?>, PlayerTrigger> moment(String name) {
        return TRIGGERS.register(name, PlayerTrigger::new);
    }

    public static void register(IEventBus modBus) {
        TRIGGERS.register(modBus);
    }

    /** {@code moment} for {@code player}; a test's stand-in (a fake player) has no advancements of its own. */
    public static void fire(DeferredHolder<CriterionTrigger<?>, PlayerTrigger> moment, ServerPlayer player) {
        if (player != null && !(player instanceof FakePlayer)) {
            moment.get().trigger(player);
        }
    }
}
