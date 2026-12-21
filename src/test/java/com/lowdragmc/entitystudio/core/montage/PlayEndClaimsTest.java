package com.lowdragmc.entitystudio.core.montage;

import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Library;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Recorder;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.clip;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.player;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.simple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.PlayEndClaims;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * "A walk ended this play" ({@link PlayEndClaims}), on the two ends of the wire. Here beside the montage tests for their
 * fixtures: a play the client made itself is named by its key alone, as its records are never applied there and it
 * has no server id to give.
 */
class PlayEndClaimsTest {

    private static final String REF = "lib:swing";

    private final Clip clip = clip("swing", 1f);
    private final Montage montage = simple(clip, Montage.defaultSections());
    private final Library library = new Library().with(clip);
    private long now;

    /** A walk-out the server armed for one play: ended or not. */
    private static final class Ending implements MovementComponent.EndOnMove {
        boolean ended;

        @Override
        public boolean live() {
            return !ended;
        }

        @Override
        public void end() {
            ended = true;
        }
    }

    private PlayEndClaims serverClaims(MontagePlayer server) {
        return new PlayEndClaims(server, play -> 0, new MontageReplication.StoppedAhead(), (m, k, id) -> {}, () -> now);
    }

    private static void runOut(MontagePlayer player, int play) {
        player.stopInstance(play, 0f);
        for (int step = 0; step < 4 && player.instance(play) != null; step++) {
            player.advance(0.05f);
        }
    }

    /**
     * One run playing the same montage twice under its activation key: the claim for the first, waiting for that play's
     * window, does not end the second when its window passes — it is pinned to the play under the key when it came.
     */
    @Test
    void aClaimByKeyIsPinnedToThePlayUnderItWhenItCame() {
        MontagePlayer server = player(library, new Recorder());
        PlayEndClaims claims = serverClaims(server);
        int key = MontagePlayer.nextPredictionKey();
        int first = server.play(montage, REF, 1f, 0f, true, key);
        claims.receive(REF, key, 0); // the client is ahead: the server's window on the first has not passed yet
        runOut(server, first); // and the first ends here without its window passing (cut, say)

        int second = server.play(montage, REF, 1f, 0f, true, key);
        Ending secondsEnding = new Ending();
        claims.arm(second, secondsEnding);
        assertFalse(secondsEnding.ended, "the first play's claim ended the second");

        // the control: a claim that comes while the second plays is the second's
        claims.receive(REF, key, 0);
        assertTrue(secondsEnding.ended);
    }

    /** A claim for a play the server has not started yet still waits for it, as it always did. */
    @Test
    void aClaimByKeyBeforeThePlayIsHereWaitsForIt() {
        MontagePlayer server = player(library, new Recorder());
        PlayEndClaims claims = serverClaims(server);
        int key = MontagePlayer.nextPredictionKey();
        claims.receive(REF, key, 0);
        int play = server.play(montage, REF, 1f, 0f, true, key);
        Ending ending = new Ending();
        claims.arm(play, ending);
        assertTrue(ending.ended);
    }

    /**
     * On the client: its own play goes up by its key and holds nothing back, as no record of it is applied there; a play
     * a record made goes up by the server's id and keeps that record off until the server stops it.
     */
    @Test
    void theClientNamesItsOwnPlayByItsKeyAndAPlayARecordMadeByTheServersId() {
        MontagePlayer client = player(library, new Recorder());
        int key = MontagePlayer.nextPredictionKey();
        int own = client.play(montage, REF, 1f, 0f, true, key);
        int fromRecord = client.play(montage, REF, 1f, 0f, false);
        List<String> sent = new ArrayList<>();
        MontageReplication.StoppedAhead ahead = new MontageReplication.StoppedAhead();
        PlayEndClaims claims = new PlayEndClaims(
                client,
                play -> play == fromRecord ? 42 : 0,
                ahead,
                (m, k, id) -> sent.add(m + ":" + k + ":" + id),
                () -> now);

        claims.claim(own);
        assertEquals(List.of(REF + ":" + key + ":0"), sent);
        assertTrue(ahead.isEmpty(), "nothing to hold back: no record of the client's own play is applied here");

        claims.claim(fromRecord);
        assertEquals(REF + ":0:42", sent.get(1));
        assertFalse(ahead.isEmpty(), "the record of the server's play is held off");
    }
}
