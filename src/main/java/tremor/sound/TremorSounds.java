package tremor.sound;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;
import tremor.Tremor;

/**
 * The mod's sound events (SPEC 13), with sounds of its own (assets/tremor/sounds.json; synthesised by
 * {@code tools/sounds/synth.py}); a resource pack can replace any of them by id.
 */
public final class TremorSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, Tremor.MODID);

    /** Low rumble of the rock: the entity grows alert. */
    public static final RegistryObject<SoundEvent> RUMBLE = register("entity.tremor.rumble");
    /**
     * A listening entity sends a ring of ripples through the ground (SPEC 8, ALERT): one at the start of each ring, so
     * the rings are heard as they are seen.
     */
    public static final RegistryObject<SoundEvent> RIPPLE = register("entity.tremor.ripple");
    /**
     * The entity rises to its peak, AWAKENING (SPEC 13): a roar heard far, wherever it is. The pull of an Awakening
     * itself is {@link #AWAKEN}, at the player it takes.
     */
    public static final RegistryObject<SoundEvent> RAGE = register("entity.tremor.rage");
    /** Rock cracking: the entity starts hunting. */
    public static final RegistryObject<SoundEvent> CRACK = register("entity.tremor.crack");
    /** The ground "sighs": the entity calms down, or sinks away. */
    public static final RegistryObject<SoundEvent> SIGH = register("entity.tremor.sigh");
    /** Rustle of the ground while the bump moves (volume and pitch follow speed and stage). */
    public static final RegistryObject<SoundEvent> RUSTLE = register("entity.tremor.rustle");
    /** The bump strikes a player. */
    public static final RegistryObject<SoundEvent> STRIKE = register("entity.tremor.strike");
    /** Pulse of the heart node during the awakening (stage 4). */
    public static final RegistryObject<SoundEvent> PULSE = register("entity.tremor.pulse");
    /** The awakening begins (stage 4). */
    public static final RegistryObject<SoundEvent> AWAKEN = register("entity.tremor.awaken");
    /**
     * A rush of air into the light: the player gets out of the hollow over its edge (SPEC 9 "Побег"), as the screen
     * turns white ({@code tremor.client.ClientBlackout}); played by the client, so the move out does not cut it short.
     */
    public static final RegistryObject<SoundEvent> ESCAPE = register("entity.tremor.escape");
    /** The ground lets the player go: the node is destroyed, an Awakening won (SPEC 9 "Победа"). */
    public static final RegistryObject<SoundEvent> RELEASE = register("entity.tremor.release");
    /**
     * Low hum of the ground around a player in the zone of an awakening, played as a loop (SPEC 9: "остаётся низкий
     * гул"); so a loopable sound, unlike the short {@link #RUMBLE}.
     */
    public static final RegistryObject<SoundEvent> HUM = register("entity.tremor.hum");
    /**
     * The soft ground of the hollow pulling a player in (SPEC 9: "Затягивание"): a slow squelch and creak, played
     * again and again while the player sinks.
     */
    public static final RegistryObject<SoundEvent> PULL = register("entity.tremor.pull");
    /** The mock of the draught into the escape tunnel of the hollow: air drawn in, faint, from its mouth. */
    public static final RegistryObject<SoundEvent> DRAUGHT = register("entity.tremor.draught");
    /**
     * A faint, deep thump of the ground under a player in the hollow as the ring of a beat of the node runs under them
     * (SPEC 9 phase 2), unlike the {@link #PULSE} of the node itself.
     */
    public static final RegistryObject<SoundEvent> THUMP = register("entity.tremor.thump");

    private TremorSounds() {
    }
    /** A resonance arrow drawn: its head starts to ring. */
    public static final RegistryObject<SoundEvent> RESONANCE_DRAW = register("item.tremor.resonance_arrow.draw");
    /** A resonance arrow flying: a whirring ring. */
    public static final RegistryObject<SoundEvent> RESONANCE_FLIGHT = register("item.tremor.resonance_arrow.flight");
    /** A resonance arrow bursts into its pulse. */
    public static final RegistryObject<SoundEvent> RESONANCE_HIT = register("item.tremor.resonance_arrow.hit");
    /** A resonance arrow's pulse soaks up a listener's signal or the small ones: its ring swallowed. */
    public static final RegistryObject<SoundEvent> RESONANCE_SOAK = register("item.tremor.resonance_arrow.soak");
    /** A resonance arrow that struck nothing rings into the ground: a deep hum the tremor may hear. */
    public static final RegistryObject<SoundEvent> RESONANCE_GROUND = register("item.tremor.resonance_arrow.ground");
    /** Struck by a resonance arrow: the ears ring. */
    public static final RegistryObject<SoundEvent> RESONANCE_DAZE = register("entity.tremor.resonance.daze");
    /** A listener hears and sends its signal. */
    public static final RegistryObject<SoundEvent> LISTENER_PING = register("entity.tremor.listener.ping");
    /** A listener breathes. */
    public static final RegistryObject<SoundEvent> LISTENER_BREATH = register("entity.tremor.listener.breath");
    /** A listener's signal reaches its tremor. */
    public static final RegistryObject<SoundEvent> LISTENER_RELAY = register("entity.tremor.listener.relay");
    /** Rock drawn out of a ceiling by a stalactite crawler. */
    public static final RegistryObject<SoundEvent> CRAWLER_GRIND = register("entity.tremor.crawler.grind");
    /** A crawler creeping over the ceiling: a soft scrape of stone (no step: the user). */
    public static final RegistryObject<SoundEvent> CRAWLER_CREEP = register("entity.tremor.crawler.creep");
    /** A crawler crackling before it drops its stalactites, its last snap as they come off. */
    public static final RegistryObject<SoundEvent> CRAWLER_CRACKLE = register("entity.tremor.crawler.crackle");
    /** A crawler going away into the rock, driven off by a light or its block broken: quiet. */
    public static final RegistryObject<SoundEvent> CRAWLER_SINK = register("entity.tremor.crawler.sink");
    /** A frozen tremor drawing in before its ring goes out: a low hum rising. */
    public static final RegistryObject<SoundEvent> ECHO_CHARGE = register("entity.tremor.echo.charge");
    /** Its echo found the player who hears it: a dull knock from below (to them only). */
    public static final RegistryObject<SoundEvent> ECHO_FOUND = register("entity.tremor.echo.found");
    /** A crack opening down a finger of the grip on a lair's heart, and the next point of it lighting. */
    public static final RegistryObject<SoundEvent> GRIP_SPLIT = register("block.tremor.lair_grip.split");
    /** A point of the grip struck open: the crunch under its wet break. */
    public static final RegistryObject<SoundEvent> GRIP_BURST = register("block.tremor.lair_grip.burst");
    /** A finger of the grip tearing away and sinking into the floor. */
    public static final RegistryObject<SoundEvent> GRIP_TEAR = register("block.tremor.lair_grip.tear");
    /** A small one mending the grip: flesh growing shut, wet. */
    public static final RegistryObject<SoundEvent> GRIP_MEND = register("block.tremor.lair_grip.mend");
    /*
     * The thumper's block sounds and its blow, as on 1.21.1 (its heavy core and the mace's heavy smash on the ground):
     * 1.20.1 has neither, so their sound files are copied from 1.21.1 (heavy_core_*, mace_smash_ground_heavy).
     */
    public static final RegistryObject<SoundEvent> THUMPER_BREAK = register("block.tremor.thumper.break");
    public static final RegistryObject<SoundEvent> THUMPER_STEP = register("block.tremor.thumper.step");
    public static final RegistryObject<SoundEvent> THUMPER_PLACE = register("block.tremor.thumper.place");
    public static final RegistryObject<SoundEvent> THUMPER_HIT = register("block.tremor.thumper.hit");
    public static final RegistryObject<SoundEvent> THUMPER_FALL = register("block.tremor.thumper.fall");
    public static final RegistryObject<SoundEvent> THUMPER_SMASH = register("block.tremor.thumper.smash");
    /** The trap's mouth swallowing a thing for good: 1.21.1's sponge absorbing, which 1.20.1 lacks (sponge_absorb*, copied). */
    public static final RegistryObject<SoundEvent> TRAP_ABSORB = register("block.tremor.trap.absorb");

    /** A living lair's heart heard from far off, a dozen blocks off toward it (to one player: the far beat). */
    public static final RegistryObject<SoundEvent> FAR_BEAT = register("ambient.tremor.far_beat");
    /** A trap's node beating, the fuller the faster: the warden's heartbeat under a subtitle of its own. */
    public static final RegistryObject<SoundEvent> NODE_BEAT = register("block.tremor.node.beat");
    /** A lair's heart beating in its sleep: the warden's heartbeat under a subtitle of its own. */
    public static final RegistryObject<SoundEvent> LAIR_HEART_BEAT = register("block.tremor.lair_heart.beat");

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }

    private static RegistryObject<SoundEvent> register(String path) {
        ResourceLocation id = new ResourceLocation(Tremor.MODID, path);
        return SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(id));
    }
}
