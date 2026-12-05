package tremor.core.lair;

/**
 * A shard in a won lair's caches (the owner, 2026-12-04, of one in a cache: «нууу, если шанс редкий наверное пусть будет.
 * просто тогда у кого кипивентори изи что-ли получится»): a lair won has a {@link #CHANCE} chance that one cache of it
 * still standing gets one shard, never more than one a lair, by the lair's seed (so it is the same however often the
 * world is loaded). The one place to change the chance. Plain Java.
 */
public final class CacheShard {
    /** The chance a won lair has a shard in a cache. */
    public static final double CHANCE = 0.25;

    private CacheShard() {
    }

    /** Which of {@code standing} caches gets the shard for the lair of {@code seed}: its index, or -1 for none. */
    public static int pick(long seed, int standing) {
        java.util.Random random = new java.util.Random(tremor.core.math.SeedMix.of(seed, 0x5348415244L));
        return standing > 0 && random.nextDouble() < CHANCE ? random.nextInt(standing) : -1;
    }
}
