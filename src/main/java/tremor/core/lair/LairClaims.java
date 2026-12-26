package tremor.core.lair;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What a lair in the world owes after its trial: who it put into the trial (which lair, and whether they carried its
 * node as it caught them), and who won theirs and is owed a node once home. Only the one who carried the node gets it
 * (the owner, 2026-11-28: «Только нёсшему»); the others it caught win nothing by it. Plain Java; the lairs' data keeps
 * it with the world.
 */
public final class LairClaims {
    /** A claim on a lair's node: the lair, and whether they carried its node when it caught them. */
    public record Claim(int lair, boolean carried) {
    }

    private final Map<UUID, Claim> caught = new HashMap<>();
    private final Set<UUID> owed = new HashSet<>();

    /** {@code player} is put into the trial by lair {@code lair}, carrying its node or not. */
    public void caught(UUID player, int lair, boolean carried) {
        caught.put(player, new Claim(lair, carried));
    }

    /**
     * The trial of {@code player} is over, {@code won} or not: their claim ends, and a node is owed them if they won it
     * carrying the node. The claim that ended, or null if they had none.
     */
    public Claim over(UUID player, boolean won) {
        Claim claim = caught.remove(player);
        if (claim != null && won && claim.carried()) {
            owed.add(player);
        }
        return claim;
    }

    /** Whether a node is owed {@code player}. */
    public boolean owes(UUID player) {
        return owed.contains(player);
    }

    /** Whether one who carried the node of lair {@code lair} is still in the trial it put them into: whose it is, is open. */
    public boolean awaits(int lair) {
        return caught.values().stream().anyMatch(claim -> claim.carried() && claim.lair() == lair);
    }

    /** Every claim, by player (its lairs' data saves and loads them; changed in place). */
    public Map<UUID, Claim> claims() {
        return caught;
    }

    /** Everyone owed a node (its lairs' data saves and loads them; changed in place: paid, one is taken out). */
    public Set<UUID> owed() {
        return owed;
    }
}
