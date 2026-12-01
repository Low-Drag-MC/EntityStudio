package com.lowdragmc.entitystudio.runtime.ability.combo;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboPress;
import com.lowdragmc.entitystudio.core.combo.ComboRules;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.combo.ComboWindows;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.*;
import org.jetbrains.annotations.Nullable;

/**
 * One run of a combo graph (doc 57 §11.4) — the moves an ability plays one after another as presses come in: the first
 * chosen by what started it, each next by {@link ComboRules} from the press, the move playing and where its montage
 * is. The ability does not end between moves; it ends when the last one ends with nothing pressed after it, or
 * something cuts the combo short (a block, a dodge, walking out of a recovery, its own montage stopped by another).
 *
 * <p>What a move does as it starts, beside playing its montage — in this order: the abilities it cancels go, the
 * ability's own graph hears {@code On Combo Move Starting} (and may lock the play's turning,
 * {@link #setTurnForThisMove}), its montage plays with the move's mix and turn, it takes the tags it holds while it
 * plays, its cooldown, its cost and its start effects go on the body, and the graph hears {@code On Combo Move Started}.
 * The first move's start commits the ability itself first — its own Cost and Cooldown, once for the whole combo. As it
 * ends — the next move taking over, the combo ending — it gives back the tags and the graph hears
 * {@code On Combo Move Ended}.
 *
 * <p>A press taken before the playing move's cancel point waits for it ({@code pending}) — the first such press; one
 * after it while it waits does nothing, as the first press of a queued combo wins.
 *
 * <p>A player's combo, on both sides (doc 57 §11.5). The owner's client decides a press from its own playhead and goes
 * on — the next move predicted under a key of its own — telling the server as it is pressed
 * ({@link AbilitySystemComponent#sendComboPress}): which input, made in which play (the key that play began under), at
 * which point of it, along which link, under which key. A press that waits for the cancel point is told at once too,
 * and the client tells the server again as the move begins ({@link AbilitySystemComponent#sendComboWentOn}).
 *
 * <p>The server takes the client's presses in the order made ({@link #clientPress}) and decides each again as the
 * client says it was made — the same rules, at the point the client says, the requirements and cooldowns by what the
 * server's body holds — and goes on only along the link the client took. It waits while the client's point is ahead of
 * its own play ({@link AbilitySystemSettings#interruptWindowSlackSeconds} counting), up to
 * {@link #CLIENT_PRESS_PATIENCE_SECONDS}, and refuses a press its own play has gone past the window of. It goes on
 * under the client's key (acknowledged as it does): at once for a press the client went on with at once, else at its
 * own cancel point or as the client tells it the move began, whichever is first. Anything else the client sends finds
 * it caught up with every press before it ({@link #catchUp}): the client went past them.
 *
 * <p>A refusal ({@link AbilitySystemComponent#rejectComboPress}) is told to the client's run itself ({@link #refused}),
 * not only to what is filed under the key: a press still waiting is let go; one the client went on with ends the
 * combo — the server is still in a move before it, and refuses every press made after it.
 *
 * <p>Ours: Unreal's Gameplay Ability System has no combo system (doc 33 §34); the press is one more message beside its
 * own ones, as the press that waits for a window is ({@code server_wait_to_activate}).
 */
public final class ComboRun implements AbilityTask {

    public static final String INSTANCE_NAME = "Combo";
    /**
     * How long the server holds a client's press made at a point its own play has not reached yet, counted from when the
     * press is the next to answer — past the lead any press can have.
     */
    public static final float CLIENT_PRESS_PATIENCE_SECONDS = 1f;
    /** At most this many presses of the owner's are held at once; one more is refused. */
    public static final int MAX_CLIENT_PRESSES_HELD = 8;

    private final AbilityActivation run;
    private final ComboGraph graph;
    /** The input that started it, or null when it was started at a move by name. */
    @Nullable
    private final ComboPress startedBy;

    @Nullable
    private final String startAt;
    /** Whether it commits the ability as it starts — not when the ability's own code already has ({@link #startedBy}). */
    private final boolean commits;

    @Nullable
    private ComboMove move;

    @Nullable
    private MontageInstance play;
    /**
     * The last move's play while the next one is being started — still the body's until the next one plays, so a run
     * ended in between (the ability's code ending it as it hears the move start) stops it ({@link #stopOwnMontage}).
     */
    @Nullable
    private MontageInstance leavingPlay;

    @Nullable
    private MontagePlayer player;

    @Nullable
    private MontageListener listener;
    /** The key the playing move began under — the run's activation key for the first; none for one nobody predicts. */
    private PredictionKey moveKey = PredictionKey.NONE;

    @Nullable
    private ComboLink pending;
    /** The key the waiting move is to start under — the client's, on both sides; none for one nobody predicts. */
    private PredictionKey pendingKey = PredictionKey.NONE;
    /** The release of the waiting move's key, made while it waited — see {@link #press}. */
    @Nullable
    private ComboPress waitingMovesRelease;
    /** On the client: the keys of the moves it went on to under its own — a refusal of any ends the combo. */
    private final List<Integer> wentOnUnder = new ArrayList<>(0);
    /** On the server: the owner's presses not yet gone on with or refused, in the order made. */
    private final ArrayDeque<ClientPress> clientPresses = new ArrayDeque<>(0);
    /** How long the first of {@link #clientPresses} has waited for its own play to reach the client's point. */
    private float headWaited;
    /**
     * On the server, the playing move's montage played out with nothing to go on to while a press of the client's may
     * still be on its way: the combo goes on at the end of the play for {@link #graceLeft} more.
     */
    private boolean playedOut;

    private float playedOutAt;
    private float graceLeft;

    /** A press the owner's client went on with, as the server holds it until its own play can answer it. */
    private record ClientPress(PredictionKey key, ComboPress input, PredictionKey from, UUID link, float position) {}

    /** The playing move's held tags, as taken — given back exactly, however the move ends. */
    private final List<GameplayTag> held = new ArrayList<>(0);
    /** The playing move's committed tags, as taken — given back at its cancel point, or as it ends before. */
    private final List<GameplayTag> committed = new ArrayList<>(0);

    @Nullable
    private Subscription cancelled;

    private boolean going;
    /** Set while a move is being started, so the old play's end it causes is not taken for the combo's. */
    private boolean switching;
    /** How many moves have been started — what tells a start that another began from inside it ({@link #startMove}). */
    private int starts;
    /** Set while the ability's code hears a move is starting — the only time {@link #setTurnForThisMove} is heard. */
    private boolean startingMove;
    /** The turn the move starting is played with, set by the ability's code as it starts; null for the move's own. */
    @Nullable
    private RootMotionTurn turnForThisMove;

    private ComboRun(
            AbilityActivation run,
            ComboGraph graph,
            @Nullable ComboPress startedBy,
            @Nullable String startAt,
            boolean commits) {
        this.run = run;
        this.graph = graph;
        this.startedBy = startedBy;
        this.startAt = startAt;
        this.commits = commits;
    }

    /**
     * A run started by {@code input} — a press, or the release of a charge — at the entry's first link for it that may
     * be taken.
     *
     * @param commits whether it commits the ability — its Cost and Cooldown — as its first move starts: false when the
     *                ability's own code has already made both on activating. Half of it made already is the ability
     *                body's to skip ({@code ComboAbilityBody}), which this commit then does not make again
     */
    public static ComboRun startedBy(AbilityActivation run, ComboGraph graph, ComboPress input, boolean commits) {
        return new ComboRun(run, graph, input, null, commits);
    }

    /**
     * A run started at the move named {@code move} — an AI's choice, as its brain picks the move rather than a key.
     *
     * @param commits as for {@link #startedBy}
     */
    public static ComboRun startedAt(AbilityActivation run, ComboGraph graph, String move, boolean commits) {
        return new ComboRun(run, graph, null, move, commits);
    }

    @Override
    public String instanceName() {
        return INSTANCE_NAME;
    }

    @Override
    public String debugString() {
        return "Combo: "
                + (move == null ? "-" : move.name() + " @ " + String.format(Locale.ROOT, "%.2f", position()))
                + (playedOut ? " (played out)" : "") + (pending == null ? "" : " → " + nameOf(pending.to()));
    }

    @Override
    public void activate() {
        going = true;
        cancelled = run.onGameplayAbilityCancelled.add(cancel -> stopOwnMontage());
        ComboMove first;
        if (startAt != null) {
            first = graph.moveNamed(startAt);
            if (first == null) {
                WarnOnce.warn(
                        "combo-no-move-" + run.spec().def().id() + "-" + startAt,
                        "the combo of '{}' was asked to start at '{}', which its graph has no move called",
                        run.spec().def().id(),
                        startAt);
            } else if (!startable(first)) {
                first = null;
            }
        } else {
            ComboRules.Decision entry = decide(startedBy);
            first = entry.goesOn() ? graph.move(entry.link().to()) : null;
        }
        if (first == null) {
            end(true, false);
            return;
        }
        // the ability's own Cost and Cooldown, paid once for the whole combo as it starts, as an ability's
        // graph commits on activating: in the activation's own window already, on either side. A commit that
        // cannot go through cancels it, as Commit Ability's false ends an ability
        if (commits && !run.commitAbility()) {
            end(true, false);
            return;
        }
        if (!going) {
            return; // what heard the commit ended it
        }
        startMove(first, run.activationKey(), false);
    }

    // ---- what it is doing ----

    /** Whether it is still going — a move playing, the ability not ended. */
    public boolean isGoing() {
        return going;
    }

    /** The move playing, or null. */
    @Nullable
    public ComboMove move() {
        return move;
    }

    /** The move a press is waiting at the cancel point to go on to, or null. */
    @Nullable
    public ComboMove pendingMove() {
        return pending == null ? null : graph.move(pending.to());
    }

    /** Where the playing move's montage is, seconds — where it ended, once played out; 0 with none. */
    public float position() {
        return playedOut ? playedOutAt : play == null ? 0f : play.position();
    }

    /** The playing move's montage play — its prediction key the one both sides filed it under — or null. */
    @Nullable
    public MontageInstance play() {
        return play;
    }

    /** The key the playing move began under — what the owner's presses made in it name it by. */
    public PredictionKey moveKey() {
        return moveKey;
    }

    /** How many presses of the owner's the server holds, not yet gone on with or refused. */
    public int clientPressesHeld() {
        return clientPresses.size();
    }

    public ComboGraph graph() {
        return graph;
    }

    /**
     * The turn the move starting is played with — its own ({@link ComboMove#turn}) unless the ability's code says
     * otherwise as it hears the move start ({@code On Combo Move Starting}): an aimed move locks its turning for its play,
     * as Play Montage And Wait's {@code Turn During Root Motion} pin let it. Heard only then.
     *
     * @return whether it was heard
     */
    public boolean setTurnForThisMove(RootMotionTurn turn) {
        if (!startingMove || turn == null) {
            return false;
        }
        turnForThisMove = turn;
        return true;
    }

    // ---- what it is told ----

    /**
     * What an input did — an input tag going down or up, or a gameplay event sent as a press — taken by the run going
     * rather than starting the ability again: goes on now, waits for the cancel point, or does nothing
     * ({@link ComboRules}). Only on the side that picks the next move: not the server's run of a player's combo, which
     * goes on by its client's word alone ({@link #clientPress}), nor a client's copy of one the server starts.
     *
     * @return whether it went on, or will at the cancel point
     */
    public boolean press(ComboPress input) {
        if (!going || move == null || !decidesHere()) {
            return false;
        }
        if (pending != null) {
            // the waiting move's own key let go before it starts: the move would never hear it come up (a charge
            // looping until pressed again), so it is kept for that move and told as it starts (goUnder)
            if (input.timing() == ComboTiming.RELEASE && input.input().equals(pending.input())) {
                waitingMovesRelease = input;
            }
            return false;
        }
        ComboRules.Decision decision = decide(input);
        if (!decision.goesOn()) {
            return false;
        }
        ComboLink link = decision.link();
        // the owner's client: the next move under a key of its own, the server told at once (see the class note)
        PredictionKey key = PredictionKey.NONE;
        if (tellsServer()) {
            AbilitySystemComponent system = run.system();
            try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, true)) {
                key = system.scopedPredictionKey();
            }
            system.sendComboPress(run.spec().handle(), run.activationKey(), key, moveKey, input, link.id(), position());
        }
        if (decision.kind() == ComboRules.Kind.NOW) {
            goUnder(link, key);
        } else {
            waitAtCancelPoint(link, key);
        }
        return true;
    }

    /**
     * {@code link} waits for the playing move's cancel point, to go on under {@code key} — set as the play's own branching
     * point ({@link MontageInstance#stopAt}), so it goes on as the playhead reaches it ({@link #atCancelPoint}).
     */
    private void waitAtCancelPoint(ComboLink link, PredictionKey key) {
        pending = link;
        pendingKey = key;
        pendingWentOn = false;
        waitingMovesRelease = null;
        armCancelPoint();
    }

    /** The playing move's cancel point set as its play's own branching point ({@link MontageInstance#stopAt}). */
    private void armCancelPoint() {
        MontageInstance armed = play;
        float at = cancelPoint();
        if (armed != null && move != null && at > 0f) {
            armed.stopAt(at, () -> {
                if (play == armed) {
                    atCancelPoint();
                }
            });
        }
    }

    /**
     * The playing move's cancel point, reached — from inside the advance of its montage that reaches it (the play's
     * branching point), or on the tick after for one passed without it. First its committed tags go, and what waited
     * for them goes first — a dodge waiting out a skill, an aimed move waiting out anything — as it did when each move
     * was an ability; then what waits for a window this same point opens (doc 57 §4.4) — a dodge pressed to take the
     * waiting move back, let in by the recovery from here on. Either may end this run. Then the waiting move goes on.
     *
     * <p>In the advance, not on the tick: before the rest of the step, so the windows ending here end cut by the next
     * move's play rather than reached — the swing's Input Lock Window among them, whose end reached has the mover end
     * the move on a held key (Move Ends It After) on its own tick, which comes before this component's. On the tick, a
     * press queued with a movement key held was thrown away with the move it waited behind, and a dodge let in at the
     * same point lost to the move, which went on first.
     */
    private void atCancelPoint() {
        if (!going || move == null) {
            return;
        }
        letGoOfCommitted();
        if (!going || pending == null) {
            return;
        }
        run.system().letWaitingStartsIn();
        if (going && pending != null) {
            goOnFromWaiting();
        }
    }

    /** Gives back the playing move's committed tags, if it still holds them. */
    private void letGoOfCommitted() {
        if (committed.isEmpty()) {
            return;
        }
        List<GameplayTag> giving = List.copyOf(committed);
        committed.clear();
        AbilitySystemComponent system = run.system();
        for (GameplayTag tag : giving) {
            system.removeLooseTag(tag);
        }
    }

    /**
     * Whether this run is the owner's client's prediction of one the server runs too — whose presses the server is told
     * of, and may refuse.
     */
    private boolean tellsServer() {
        return !run.system().isAuthority()
                && run.spec().def().settings().net().executionPolicy() == NetExecutionPolicy.LOCAL_PREDICTED;
    }

    /** Whether this side picks the next move — where a trigger may start the combo. */
    private boolean decidesHere() {
        return run.system().hasNetworkAuthorityToActivateTriggeredAbility(run.spec());
    }

    /** Whether this run is the server's of one a player's client predicts — which goes on as that client says. */
    private boolean hearsClient() {
        AbilitySystemComponent system = run.system();
        return system.isAuthority()
                && !system.isLocallyControlled()
                && run.spec().def().settings().net().executionPolicy() == NetExecutionPolicy.LOCAL_PREDICTED;
    }

    /**
     * Goes on to the move named {@code name} now — an AI's choice made while the combo goes, as {@link #startedAt} is
     * one made before. Not if the move is on cooldown or the body cannot pay for it, nor in a player's predicted combo,
     * on either side: the other
     * side would never hear of it.
     *
     * @return whether it went on
     */
    public boolean goTo(String name) {
        ComboMove next = going && !tellsServer() && !hearsClient() ? graph.moveNamed(name) : null;
        if (next == null || !startable(next)) {
            return false;
        }
        pending = null;
        pendingKey = PredictionKey.NONE;
        waitingMovesRelease = null;
        startMove(next, PredictionKey.NONE, false);
        return true;
    }

    @Override
    public boolean isTickingTask() {
        return true;
    }

    /**
     * The owner's presses the server can answer now are; the waiting press goes on at the cancel point; a play that
     * played out on the server ends the combo once no press of the client's can still be on its way.
     */
    @Override
    public void tickTask(float deltaSeconds) {
        answerClientPresses(deltaSeconds, false);
        goOnWhileHeld();
        if (going && move != null && (pending != null || !committed.isEmpty()) && position() >= cancelPoint()) {
            atCancelPoint(); // passed without its branching point: set after the playhead was there (see atCancelPoint)
        }
        if (going && playedOut && pending == null) {
            graceLeft -= deltaSeconds;
            if (graceLeft <= 0f) {
                end(false, false);
            }
        }
    }

    /** The waiting press goes on — on the owner's client, the server told the move began (see the class note). */
    private void goOnFromWaiting() {
        ComboLink link = pending;
        PredictionKey key = pendingKey;
        if (link == null) {
            return;
        }
        if (tellsServer() && key.isValidKey()) {
            run.system().sendComboWentOn(run.spec().handle(), run.activationKey(), key);
        }
        goUnder(link, key);
    }

    // ---- the owner's presses, on the server ----

    /**
     * A press the owner's client went on with — on the server, held until its own play can answer it, then gone on with
     * under the client's key or refused (see the class note). In the order made: one the server cannot answer yet holds
     * those after it.
     *
     * @param input    what the input did — the release's hold as the client measured it, which the server takes as said
     * @param from     the key the play it was made in began under
     * @param position where that play was as it was made, seconds
     */
    public void clientPress(PredictionKey key, ComboPress input, PredictionKey from, UUID link, float position) {
        if (clientPresses.size() >= MAX_CLIENT_PRESSES_HELD || !Float.isFinite(position)) {
            run.system().rejectComboPress(run.spec().handle(), run.activationKey(), key);
            return;
        }
        clientPresses.addLast(new ClientPress(key, input, from, link, position));
        answerClientPresses(0f, false);
    }

    /**
     * The owner's client began the move it waited to go on to under {@code key} — on the server, which begins it now
     * if its own play is further from the cancel point than a client's lead can be
     * ({@link AbilitySystemSettings#interruptWindowSlackSeconds}). Nearer, not at once but at its own cancel point, a
     * moment away, or as soon as anything else of the client's is heard, which is about that move ({@link #catchUp}),
     * whichever comes first: the client goes on exactly at the cancel point and its word arrives before this side's
     * update reaches it, so going on at once cut every move short by a tick here.
     */
    public void clientWentOn(PredictionKey key) {
        catchUp();
        if (going && pending != null && pendingKey.equals(key)) {
            float slack = Math.max(0f, AbilitySystemSettings.interruptWindowSlackSeconds);
            if (move == null || position() < cancelPoint() - slack) {
                goUnder(pending, key);
            } else {
                pendingWentOn = true;
            }
            answerClientPresses(0f, false);
        }
    }

    /** On the server: the client went on with the move waiting for this side's cancel point — see {@link #clientWentOn}. */
    private boolean pendingWentOn;

    /**
     * Caught up with the owner's presses — on the server, as the client is heard sending anything else: it sent it
     * after them, so its play is past the point each was made at, and none waits for this side's own to get there —
     * up to {@link #CLIENT_PRESS_PATIENCE_SECONDS} ahead, as long as one would have been held. The client's word is
     * trusted that far, as a held start is let in by any message under its key
     * ({@code AbilitySystemComponent.startIfHeld}). And a move the client said it went on with goes on now, if this
     * side still waits for its cancel point.
     */
    public void catchUp() {
        if (pendingWentOn && going && pending != null) {
            goUnder(pending, pendingKey);
        }
        answerClientPresses(0f, true);
    }

    /**
     * @param waited  how long the first press has waited since this was last asked
     * @param caughtUp whether the client is known to be past the point every press was made at ({@link #catchUp})
     */
    private void answerClientPresses(float waited, boolean caughtUp) {
        float count = waited;
        while (!clientPresses.isEmpty()) {
            if (!going) {
                refuseClientPresses();
                return;
            }
            ClientPress press = clientPresses.peekFirst();
            ClientAnswer answer = answer(press, caughtUp);
            if (answer == ClientAnswer.BEHIND) {
                return;
            }
            if (answer == ClientAnswer.LATER) {
                headWaited += count;
                if (headWaited < CLIENT_PRESS_PATIENCE_SECONDS) {
                    return;
                }
                answer = ClientAnswer.NO;
            }
            clientPresses.pollFirst();
            headWaited = 0f;
            count = 0f;
            if (answer == ClientAnswer.NO) {
                run.system().rejectComboPress(run.spec().handle(), run.activationKey(), press.key());
                continue;
            }
            ComboLink link = graph.link(press.link());
            float cancel = cancelPoint();
            boolean atOnce = playedOut || link.immediate() || press.position() >= cancel;
            if (!atOnce && position() >= cancel) {
                // this side's own play past the point the press waits for: what waits for a window there goes first,
                // as on the tick — the client's own dodge, held here, which may cancel this run
                run.system().letWaitingStartsIn();
                if (!going) {
                    run.system().rejectComboPress(run.spec().handle(), run.activationKey(), press.key());
                    refuseClientPresses();
                    return;
                }
            }
            if (atOnce || position() >= cancel) {
                // the client went on with it at once — or this side's own play is past the point it waits for
                goUnder(link, press.key());
            } else {
                waitAtCancelPoint(link, press.key());
            }
        }
    }

    private enum ClientAnswer {
        GO,
        /** Its own play still to go on to the move the press was made in, which it will. */
        BEHIND,
        /** Made at a point its own play has not reached yet. */
        LATER,
        NO
    }

    /** What the server makes of a press of the owner's: go on with it, not yet, or never. */
    private ClientAnswer answer(ClientPress press, boolean caughtUp) {
        if (pending != null && press.from().equals(pendingKey)) {
            return ClientAnswer.BEHIND;
        }
        ComboMove at = move;
        ComboLink link = graph.link(press.link());
        if (at == null || link == null || !press.from().equals(moveKey)) {
            // made in a play this side never went on to — one it refused — or naming nothing
            return ClientAnswer.NO;
        }
        float slack = Math.max(0f, AbilitySystemSettings.interruptWindowSlackSeconds);
        float here = position();
        float there = press.position();
        if (there > here + slack) {
            if (!caughtUp) {
                return ClientAnswer.LATER;
            }
            if (there > here + slack + CLIENT_PRESS_PATIENCE_SECONDS) {
                // further ahead than it would ever have been held for — caught up, it is not gone on with early either
                return ClientAnswer.NO;
            }
        }
        // the same rules at the client's point, by what this side holds: they must take the link the client took
        ComboWindows windows = windowsOf(play);
        ComboRules.Decision decision = ComboRules.decide(graph, at, there, windows, press.input(), this::takeable, 0f);
        if (!decision.goesOn() || !decision.link().id().equals(link.id())) {
            return ClientAnswer.NO;
        }
        if (link.isEntry() || link.window().isEmpty()) {
            return ClientAnswer.GO;
        }
        // the window the press was made in — a montage may open one name twice: this side's own play not past it
        for (ComboWindows.Window window : windows.windows()) {
            if (window.name().equals(link.window()) && window.contains(there, 0f)) {
                return here <= window.end() + slack ? ClientAnswer.GO : ClientAnswer.NO;
            }
        }
        return ClientAnswer.NO;
    }

    /** Every press of the owner's still held, refused — the combo is over. */
    private void refuseClientPresses() {
        AbilitySystemComponent system = run.system();
        while (!clientPresses.isEmpty()) {
            system.rejectComboPress(
                    run.spec().handle(),
                    run.activationKey(),
                    clientPresses.pollFirst().key());
        }
        headWaited = 0f;
    }

    /**
     * The server refused the press under {@code key} — on the owner's client: one still waiting for the cancel point is
     * let go; one it went on with ends the combo, cut short (see the class note).
     */
    public void refused(int key) {
        if (!going || key <= 0) {
            return;
        }
        if (pending != null && pendingKey.current() == key) {
            pending = null;
            pendingKey = PredictionKey.NONE;
            pendingWentOn = false;
            waitingMovesRelease = null;
            return;
        }
        if (wentOnUnder.contains(key)) {
            end(true, true);
        }
    }

    // ---- moves ----

    private ComboRules.Decision decide(@Nullable ComboPress input) {
        if (input == null) {
            return ComboRules.Decision.NONE;
        }
        return ComboRules.decide(graph, move, position(), windowsOf(play), input, this::takeable, 0f);
    }

    /**
     * The playing move's hold links, asked of what the body's inputs hold now — on the side that decides (the owner's
     * client for a player's combo, the server for one nobody predicts), each tick while nothing waits: a link whose
     * window has opened with its input still down goes on as a press of it would. Only the tags its grant answers to,
     * as a press or a release of them reaches it. Nothing to ask for a move with no hold link.
     */
    private void goOnWhileHeld() {
        if (!going || move == null || pending != null || !hasHoldLink(move) || !decidesHere()) {
            return;
        }
        // blocked input moves nothing on, a hold as little as a press or a release
        if (run.system().hasTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED)) {
            return;
        }
        List<GameplayTag> heldInputs = run.system().heldInputTags();
        GameplayTagContainer answers = run.spec().dynamicSpecSourceTags();
        for (int i = 0; i < heldInputs.size(); i++) {
            GameplayTag held = heldInputs.get(i);
            if (answers.hasTagExact(held) && press(ComboPress.held(held))) {
                return;
            }
        }
    }

    /** The move {@link #holdLinksOf} was last asked of — asked every tick, the answer changes only with the move. */
    @Nullable
    private ComboMove holdLinksAskedOf;

    private boolean holdLinksOf;

    private boolean hasHoldLink(ComboMove from) {
        if (from != holdLinksAskedOf) {
            holdLinksAskedOf = from;
            holdLinksOf = false;
            for (ComboLink link : graph.linksFrom(from.id())) {
                if (link.timing() == ComboTiming.HOLD) {
                    holdLinksOf = true;
                    break;
                }
            }
        }
        return holdLinksOf;
    }

    private static ComboWindows windowsOf(@Nullable MontageInstance play) {
        Montage montage = play == null ? null : play.montage();
        return montage == null ? ComboWindows.NONE : ComboWindows.of(montage);
    }

    /**
     * The playing move's cancel point, montage seconds — the marker on its montage it picks, or its end
     * ({@link ComboWindows#cancelPoint(String)}).
     */
    private float cancelPoint() {
        return windowsOf(play).cancelPoint(move == null ? "" : move.cancelPointName());
    }

    private boolean takeable(ComboLink link) {
        return takeable(run.system(), run.spec(), graph, link);
    }

    private boolean startable(ComboMove move) {
        return startable(run.system(), run.spec(), move);
    }

    /**
     * Whether a link of {@code grant}'s combo may be taken on {@code system}'s body: what it holds meets its
     * requirements, and its move may start ({@link #startable}).
     */
    public static boolean takeable(AbilitySystemComponent system, AbilitySpec grant, ComboGraph graph, ComboLink link) {
        ComboMove to = graph.move(link.to());
        return to != null && link.requirements().met(system.ownedTags()) && startable(system, grant, to);
    }

    /** Whether {@code move} of {@code grant}'s combo may start on {@code system}'s body: off cooldown, its cost affordable. */
    public static boolean startable(AbilitySystemComponent system, AbilitySpec grant, ComboMove move) {
        return !onCooldown(system, move) && canPay(system, grant, move);
    }

    /**
     * Whether {@code system}'s body could pay the move's cost, checked as an ability's Cost is — always while the cheats
     * ignore costs, and then it pays nothing (as its cooldown puts none on then).
     */
    public static boolean canPay(AbilitySystemComponent system, AbilitySpec grant, ComboMove move) {
        return AbilitySystemCheats.ignoreCosts || system.canPayCost(grant, move.cost());
    }

    /**
     * Whether {@code system}'s body holds a tag the move cools down by — one its cooldown effect grants, or one of its
     * own {@code cooldownTags}, as an ability's Check Cooldown asks — never while the cheats ignore cooldowns.
     */
    public static boolean onCooldown(AbilitySystemComponent system, ComboMove move) {
        String ref = move.cooldownEffectRef();
        if (ref.isEmpty() || AbilitySystemCheats.ignoreCooldowns) {
            return false;
        }
        GameplayTagContainer cooling = AbilitySystemComponent.cooldownTagsOf(
                GameplayAssets.get(ESAssetKinds.EFFECT, system, ref), move.cooldownTags());
        return cooling != null && !cooling.isEmpty() && system.hasAny(cooling);
    }

    /** Goes on along {@code link}, the move begun under {@code key} — see {@link #startMove}. */
    private void goUnder(ComboLink link, PredictionKey key) {
        ComboMove next = graph.move(link.to());
        ComboPress letGo = waitingMovesRelease;
        pending = null;
        pendingKey = PredictionKey.NONE;
        pendingWentOn = false;
        waitingMovesRelease = null;
        if (next == null) {
            return;
        }
        if (key.isValidKey() && !run.system().isAuthority()) {
            wentOnUnder.add(key.current());
        }
        startMove(next, key, key.isValidKey());
        // its key let go while it waited and not pressed again since: the release is the started move's, told as any
        // release is — on a player's client, sent to the server with the rest (press), which the server re-decides as
        // made; the held state read is the deciding side's own
        if (letGo != null && going && move == next && !run.system().isInputTagHeld(letGo.input())) {
            press(letGo);
        }
    }

    /**
     * Starts {@code next}, begun under {@code key}. With {@code window}, what is filed under a key — its montage, its
     * effects — is done in that key's window: on the client in it again ({@link ScopedPredictionWindow#reinstall}), so
     * it is taken back if the key is refused; on the server in the client's, acknowledged as it closes. The ability's
     * own code hears of the moves outside it: a key that code makes is not one dependent on the move's, whose
     * acknowledgement would catch the move's up before the server has answered it.
     *
     * <p>Every step may end this run or start another move from inside it — the ability's code hearing the last move
     * end (an End Ability, a Try Activate Combo At), what the move cancels, what its effects set off — so the run is
     * asked after each whether it is still this start's to go on with ({@link #starts}).
     */
    private void startMove(ComboMove next, PredictionKey key, boolean window) {
        AbilitySystemComponent system = run.system();
        int start = ++starts;
        ComboMove previous = move;
        if (play != null) {
            leavingPlay = play;
        }
        // a move cut before its cancel point hands its committed tags over: given back only once the next one holds its
        // own (begin), so nothing waiting for them sees a gap between the two and cuts the next on its first frame
        List<GameplayTag> handedOver = List.copyOf(committed);
        committed.clear();
        try {
            if (previous != null) {
                // let go before anything else is told: what hears it may end the run, which must not end this
                // move again
                move = null;
                play = null;
                playedOut = false;
                unlisten();
                letGoOf(previous, false);
                if (!stillStarting(start)) {
                    return;
                }
            }
            if (!next.cancelAbilitiesWithTag().isEmpty()) {
                system.cancelAbilities(next.cancelAbilitiesWithTag(), null, run);
                if (!stillStarting(start)) {
                    return; // what it cancelled took this run with it
                }
            }
            // the ability's code, before the montage plays: what it decides the play is played with — an aim, which
            // locks the turning of the play it finds something for (setTurnForThisMove)
            turnForThisMove = null;
            startingMove = true;
            try {
                run.comboMoveStarting(next.name(), previous == null ? "" : previous.name());
            } finally {
                startingMove = false;
            }
            if (!stillStarting(start)) {
                return;
            }
            boolean begun;
            try (ScopedPredictionWindow ignored = !window
                    ? null
                    : system.isAuthority()
                            ? ScopedPredictionWindow.server(system, key)
                            : ScopedPredictionWindow.reinstall(system, key)) {
                begun = begin(next, key, start);
            }
            if (begun && stillStarting(start)) {
                run.comboMoveStarted(next.name(), previous == null ? "" : previous.name());
            }
        } finally {
            leavingPlay = null;
            for (GameplayTag tag : handedOver) {
                system.removeLooseTag(tag);
            }
        }
    }

    /**
     * What is filed under the move's key: its montage plays, its tags are taken, its cooldown, cost and start effects go
     * on.
     *
     * @return whether it began and this start is still the run's to go on with
     */
    private boolean begin(ComboMove next, PredictionKey key, int start) {
        AbilitySystemComponent system = run.system();
        unlisten();
        switching = true;
        MontagePlays.Played played;
        try {
            RootMotionTurn turn = turnForThisMove != null ? turnForThisMove : next.turn();
            played = system.playMontage(
                    run,
                    MontagePlays.blueprintOf(system.owner()),
                    next.montage(),
                    AbilitySystemCheats.scaleRate(next.playRate()),
                    null,
                    0f,
                    true,
                    0,
                    new RootMotionMix(next.mixMode(), turn),
                    "Combo");
        } finally {
            switching = false;
        }
        MontagePlayer on = played.player();
        MontageInstance instance = on == null || !played.played() ? null : on.instance(played.instanceId());
        if (instance == null) {
            WarnOnce.warn(
                    "combo-no-montage-" + run.spec().def().id() + "-" + next.name(),
                    "the combo of '{}' could not play the montage '{}' of its move '{}'; the combo ends",
                    run.spec().def().id(),
                    next.montage(),
                    next.name());
            end(true, false);
            return false;
        }
        leavingPlay = null; // the new play has taken the body's slot from it
        move = next;
        play = instance;
        player = on;
        moveKey = key;
        playedOut = false;
        listen(instance.instanceId());
        // the tags first: what the effects set off may end the run, which then gives back exactly what is held
        for (GameplayTag tag : next.ownedTags()) {
            system.addLooseTag(tag);
            held.add(tag);
        }
        // its committed part held from this very instant, and let go of at its cancel point — see atCancelPoint
        if (cancelPoint() > 0f) {
            for (GameplayTag tag : next.committedTags()) {
                system.addLooseTag(tag);
                committed.add(tag);
            }
        }
        armCancelPoint();
        // none while the cheats ignore cooldowns, as an ability's commit puts none on then
        // (AbilitySystemComponent.commitAbilityCooldown)
        EffectDef cooldown = AbilitySystemCheats.ignoreCooldowns ? null : effect(next.cooldownEffectRef());
        if (cooldown != null) {
            run.applyGameplayEffectToOwner(
                    cooldown,
                    run.level(),
                    1,
                    spec -> AbilitySystemComponent.fillCooldown(spec, next.cooldownSeconds(), next.cooldownTags()));
            if (!stillStarting(start)) {
                return false;
            }
        }
        // its cost after its cooldown, as a commit applies them; checked as the link to it was taken (takeable), not
        // asked again here; none while the cheats ignore costs
        EffectEntry cost = next.cost();
        EffectDef costEffect = AbilitySystemCheats.ignoreCosts ? null : effect(cost.effect());
        if (costEffect != null) {
            run.applyGameplayEffectToOwner(costEffect, run.level(), 1, cost::giveTo);
            if (!stillStarting(start)) {
                return false;
            }
        }
        for (EffectEntry entry : next.startEffects()) {
            EffectDef effect = effect(entry.effect());
            if (effect != null) {
                run.applyGameplayEffectToOwner(effect, run.level(), 1, entry::giveTo);
                if (!stillStarting(start)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether the run still goes and no other move has been started since start {@code start} began. */
    private boolean stillStarting(int start) {
        return going && starts == start;
    }

    /** Gives back what the move holds — its committed tags, if it still does — and tells the ability's graph it ended. */
    private void letGoOf(ComboMove ending, boolean interrupted) {
        for (GameplayTag tag : held) {
            run.system().removeLooseTag(tag);
        }
        held.clear();
        letGoOfCommitted();
        run.comboMoveEnded(ending.name(), interrupted);
    }

    @Nullable
    private EffectDef effect(@Nullable String ref) {
        return ref == null || ref.isEmpty() ? null : GameplayAssets.get(ESAssetKinds.EFFECT, run.system(), ref);
    }

    @Nullable
    private String nameOf(UUID id) {
        ComboMove found = graph.move(id);
        return found == null ? null : found.name();
    }

    // ---- its montage ----

    private void listen(int id) {
        MontagePlayer on = player;
        if (on == null) {
            return;
        }
        listener = new MontageListener() {
            /**
             * Cut short by another play, the combo is over at once — not when the blend out ends: its playhead goes on
             * through the blend out, and a press or a waiting move taken then would play over what cut it (as Play
             * Montage And Wait ends its task on the cut, Unreal's aggressive end).
             */
            @Override
            public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                if (instance.instanceId() != id || !interrupted || play != instance) {
                    return;
                }
                // as Play Montage And Wait lets an ability go as the one animating once its play is cut
                if (run.currentMontagePlay() == play) {
                    run.system().clearAnimatingAbility(run);
                }
                if (!switching) {
                    playEnded(true);
                }
            }

            @Override
            public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
                if (instanceId == id && !switching) {
                    playEnded(interrupted);
                }
            }

            /** A Montage Notify of the move's play: the ability's own code hears it — Play Montage And Wait's On Notify Begin. */
            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                ComboMove playing = move;
                if (instanceId == id && going && playing != null) {
                    run.comboMoveNotify(playing.name(), notifyName);
                }
            }
        };
        on.addListener(listener);
    }

    private void unlisten() {
        if (listener != null && player != null) {
            player.removeListener(listener);
        }
        listener = null;
    }

    /**
     * The playing move's montage ended: played out, its cancel point is reached if it was not — what the move holds let
     * go of, the press waiting goes on — or the combo is over — on the server of a player's combo, a moment later
     * ({@link #playedOut}): the client's play is ahead, and a press it made just before its own ended may still be on
     * its way. Cut short by something else, the combo is over — the move told it was cut short.
     */
    private void playEnded(boolean interrupted) {
        if (!going) {
            return;
        }
        // played out without crossing its cancel point (blended out before the end, or its sections ran out sooner):
        // it is reached here, in its order — what it holds let go of, what waits for a window first, then the press
        // waiting
        if (!interrupted && pending != null) {
            atCancelPoint();
            return;
        }
        if (!interrupted) {
            letGoOfCommitted();
        }
        float slack = AbilitySystemSettings.interruptWindowSlackSeconds;
        if (!interrupted && slack > 0f && hearsClient()) {
            playedOutAt = play == null ? 0f : play.position();
            playedOut = true;
            graceLeft = slack;
            unlisten();
            answerClientPresses(0f, false);
            return;
        }
        end(false, interrupted);
    }

    /**
     * The combo is over with a press still to answer: on the server, the owner's presses held and the one waiting refused,
     * so the client takes back what it predicted under them.
     */
    private void refuseWhatWaits() {
        AbilitySystemComponent system = run.system();
        if (!system.isAuthority()) {
            return;
        }
        if (pending != null && pendingKey.isValidKey()) {
            system.rejectComboPress(run.spec().handle(), run.activationKey(), pendingKey);
        }
        refuseClientPresses();
    }

    /**
     * Stops its own montage while it is still the body's — as the ability is cancelled, or ended by something else: Play
     * Montage And Wait's stop as its ability ends ({@code bStopWhenAbilityEnds}), so its blows do not play on with no
     * ability — the last move's, while the next one is being started.
     */
    private void stopOwnMontage() {
        AbilitySystemComponent system = run.system();
        MontageInstance mine = play != null ? play : leavingPlay;
        if (mine != null
                && system.getAnimatingAbility() == run
                && mine.assetRef().equals(system.getCurrentMontage())) {
            unlisten();
            system.currentMontageStop();
        }
    }

    /** What waits, given up on as the combo ends — refused on the server — and what tracked it forgotten. */
    private void forgetWhatWaits() {
        refuseWhatWaits();
        pending = null;
        pendingKey = PredictionKey.NONE;
        pendingWentOn = false;
        waitingMovesRelease = null;
        wentOnUnder.clear();
        playedOut = false;
    }

    /**
     * The combo is over: what the move held given back, and the ability ended — cancelled when it never began.
     *
     * @param interrupted whether the move was cut short by another play, rather than playing out
     */
    private void end(boolean cancel, boolean interrupted) {
        if (!going) {
            return;
        }
        going = false;
        forgetWhatWaits();
        unlisten();
        ComboMove ending = move;
        if (ending != null) {
            letGoOf(ending, interrupted);
        }
        if (cancel) {
            run.cancelAbility();
        } else {
            run.endAbility();
        }
    }

    /**
     * The ability is ending under it — cancelled, or ended by something else (walked out of a recovery, its own code's
     * End Ability): its montage stopped while still the body's, what the move held given back and the ability's own
     * code told the move was cut short. From the ability's end, before its own {@code On End}: the move ends, then the
     * ability — and while its code may still run, which it may not once its waits are swept.
     */
    public void abilityEnding() {
        if (!going) {
            unlisten();
            return;
        }
        going = false;
        forgetWhatWaits();
        stopOwnMontage();
        unlisten();
        ComboMove ending = move;
        if (ending != null) {
            letGoOf(ending, true);
        }
    }

    /** Let go of as the run sweeps its waits — whatever {@link #abilityEnding} has not already given back. */
    @Override
    public void cancel() {
        if (cancelled != null) {
            cancelled.close();
            cancelled = null;
        }
        abilityEnding();
    }
}
