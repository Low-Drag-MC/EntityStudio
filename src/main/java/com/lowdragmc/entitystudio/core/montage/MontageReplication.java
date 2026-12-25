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
 * What the authority says about its montages, and what a copy does with it (doc 24 §4.5, doc 88 §12.24) — GAS's
 * {@code FGameplayAbilityRepAnimMontage} and {@code OnRep_ReplicatedAnimMontage}, for every active
 * instance rather than one.
 *
 * <p>The authority writes a record per instance it can name; a copy matches each to the instance a record of it
 * played here, by the authority's instance id (Unreal's {@code PlayInstanceId}):
 *
 * <ul>
 *   <li>An unknown instance is played at the authority's position. When that is only just past the start of its section
 *       ({@link #JUST_STARTED}), what lies between fires. Unreal plays it from that start, and its next correction goes
 *       through the same notifies however far; ours is in step from its first frame, and whoever comes near a play long
 *       underway does not hear all of it at once.
 *   <li>A stopped record stops it.
 *   <li>A paused one pauses it, a copy short of the authority's frame in the same section going on to it, and resumes
 *       with it (ours: Unreal does not replicate a pause).
 *   <li>A different section jumps to that section's start.
 *   <li>The same section more than {@link #POSITION_ERROR} away is corrected, through the notifies in between when the
 *       correction moves onward.
 *   <li>An instance the authority no longer lists is stopped over its own blend-out.
 * </ul>
 *
 * <p>Except on the copy that steers the body, for a record under a prediction key: that is a play this copy makes
 * itself — it predicted it, or it runs the server-started ability that plays it — and none of the record is applied,
 * as Unreal's owning client applies none ({@code OnRep_ReplicatedAnimMontage} returns for a locally controlled body).
 * The copy is ahead by the round trip its prediction hides and every record is a round trip old: a correction drags the
 * animation back on the one copy a player is looking at, again the moment the gap reopens; a stop — the authority ends
 * a play on its own clock, often ahead (a whole tick the tick it starts, the whole of a hitch the client spent frozen),
 * so every stop it reports is one this copy is about to make — cuts it as interrupted, and the ability heard On
 * Interrupted and ended early (a block up half-way through a parry, a third attack out of a laser before its window was
 * over); and a section, link or rate undoes what the copy did since. Naming which of its own plays a record means was
 * guesswork besides, as a run files every play it makes outside a prediction window under one key, and every guard
 * against an old record was one more rule. What takes such a play back is its rejection, an explicit message rather
 * than a record (the prediction key's rejected delegate, Unreal's {@code OnPredictiveMontageRejected}). Where the
 * authority decides differently from the copy — another section — the copy keeps its own until the play ends, as
 * Unreal's does. A stun still reaches a predicted attack: it is a play of its own, under no key, played here from its
 * record over the attack's group. When the controls change hands mid-play, a play records made here goes on following
 * them, and a copy that gave the controls up is told of its own last plays as any watcher is: played from the record,
 * over its own.
 *
 * <p>Ours beyond Unreal, which replicates no montage played outside an ability: what the authority plays under no key
 * — a server script's play, a server-only ability's — reaches the copy that steers the body too, and what that copy
 * then changes ahead of the authority it asked — a section it jumped to, a link or a rate the ability system's
 * current-montage calls changed — is held against the records written before the authority was asked
 * ({@link MontageInstance#isSectionPredicted}, {@link MontageInstance#isLinkHeld}, {@link MontageInstance#isRateHeld}),
 * and so is a play it stopped ahead of the authority it told ({@link StoppedAhead}).
 */
public final class MontageReplication {

    /** {@code MONTAGE_REP_POS_ERR_THRESH}: how far a copy may drift before it is corrected. */
    public static final float POSITION_ERROR = 0.1f;
    /**
     * How far into its section, in seconds, a play first heard of has only just begun: a record is written at the end of
     * the authority's tick, a tick or two in.
     */
    private static final float JUST_STARTED = 0.25f;
    /** Positions travel in thousandths of a second. */
    private static final float POSITION_UNIT = 1000f;

    /**
     * Plays a copy stopped ahead of the authority it told — a walk out of a swing, on the client whose keys make the
     * walk ({@code PlayEndClaims}). Every record still listing one was written before the authority heard: applied, it
     * blended the play back in, or played it again once it had blended out. Held until the authority says it stopped,
     * or stops listing it. Named by the authority's instance id: only a play a record made here has records applied to
     * it, so only one of those needs holding.
     */
    public static final class StoppedAhead {

        /** How many are held at most: one the authority never stops listing is not kept for ever. */
        private static final int MOST = 8;

        private final Set<Integer> ids = new HashSet<>();

        /** A play a record made here, stopped here: the authority's instance id for it. */
        public void add(int authorityId) {
            if (authorityId == 0) {
                return;
            }
            if (ids.size() >= MOST) {
                ids.clear();
            }
            ids.add(authorityId);
        }

        public boolean isEmpty() {
            return ids.isEmpty();
        }

        public void clear() {
            ids.clear();
        }

        private boolean holds(Record record) {
            return ids.contains(record.instanceId());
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

    /**
     * One instance as the authority describes it. {@code next[i]} is section i's link, or -1. {@code paused}: held
     * still by a pause ({@link MontageInstance#isPaused}) — not parked at an end, which a copy reaches by itself, a
     * frame or two after the authority. Ours: Unreal's record has no such bit, and a paused montage looks to its copies
     * like one that keeps falling behind.
     */
    public record Record(
            String ref,
            int instanceId,
            int predictionKey,
            float position,
            float playRate,
            boolean stopped,
            boolean paused,
            float blendTime,
            int section,
            int[] next) {}

    private static final int STOPPED = 1;
    private static final int PAUSED = 2;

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
            out.i8((instance.isStopped() ? STOPPED : 0) | (instance.isPaused() ? PAUSED : 0));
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
            int flags = in.i8();
            float blendTime = in.f32();
            int section = in.varInt() - 1;
            // clamped at zero for the same reason as the count above: `new int[-n]` would throw
            int sections = Math.max(0, Math.min(in.varInt(), in.remaining()));
            int[] next = new int[sections];
            for (int i = 0; i < sections; i++) {
                next[i] = in.varInt() - 1;
            }
            records.add(new Record(
                    ref,
                    instanceId,
                    key,
                    position,
                    playRate,
                    (flags & STOPPED) != 0,
                    (flags & PAUSED) != 0,
                    blendTime,
                    section,
                    next));
        }
        return records;
    }

    /**
     * Applies the authority's records to this copy's player.
     *
     * @param mapping       the authority's instance id → this copy's, for the plays records made here; owned by the
     *                      caller and kept across calls
     * @param montages      the copy's library
     * @param missing       told each reference the library could not resolve
     * @param predictedHere whether this copy is the one that predicts this body's montages — the locally controlled
     *                      owner, whose records under a prediction key are about plays it makes itself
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
            boolean playedHere = mapping.containsKey(record.instanceId());
            MontageInstance local = localFor(record, player, mapping);
            if (local == null) {
                if (record.stopped()) {
                    continue; // over before it was ever heard of here
                }
                /*
                 * A play this copy makes itself (see the class): one it is playing, has finished, or — a
                 * run's later play, the authority a tick ahead — is about to make. A play a record made
                 * here, before this copy took the controls, is still followed, through the mapping above.
                 *
                 * Playing it from the record is wrong twice over: the animation runs twice, and the second
                 * play carries no prediction key, so its travel would be queued from the montage rather than
                 * riding the owner's request stream, and the server would never hear of it.
                 */
                if (predictedHere && record.predictionKey() != 0) {
                    continue;
                }
                Montage montage = montages.apply(record.ref());
                if (montage == null) {
                    missing.accept(record.ref());
                    continue;
                }
                // a play this copy made itself before it gave up the controls has fired its own already, and so has
                // one a record made here that ended ahead of the authority's
                boolean heard =
                        playedHere || player.instanceByPredictionKey(record.predictionKey(), record.ref()) != null;
                int section = record.section();
                boolean inSection = section >= 0 && section < montage.sectionCount();
                float position = record.position();
                if (inSection) {
                    // positions travel rounded, and one just below the start of its section is in the one before it
                    position = Math.max(position, montage.sectionStart(section));
                }
                // PlayMontageSimulated: stops the group, as the authority's play did
                int id = player.play(montage, record.ref(), record.playRate(), position, true);
                if (id < 0) {
                    continue;
                }
                mapping.put(record.instanceId(), id);
                applyLinks(player, player.instance(id), record);
                if (record.paused()) {
                    player.setPausedOf(id, true);
                }
                if (!heard && inSection) {
                    float from = record.playRate() < 0f ? montage.sectionEnd(section) : montage.sectionStart(section);
                    if (Math.abs(position - from) <= JUST_STARTED * Math.max(1f, Math.abs(record.playRate()))) {
                        player.crossSince(id, from);
                    }
                }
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
            // Before the stop: a play resumed as it blends out fades out moving. Neither calls onPositionChanged, so
            // neither blends a stopping montage back in. Against the pause alone, not against playing: a copy that
            // ran ahead to an end and parked there is not resumed by a record still a frame short of it.
            if (record.paused() != local.isPaused()) {
                player.setPausedOf(id, record.paused());
            }
            if (record.stopped()) {
                // Before the links. Writing a link calls onPositionChanged, which blends a
                // stopping montage back in — and the stop below would then restart the blend out.
                // A record that says "stopped" has nothing to say about where the chain goes next.
                if (!local.isStopped()) {
                    player.stopInstance(id, record.blendTime());
                }
                continue;
            }
            applyLinks(player, local, record);
            int here = local.currentSectionIndex();
            // how far on the authority is, the way the montage plays
            float ahead = (record.position() - local.position()) * (record.playRate() < 0f ? -1f : 1f);
            if (local.isSectionPredicted()) {
                // This copy jumped ahead of the authority — a combo continued the frame it was
                // pressed, with the request still on its way. A record naming the section the
                // jump left was written before the request was served; snapping back to it played
                // the stage from its start again and then jumped forward when the next record
                // came. Records are held off until one arrives at the section this copy chose; the
                // authority ending the montage instead is still heard, above. (GAS needs no such
                // hold: its owner applies no record at all, so it is never shown a play it did not
                // make itself.)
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
            } else if (record.paused() && ahead > 0f) {
                // Held still there, so where it holds is exact rather than a round trip old: a copy short of it, even
                // inside the tolerance, would show an earlier frame for as long as the pause lasts (a hit-stop frozen
                // on the wind-up) and miss what lies between. Only forward, within the section: a copy a frame past it
                // pulled back would cross that frame again on the resume.
                player.setPositionOf(id, record.position(), true);
            } else if (Math.abs(ahead) > POSITION_ERROR) {
                // Only a correction that moves onward walks the notifies. Going back over ground
                // this copy has already covered would fire everything in the overlap a second time —
                // a backwards step does cross notifies, so that is a damage window that opens twice.
                // Unreal's OnRep_ReplicatedAnimMontage skips it too ("we've already triggered them").
                player.setPositionOf(id, record.position(), ahead > 0f);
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
            if (local != null && local.isActive()) {
                player.stopInstance(
                        local.instanceId(), local.montage().blendOut().time());
            }
            known.remove();
        }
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

    /** The play a record of {@code record}'s instance made here, still going; one that has ended is forgotten. */
    @Nullable
    private static MontageInstance localFor(Record record, MontagePlayer player, Map<Integer, Integer> mapping) {
        Integer localId = mapping.get(record.instanceId());
        if (localId == null) {
            return null;
        }
        MontageInstance local = player.instance(localId);
        if (local != null && local.isValid()) {
            return local;
        }
        mapping.remove(record.instanceId());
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
