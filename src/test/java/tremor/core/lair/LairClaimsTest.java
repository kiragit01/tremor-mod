package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class LairClaimsTest {
    private static final UUID CARRIER = new UUID(1, 1), OTHER = new UUID(2, 2);

    @Test
    void theCarrierWhoWinsIsOwedTheNode() {
        LairClaims claims = new LairClaims();
        claims.caught(CARRIER, 7, true);
        LairClaims.Claim claim = claims.over(CARRIER, true);
        assertEquals(new LairClaims.Claim(7, true), claim);
        assertTrue(claims.owes(CARRIER));
        assertTrue(claims.claims().isEmpty(), "the claim ends with the trial");
    }

    @Test
    void oneCaughtWithoutTheNodeWinsNothingByIt() {
        LairClaims claims = new LairClaims();
        claims.caught(OTHER, 7, false);
        assertEquals(new LairClaims.Claim(7, false), claims.over(OTHER, true));
        assertFalse(claims.owes(OTHER));
        assertTrue(claims.owed().isEmpty());
    }

    @Test
    void aLostTrialOwesNothingAndNoClaimNothing() {
        LairClaims claims = new LairClaims();
        claims.caught(CARRIER, 3, true);
        claims.over(CARRIER, false);
        assertFalse(claims.owes(CARRIER));
        assertNull(claims.over(OTHER, true), "never caught by a lair");
        assertFalse(claims.owes(OTHER));
    }

    @Test
    void aLairWaitsForItsNodesCarrierOnly() {
        LairClaims claims = new LairClaims();
        claims.caught(OTHER, 7, false);
        assertFalse(claims.awaits(7), "nothing of its is at stake");
        claims.caught(CARRIER, 7, true);
        assertTrue(claims.awaits(7));
        assertFalse(claims.awaits(8));
        claims.over(CARRIER, true);
        assertFalse(claims.awaits(7));
    }

    @Test
    void eachPlayerHasOneClaimTheLatest() {
        LairClaims claims = new LairClaims();
        claims.caught(CARRIER, 3, false);
        claims.caught(CARRIER, 4, true);
        assertEquals(1, claims.claims().size());
        claims.over(CARRIER, true);
        assertTrue(claims.owes(CARRIER));
    }
}
