package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * What the authority says about its montages, and what a copy does with it (doc 24 §4.5) — GAS's
 * {@code FGameplayAbilityRepAnimMontage} and {@code OnRep_ReplicatedAnimMontage}, for every active
 * instance rather than one.
 *
 * <p>The authority writes a record per instance it can name; a copy applies them against the
 * instances it already has, matched two ways:
 * <ul>
 *   <li>by the authority's instance id, remembered from the record that first played it here;</li>
 *   <li>by prediction key and montage, for a play this copy made itself and sent up with its request — that
 *       record confirms the play rather than starting a second one.</li>
 * </ul>
 * A record for an unknown instance plays it at the authority's position; a stopped record stops;
 * a different section jumps to that section's start; the same section more than
 * {@link #POSITION_ERROR} away is corrected, through the notifies in between when the correction
 * moves forward; and an instance the authority no longer lists is stopped over its own blend-out.
 * A play this copy predicted is not stopped by any of it, confirmed or not — its rejection is an
 * explicit message, not a record or an absence (§4.5: the author's {@code Client RPC}; for an
 * ability, the prediction key's rejection) — see {@link #predictedHere}. And what this copy changed
 * ahead of the authority it asked — a section it jumped to, a link or a rate the ability system's
 * current-montage calls changed — is held against the records written before the authority was
 * asked ({@link MontageInstance#isSectionPredicted}, {@link MontageInstance#isLinkHeld},
 * {@link MontageInstance#isRateHeld}), and so is a play it stopped ahead of the authority it told
 * ({@link StoppedAhead}).
 */
public final class MontageReplication {

    /** {@code MONTAGE_REP_POS_ERR_THRESH}: how far a copy may drift before it is corrected. */
    public static final float POSITION_ERROR = 0.1f;
    /** Positions travel in thousandths of a second. */
    private static final float POSITION_UNIT = 1000f;

    /**
     * Plays a copy stopped ahead of the authority it told — a walk out of a swing, on the client whose keys make the
     * walk ({@code PlayEndClaims}). Every record still listing one was written before the authority heard: applied, it
     * blended the play back in, or played it again once it had blended out. Held until the authority says it stopped,
     * or stops listing it. Named by the authority's instance id where the copy knows it, else by its montage and the
     * key it predicted the play under — the key alone can name another play of the same run ({@link #predictedFor}).
     */
    public static final class StoppedAhead {

        /** How many are held at most: one the authority never lists (a rejected prediction) is not kept for ever. */
        private static final int MOST = 8;

        private record Keyed(int key, String ref) {}

        private final Set<Integer> ids = new HashSet<>();
        private final Set<Keyed> keys = new HashSet<>();

        /**
         * A play stopped here: its authority id, 0 for not known yet; its prediction key, 0 for none; and its montage.
         */
        public void add(int authorityId, int predictionKey, String ref) {
            if (ids.size() + keys.size() >= MOST) {
                ids.clear();
                keys.clear();
            }
            if (authorityId != 0) {
                ids.add(authorityId);
            } else if (predictionKey != 0) {
                keys.add(new Keyed(predictionKey, ref));
            }
        }

        public boolean isEmpty() {
            return ids.isEmpty() && keys.isEmpty();
        }

        public void clear() {
            ids.clear();
            keys.clear();
        }

        /** Whether {@code record} names one held; a record naming one by its key pins it to the record's id. */
        private boolean holds(Record record) {
            if (ids.contains(record.instanceId())) {
                return true;
            }
            if (record.predictionKey() != 0 && keys.remove(new Keyed(record.predictionKey(), record.ref()))) {
                ids.add(record.instanceId());
                return true;
            }
            return false;
        }
    }

    /**
     * {@link #apply(List, MontagePlayer, Function, Map, Consumer, boolean, StoppedAhead)} with nothing stopped ahead.
     */
    public static void apply(
            List<Record> records,
            MontagePlayer player,
            Function<String, Montage> montages,
            Map<Integer, Integer> mapping,
            Consumer<String> missing,
            boolean predictedHere) {
        apply(records, player, montages, mapping, missing, predictedHere, null);
    }

    /** One instance as the authority describes it. {@code next[i]} is section i's link, or -1. */
    public record Record(
            String ref,
            int instanceId,
            int predictionKey,
            float position,
            float playRate,
            boolean stopped,
            float blendTime,
            int section,
            int[] next) {}

    private MontageReplication() {}

    /** Every valid instance the player can name, in play order. */
    public static void write(MontagePlayer player, ESStateOut out) {
        List<MontageInstance> instances = player.instances();
        int count = 0;
        for (MontageInstance instance : instances) {
            if (instance.isValid() && !instance.assetRef().isEmpty()) {
                count++;
            }
        }
        out.varInt(count);
        for (MontageInstance instance : instances) {
            if (!instance.isValid() || instance.assetRef().isEmpty()) {
                continue;
            }
            out.utf(instance.assetRef());
            out.varInt(instance.instanceId());
            out.varInt(instance.predictionKey());
            out.varInt(Math.round(instance.position() * POSITION_UNIT));
            out.f32(instance.playRate());
            out.bool(instance.isStopped());
            out.f32(instance.blend().blendTime());
            out.varInt(instance.currentSectionIndex() + 1);
            int sections = instance.montage().sectionCount();
            out.varInt(sections);
            for (int i = 0; i < sections; i++) {
                out.varInt(instance.nextSectionIndex(i) + 1);
            }
        }
    }

    public static List<Record> read(ESStateIn in) {
        // bounded by what is left to read, as every other reader is: a record is several bytes,
        // so a count past the remaining length is a broken frame, not a list to allocate for.
        // Clamped at zero too: varInt carries no sign, so a broken frame can decode negative and
        // `new ArrayList<>(-n)` would throw out of the client's packet handling.
        int count = Math.max(0, Math.min(in.varInt(), in.remaining()));
        List<Record> records = new ArrayList<>(count);
        for (int n = 0; n < count; n++) {
            String ref = in.utf();
            int instanceId = in.varInt();
            int key = in.varInt();
            float position = in.varInt() / POSITION_UNIT;
            float playRate = in.f32();
            boolean stopped = in.bool();
            float blendTime = in.f32();
            int section = in.varInt() - 1;
            // clamped at zero for the same reason as the count above: `new int[-n]` would throw
            int sections = Math.max(0, Math.min(in.varInt(), in.remaining()));
            int[] next = new int[sections];
            for (int i = 0; i < sections; i++) {
                next[i] = in.varInt() - 1;
            }
            records.add(new Record(ref, instanceId, key, position, playRate, stopped, blendTime, section, next));
        }
        return records;
    }

    /**
     * Applies the authority's records to this copy's player.
     *
     * @param mapping       the authority's instance id → this copy's, owned by the caller and kept
     *                      across calls; what a record is matched against first
     * @param montages      the copy's library
     * @param missing       told each reference the library could not resolve
     * @param predictedHere whether this copy is the one that predicts this body's montages — the
     *                      locally controlled owner. It decides what a record carrying a prediction
     *                      key means when its instance is not here: on the copy that minted the key it
     *                      is old news, and on any other copy it is a montage that must be played.
     * @param stoppedAhead  the plays this copy stopped ahead of the authority, or null for none
     */
    public static void apply(
            List<Record> records,
            MontagePlayer player,
            Function<String, Montage> montages,
            Map<Integer, Integer> mapping,
            Consumer<String> missing,
            boolean predictedHere,
            @Nullable StoppedAhead stoppedAhead) {
        Set<Integer> listed = new HashSet<>();
        boolean anyAhead = stoppedAhead != null && !stoppedAhead.isEmpty();
        for (Record record : records) {
            listed.add(record.instanceId());
            if (anyAhead && stoppedAhead.holds(record)) {
                if (record.stopped()) {
                    stoppedAhead.ids.remove(record.instanceId()); // the authority has stopped it too
                }
                continue;
            }
            MontageInstance local = localFor(record, player, mapping);
            if (local == null) {
                if (record.stopped()) {
                    continue; // over before it was ever heard of here
                }
                /*
                 * Stale news about a play this copy already made and finished. A non-zero prediction
                 * key on a copy that predicts this body's montages is one this copy minted, echoed
                 * back; if its instance is no longer here, the play ran and ended — ordinary in a
                 * chain whose stages cut each other, and deep in a fast chain a predicted instance
                 * ends before its record catches up — and the record is simply older than we are.
                 * Or it is early news of one this copy is about to make: a run's later play, made
                 * under the same key on the authority's clock a tick ahead (predictedFor).
                 *
                 * Playing it again is wrong twice over: the animation restarts, and the second play
                 * carries no prediction key, so its travel would be queued from the montage rather
                 * than riding the owner's request stream, and the server would never hear of it.
                 * Such travel used to desynchronise the body; it is dropped now (the animation
                 * blueprint component's carry), so the replay is an attack that plays with no root
                 * motion at all.
                 */
                if (predictedHere && record.predictionKey() != 0) {
                    continue;
                }
                Montage montage = montages.apply(record.ref());
                if (montage == null) {
                    missing.accept(record.ref());
                    continue;
                }
                // PlayMontageSimulated: stops the group, as the authority's play did
                int id = player.play(montage, record.ref(), record.playRate(), record.position(), true);
                if (id < 0) {
                    continue;
                }
                mapping.put(record.instanceId(), id);
                applyLinks(player, player.instance(id), record);
                continue;
            }
            int id = local.instanceId();
            // Not a rate this copy set ahead of the authority it asked, until the authority is heard to
            // have answered: a record written before the request was served would undo it
            // (MontageInstance.isRateHeld)
            if (record.playRate() == local.playRate()) {
                local.confirmRate(); // a rate this copy predicted with no key: the authority has it too
            } else if (!local.isRateHeld()) {
                player.setPlayRateOf(id, record.playRate());
            }
            if (record.stopped()) {
                // Before the links. Writing a link calls onPositionChanged, which blends a
                // stopping montage back in — and the stop below would then restart the blend out.
                // A record that says "stopped" has nothing to say about where the chain goes next.
                if (!local.isStopped() && !predictedHere(record, local)) {
                    player.stopInstance(id, record.blendTime());
                }
                continue;
            }
            applyLinks(player, local, record);
            int here = local.currentSectionIndex();
            if (local.isSectionPredicted()) {
                // This copy jumped ahead of the authority — a combo continued the frame it was
                // pressed, with the request still on its way. A record naming the section the
                // jump left was written before the request was served; snapping back to it played
                // the stage from its start again and then jumped forward when the next record
                // came. Records are held off until one arrives at the section this copy chose; the
                // authority ending the montage instead is still heard, above. (GAS needs no such
                // hold: its owner applies no record at all.)
                if (record.section() != here) {
                    continue;
                }
                local.confirmSection();
            }
            if (record.section() != here) {
                // …unless this copy has moved on to the section the record itself says comes
                // next. A record is written one round trip ago: near a boundary it names the
                // section the playhead has just left, and teleporting to that section's start
                // replays the whole of it — a stutter at every boundary, for a copy that was
                // exactly right. Unreal's OnRep_ReplicatedAnimMontage guards the same way, for the
                // same reason ("the client hasn't already jumped to another section").
                boolean movedOnAsTheRecordExpects = record.section() >= 0
                        && record.section() < record.next().length
                        && record.next()[record.section()] == here;
                // …or as this copy's own link says, one it set ahead of the authority and still holds:
                // it followed that link out of the record's section, and the record — written before
                // the request was served — names the link it replaced (MontageInstance.isLinkHeld)
                boolean movedOnAsItsOwnLinkSays =
                        local.isLinkHeld(record.section()) && local.nextSectionIndex(record.section()) == here;
                if (!movedOnAsTheRecordExpects
                        && !movedOnAsItsOwnLinkSays
                        && !wentOnByAReplacedLink(record, local, here)
                        && record.section() >= 0
                        && record.section() < local.montage().sectionCount()) {
                    player.setPositionOf(id, local.montage().sectionStart(record.section()), false);
                }
            } else if (!predictedHere(record, local)
                    && Math.abs(record.position() - local.position()) > POSITION_ERROR) {
                // Only a correction that moves forward walks the notifies. Going back over ground
                // this copy has already covered would fire everything in the overlap a second time —
                // a backwards step does cross notifies, so that is a damage window that opens twice.
                // Unreal's OnRep_ReplicatedAnimMontage skips it too ("we've already triggered them").
                player.setPositionOf(id, record.position(), record.position() > local.position());
            }
        }
        if (anyAhead) {
            // one the authority no longer lists has ended there as well
            stoppedAhead.ids.retainAll(listed);
        }
        // what the authority stopped listing has ended there
        Iterator<Map.Entry<Integer, Integer>> known = mapping.entrySet().iterator();
        while (known.hasNext()) {
            Map.Entry<Integer, Integer> entry = known.next();
            if (listed.contains(entry.getKey())) {
                continue;
            }
            MontageInstance local = player.instance(entry.getValue());
            // a play this copy predicted (only its own plays carry a key here) ends on its own — see
            // predictedHere
            if (local != null && local.isActive() && local.predictionKey() == 0) {
                player.stopInstance(
                        local.instanceId(), local.montage().blendOut().time());
            }
            known.remove();
        }
    }

    /**
     * Whether this copy is the one that predicted the montage in {@code record}.
     *
     * <p>The line between a watcher and an owner, and drift correction belongs on only one side of it.
     * A watcher has no clock worth trusting, so the authority's position is the only truth it has and
     * pulling it there is the whole point. The copy that predicted the montage is deliberately ahead —
     * by the round trip the prediction exists to hide — and every record it receives was written a
     * round trip ago. Correcting it drags the animation backwards on the one copy a player is looking
     * at, and does it again the moment the gap reopens, which is immediately, because the gap is the
     * prediction.
     *
     * <p>Unreal draws the same line in the same place: its position correction lives in
     * {@code OnRep_ReplicatedAnimMontage}, which applies nothing on a locally controlled owner. What an
     * owner is told instead is that its prediction was rejected ({@code OnPredictiveMontageRejected}),
     * which here is the prediction key's rejected delegate.
     *
     * <p>Nor is a predicted play stopped by the authority's record, or by the record going away. The
     * authority ends the montage for its own reasons on its own clock — reaching the end, or the next
     * stage of a chain taking over — and it is often ahead in position (a whole tick the tick it starts;
     * the whole of a hitch the client spent frozen), so every stop it reports is one this copy is about
     * to make itself. Applied here it cut this copy as interrupted: the ability playing it heard On
     * Interrupted and ended early, the notify windows closed on the spot, and whatever waited behind
     * them went — a block up half-way through a parry, a third attack out of a laser before its window
     * was over. What takes a prediction back is its rejection, above. A stun still reaches a predicted
     * attack: it is a montage of its own, played here from its record over the attack's group.
     *
     * <p>Still stricter than Unreal in one place: a section the authority names is obeyed on a predicted
     * montage too (past the {@code isSectionPredicted} and held-link guards), because which stage of a
     * chain is playing is a decision and not a clock.
     */
    private static boolean predictedHere(Record record, MontageInstance local) {
        return record.predictionKey() != 0 && local.predictionKey() == record.predictionKey();
    }

    /**
     * Whether the authority went on through a link this copy has replaced and still holds — the record names where that
     * section's old link leads — while this copy is still in that section, or already where its own link leads.
     *
     * <p>A relink made just before a section's end, the authority a little ahead: it crosses by the old link before the
     * request reaches it, and the request then moves it back to where this copy was (Unreal's
     * {@code ServerCurrentMontageSetNextSectionName}). Taken at its word in between,
     * this copy was put into the replaced link's section, and pulled back out to replay its own when the authority's
     * next record came.
     */
    private static boolean wentOnByAReplacedLink(Record record, MontageInstance local, int here) {
        int sections = Math.min(record.next().length, local.montage().sectionCount());
        for (int held = 0; held < sections; held++) {
            if (local.isLinkHeld(held)
                    && record.next()[held] == record.section()
                    && (here == held || here == local.nextSectionIndex(held))) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static MontageInstance localFor(Record record, MontagePlayer player, Map<Integer, Integer> mapping) {
        Integer localId = mapping.get(record.instanceId());
        MontageInstance local = localId == null ? null : player.instance(localId);
        if (local != null && local.isValid()) {
            return local;
        }
        if (localId != null) {
            if (record.predictionKey() != 0) {
                // A keyed play matched here before and ended here: still matched, to nothing, until the authority
                // stops listing it. Searched for again, its record took the next play of its montage under the key,
                // and left that play's own record nothing to confirm. A copy that does not predict this body plays it
                // again below and matches it anew, as before.
                return null;
            }
            mapping.remove(record.instanceId());
        }
        // a play this copy predicted, now confirmed by the authority under the key it sent
        MontageInstance predicted = predictedFor(record, player, mapping);
        if (predicted != null) {
            mapping.put(record.instanceId(), predicted.instanceId());
        }
        return predicted;
    }

    /**
     * This copy's play the record confirms: the same montage under the same key, and not one already matched to
     * another of the authority's plays. The oldest first, as the records come in play order.
     *
     * <p>A key alone does not name a play: an ability run files every play it makes outside a prediction window under
     * its activation key ({@code AbilityActivation.montagePredictionKey}) — a charge, then the blow its release plays
     * after a delay. Matched by the key alone, the authority's record of the blow, arriving while the charge still
     * played here, was taken for the charge: its links replaced the charge's, and the charge ended where its wind-up
     * did, cut to nothing.
     *
     * <p>Never a stopped record: a predicted play is not stopped by one ({@link #predictedHere}), so it has nothing to
     * confirm, and one whose play ended here before any of its records came would take the next play of its montage.
     */
    @Nullable
    private static MontageInstance predictedFor(Record record, MontagePlayer player, Map<Integer, Integer> mapping) {
        if (record.predictionKey() == 0 || record.stopped()) {
            return null;
        }
        for (MontageInstance instance : player.instances()) {
            if (instance.isValid()
                    && instance.predictionKey() == record.predictionKey()
                    && instance.assetRef().equals(record.ref())
                    && !mapping.containsValue(instance.instanceId())) {
                return instance;
            }
        }
        return null;
    }

    private static void applyLinks(MontagePlayer player, @Nullable MontageInstance local, Record record) {
        if (local == null) {
            return;
        }
        int sections = Math.min(record.next().length, local.montage().sectionCount());
        for (int i = 0; i < sections; i++) {
            if (record.next()[i] == local.nextSectionIndex(i)) {
                local.confirmLink(i); // a link this copy predicted with no key: the authority has it too
            } else if (!local.isLinkHeld(i)) {
                // not a link this copy changed ahead of the authority it asked (MontageInstance.isLinkHeld)
                player.setNextSectionOf(local.instanceId(), i, record.next()[i]);
            }
        }
    }
}
