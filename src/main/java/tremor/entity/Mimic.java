package tremor.entity;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.behavior.Mimicry;
import tremor.core.behavior.Trait;
import tremor.core.math.Vec3;
import tremor.network.TremorMimicPayload;

/**
 * The mimic (the owner, 2026-12-10, «Пересмешник»: «Повторяет из-под земли звуки, которые слышала: твои шаги, дверь,
 * сундук, корову. Правил не меняет, это чистый страх»), one tremor in eight by its number ({@link Trait}). It keeps
 * the last sounds played within {@value #HEARS} blocks of it (a player's steps, a door, a chest, a cow: a player's,
 * a block's, an animal's or a monster's; not its own, nor music, weather or the like), the latest of each kind; now and
 * then, while it searches and has not heard a player for a while ({@link Mimicry#due}), it stops, its rustle dies down,
 * and it plays one of them back from under the ground by its hill, lower and muffled (its brain waits a moment, unless it
 * hears a player): a sound for the players within {@value #PLAYERS} blocks only
 * ({@link TremorMimicPayload}), no vibration, nothing hears it, no rule changes. Per entity in memory (forgotten when
 * it is unloaded); server thread only.
 */
public final class Mimic {
    /** It keeps the sounds played this near it (blocks). */
    static final double HEARS = 48;
    /** It plays one back only with a player this near it (blocks), for the players this near the place. */
    static final double PLAYERS = 32;

    /** {@code people}: a player's own or a block's (a door, a chest), not a mob's. */
    private record Heard(ResourceLocation sound, boolean people, float volume, float pitch, long at) {
    }

    private static final class Memory {
        final ArrayDeque<Heard> heard = new ArrayDeque<>();
        long lastAt = Long.MIN_VALUE / 2;
        long gap = Mimicry.GAP_MIN;
        /** The one it is about to play back, from where and when; while it stands still for it, till when. */
        Heard pending;
        double x, y, z;
        long playAt, stillUntil = Long.MIN_VALUE;
        boolean played;
    }

    private static final Map<TremorEntity, Memory> MEMORY = new WeakHashMap<>();

    private Mimic() {
    }

    /** A sound played on the server: the mimics within {@value #HEARS} blocks of it keep it. */
    public static void onSound(PlayLevelSoundEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getSound() == null) {
            return;
        }
        SoundSource source = event.getSource();
        if (source != SoundSource.PLAYERS && source != SoundSource.BLOCKS && source != SoundSource.NEUTRAL
                && source != SoundSource.HOSTILE) {
            return;
        }
        ResourceLocation id = event.getSound().value().getLocation();
        if (Tremor.MODID.equals(id.getNamespace())) {
            return; // its own and the mod's other sounds
        }
        net.minecraft.world.phys.Vec3 at = event instanceof PlayLevelSoundEvent.AtPosition p ? p.getPosition()
                : event instanceof PlayLevelSoundEvent.AtEntity e ? e.getEntity().position() : null;
        if (at == null) {
            return;
        }
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity == null || entity.trait() != Trait.MIMIC) {
                continue;
            }
            Vec3 c = entity.crawler().position();
            if (at.distanceToSqr(c.x(), c.y(), c.z()) > HEARS * HEARS) {
                continue;
            }
            Memory memory = MEMORY.computeIfAbsent(entity, e -> new Memory());
            memory.heard.removeIf(h -> h.sound.equals(id)); // the latest of each kind
            memory.heard.addLast(new Heard(id, source == SoundSource.PLAYERS || source == SoundSource.BLOCKS,
                    event.getNewVolume(), event.getNewPitch(), level.getGameTime()));
            while (memory.heard.size() > Mimicry.KEPT) {
                memory.heard.removeFirst();
            }
        }
    }

    /**
     * The mind's tick ({@link TremorMind#think}), before its brain's: a mimic that {@code searching} has not heard a
     * player for {@code sincePlayer} ticks, if it is time ({@link Mimicry#due}) and a player is near to hear it, stops
     * and stands still ({@link Mimicry#STILL}); once its rustle has died down ({@link Mimicry#HUSH}) it plays one of the
     * sounds it keeps back. Whether it stands still now (its brain waits meanwhile).
     */
    static boolean tick(ServerLevel level, TremorRuntime runtime, TremorEntity entity, boolean searching,
                        long sincePlayer, RandomSource random) {
        Memory memory = MEMORY.get(entity);
        long now = level.getGameTime();
        if (memory == null) {
            return false;
        }
        if (memory.pending != null && now >= memory.playAt) {
            play(level, entity, memory, now);
        }
        if (now < memory.stillUntil) {
            return true;
        }
        if (!Mimicry.due(searching, sincePlayer, now - memory.lastAt, memory.gap)) {
            return false;
        }
        List<Heard> playable = memory.heard.stream().filter(h -> Mimicry.playable(now - h.at)).toList();
        Vec3 c = entity.crawler().position();
        if (playable.isEmpty() || level.players().stream().noneMatch(p -> !p.isSpectator()
                && p.distanceToSqr(c.x(), c.y(), c.z()) <= PLAYERS * PLAYERS)) {
            return false;
        }
        memory.pending = playable.get(random.nextInt(playable.size()));
        double angle = random.nextDouble() * Math.PI * 2, off = 1 + random.nextDouble() * 3;
        memory.x = c.x() + Math.cos(angle) * off;
        memory.y = c.y() - 2;
        memory.z = c.z() + Math.sin(angle) * off;
        memory.playAt = now + Mimicry.HUSH;
        memory.stillUntil = now + Mimicry.STILL;
        memory.lastAt = now;
        memory.gap = Mimicry.gap(random.nextDouble());
        runtime.stop(); // it stops and goes quiet first
        return true;
    }

    /** It heard a player: it stands still no longer, and what it was about to play back it lets be. */
    static void heardPlayer(TremorEntity entity) {
        Memory memory = MEMORY.get(entity);
        if (memory != null) {
            memory.pending = null;
            memory.stillUntil = Long.MIN_VALUE;
        }
    }

    private static void play(ServerLevel level, TremorEntity entity, Memory memory, long now) {
        Heard heard = memory.pending;
        memory.pending = null;
        memory.played |= heard.people;
        float volume = Mimicry.volume(heard.volume), pitch = heard.pitch * Mimicry.LOWER;
        PacketDistributor.sendToPlayersNear(level, null, memory.x, memory.y, memory.z, PLAYERS,
                new TremorMimicPayload(heard.sound, memory.x, memory.y, memory.z, volume, pitch));
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d, the mimic, plays back %s (heard %.0f s ago) from "
                        + "under the ground at %.1f %.1f %.1f, volume %.2f, pitch %.2f; next in %d s at the soonest",
                entity.instance(), heard.sound, (now - heard.at) / 20.0, memory.x, memory.y, memory.z, volume, pitch,
                memory.gap / 20));
    }

    /** Whether the mimic has played a player's sound back yet, not only mobs'. */
    static boolean played(TremorEntity entity) {
        Memory memory = MEMORY.get(entity);
        return memory != null && memory.played;
    }

    /** For /tremor info: how many sounds the mimic keeps now. */
    public static int kept(TremorEntity entity) {
        Memory memory = MEMORY.get(entity);
        return memory == null ? 0 : memory.heard.size();
    }
}
