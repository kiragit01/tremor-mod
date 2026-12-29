package tremor.hearing;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import tremor.core.math.Vec3;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;
import tremor.network.TremorEchoPayload;
import tremor.network.TremorNetwork;
import tremor.TremorSwitch;
import tremor.item.EchoHelmet;

/**
 * The world heard as the creature hears it (the owner, 2026-12-25: «режим эхолокации очень крутой»; 2026-12-26, on giving it to
 * whoever tears a main nest's heart out: «ну было бы круто»): for a while its player sees nothing but what noises show them
 * ({@code tremor.client.echo.EchoView}). Told here: each noise as the mod's own hearing has it (who sneaks makes none, wool
 * swallows it) and the creature's crawling; what a lair sounds of, their client knows by itself. Server thread only.
 */
public final class Echolocation {
    /** A main nest's heart gives it for so long (ticks). */
    public static final int HEART = 200;
    /** Its first beat is seen so far, or its hearer would not know where they are (blocks). */
    private static final float FIRST = 25;
    /** An echo helmet gives it for so long at a press, clicks so loud (a door is about as loud), and is pressed no oftener (ticks). */
    private static final int CLICK = 140, AGAIN = 20;
    private static final double LOUD = 12;
    /** A noise as strong as 1 carries so far (blocks), a stronger one farther by this power of it. */
    private static final double FAR = 4, POWER = 0.8;
    /** Noises nobody would see are not told: farther off than this beyond what they carry (blocks). */
    private static final double SEEN = 40;
    /** The creature is heard crawling this often (ticks), as strong as this for its first and each more mass, from this speed. */
    private static final int CRAWLS = 9;
    private static final double BODY = 5, MASS = 2, STILL = 0.3;

    /** From when until when a player hears so (game time), how far its first beat is seen, and whether their client was told. */
    private static final class Span {
        final long from, until;
        final float first;
        /** What its player is given as it begins: the heart that gives it, if it is theirs to keep. */
        final ItemStack left;
        boolean told;

        Span(long from, long until, float first, ItemStack left) {
            this.from = from;
            this.until = until;
            this.first = first;
            this.left = left;
        }
    }

    private static final Map<UUID, Span> SPANS = new HashMap<>();

    private Echolocation() {
    }

    /**
     * {@code player} hears so for {@code ticks}, {@code after} so many from now, and is given {@code left} then; dead or gone
     * by then, they have it at once ({@link #early}) and hear nothing.
     */
    public static void begin(ServerPlayer player, int after, int ticks, ItemStack left) {
        long from = player.level().getGameTime() + after;
        SPANS.put(player.getUUID(), new Span(from, from + ticks, FIRST, left));
    }

    /**
     * {@code player} pressed the helmet's key: they hear so for a while, and nobody hears that. Pressed again meanwhile, it
     * clicks (the owner, 2026-12-28: «убрать звук от собственного щелчка, точнее, сделать его отдельной возможностью») and they
     * hear so longer: the click is a noise like any other, it shows them what is far round them, and the creature where they
     * are. Each wears the helmet a little.
     */
    public static void click(ServerPlayer player) {
        ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        Span old = SPANS.get(player.getUUID());
        if (old != null && !old.told) {
            return; // a heart just torn out is in the hand
        }
        if (!player.isAlive() || player.isSpectator() || !EchoHelmet.is(helmet) || player.getCooldowns().isOnCooldown(helmet.getItem())
                || TremorSwitch.off(player.serverLevel())) {
            return;
        }
        player.getCooldowns().addCooldown(helmet.getItem(), AGAIN);
        helmet.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(EquipmentSlot.HEAD));
        long now = player.level().getGameTime();
        Span span = new Span(now, Math.max(now + CLICK, old == null ? 0 : old.until), 0, ItemStack.EMPTY);
        span.told = true;
        SPANS.put(player.getUUID(), span);
        TremorNetwork.sendToPlayer(player, new TremorEchoPayload((int) (span.until - now), 0, 0, 0, 0, -1, false));
        if (old != null) {
            player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(), SoundEvents.SCULK_CLICKING, SoundSource.PLAYERS, 1, 1.3F);
            VibrationListener.fromPlayer(player, "click", LOUD, "echo helmet");
        }
    }

    private static boolean hears(ServerPlayer player, long now) {
        Span span = SPANS.get(player.getUUID());
        return span != null && span.told && now < span.until;
    }

    /** Whether anyone in {@code level} hears so now. */
    static boolean listens(ServerLevel level) {
        return !SPANS.isEmpty() && level.players().stream().anyMatch(player -> hears(player, level.getGameTime()));
    }

    static void vibration(ServerLevel level, Vibration vibration, Entity cause) {
        if (listens(level)) {
            tell(level, vibration.source(), vibration.loudness() * vibration.footing(), cause == null ? -1 : cause.getId(), false);
        }
    }

    private static void tell(ServerLevel level, Vec3 at, double strength, int who, boolean creature) {
        if (!(strength > 0)) {
            return; // nobody hears it, so nobody is seen by it
        }
        double reach = FAR * Math.pow(strength, POWER);
        for (ServerPlayer player : level.players()) {
            if (hears(player, level.getGameTime()) && player.distanceToSqr(at.x(), at.y(), at.z()) < (reach + SEEN) * (reach + SEEN)) {
                TremorNetwork.sendToPlayer(player, new TremorEchoPayload(0, at.x(), at.y(), at.z(), (float) reach, who, creature));
            }
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SPANS.isEmpty()) {
            return;
        }
        long now = event.getServer().overworld().getGameTime();
        SPANS.entrySet().removeIf(entry -> {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            Span span = entry.getValue();
            if (player == null || !player.isAlive() || now >= span.until) {
                return true;
            }
            if (!span.told && now >= span.from) {
                span.told = true;
                TremorNetwork.sendToPlayer(player, new TremorEchoPayload((int) (span.until - now), 0, 0, 0, span.first, -1, false));
                if (!span.left.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(span.left);
                }
            }
            return false;
        });
        if (event.getServer().getTickCount() % CRAWLS != 0) {
            return;
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            if (!listens(level)) {
                continue;
            }
            for (TremorRuntime runtime : TremorManager.runtimes(level)) {
                TremorEntity entity = runtime.entity();
                if (entity != null && entity.crawler().speed() > STILL) {
                    tell(level, entity.crawler().position(), BODY + MASS * (entity.mass() - 1), -1, true);
                }
            }
        }
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        early(event.getEntity());
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        early(event.getEntity());
    }

    /** {@code gone} is dead or leaves: a heart they have not been given yet falls with all they had, or is saved with them. */
    private static void early(LivingEntity gone) {
        Span span = gone instanceof ServerPlayer ? SPANS.remove(gone.getUUID()) : null;
        if (span != null && !span.told) {
            ((ServerPlayer) gone).getInventory().placeItemBackInInventory(span.left);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SPANS.clear();
    }
}
