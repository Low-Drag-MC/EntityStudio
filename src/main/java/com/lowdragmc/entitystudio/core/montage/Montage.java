package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * An immutable montage asset — Unreal's {@code UAnimMontage} (doc 24 §4.1, §4.9.1): slot tracks
 * of clip segments, named sections chained by {@code next}, blend in/out settings and a notify
 * track of its own. Pure data, like {@link com.lowdragmc.entitystudio.core.clip.BlendSpace}: clips
 * are named here and resolved when the montage is played.
 *
 * <p><b>The length is not authored.</b> It is the furthest segment end across every slot track
 * ({@code UAnimMontage::CalculateSequenceLength}, {@code AnimMontage.cpp:1035}); sections and
 * notifies past it are clamped to it rather than rejected, because a segment that got shorter must
 * not make the file it lives in unopenable ({@code FAnimModel_AnimMontage::ClampToEndTime}).
 *
 * <p>Section rules, all from the Persona editor and kept here so every producer agrees: sections
 * are sorted by time; when there are any, the first is at 0 ({@code EnsureStartingSection}); names
 * are unique; a {@code next} that names no section reads as none.
 */
public final class Montage {

    /** Unreal's {@code FAnimSlotGroup::DefaultGroupName}. */
    public static final String DEFAULT_GROUP = "DefaultGroup";
    /** The section {@code EnsureStartingSection} adds to a montage that has none. */
    public static final String DEFAULT_SECTION = "Default";
    /** {@code BlendOutTriggerTime}'s "use the blend-out time" sentinel. */
    public static final float BLEND_OUT_TRIGGER_DEFAULT = -1f;

    /** One instant a branching-point notify wants the sub-stepper to stop on. */
    public record BranchingPoint(float triggerTime, int notifyIndex, boolean begin) {
    }

    private final String name;
    private final String group;
    private final MontageSlotTrack[] slotTracks;
    private final MontageSection[] sections;
    private final MontageBlend blendIn;
    private final MontageBlend blendOut;
    private final float blendOutTriggerTime;
    private final boolean enableAutoBlendOut;
    private final String syncGroup;
    private final int syncSlotIndex;
    private final NotifyEvent[] notifies;
    /** Covers every {@link NotifyEvent#track()}; at least one. See {@link NotifyTrack}. */
    private final NotifyTrack[] notifyTracks;
    /**
     * The montage's <b>own</b> named curves, in montage time — {@code UAnimMontage} inherits
     * {@code RawCurveData} from {@code UAnimSequenceBase} exactly as a sequence does.
     *
     * <p>They do not replace the segments' curves: a montage plays clips that carry curves of their
     * own and both are evaluated. Where the two carry a curve of the <b>same name</b>, Unreal folds
     * the montage's in over the slot pose's with {@code FBlendedCurve::Combine}
     * ({@code AnimInstanceProxy.cpp:1969-1973}), and Combine <i>overwrites</i> an element it already
     * has rather than adding to it ({@code AnimCurveTypes.h:896}) — so the montage's value wins.
     * {@code SlotNode} keeps that rule.
     *
     * <p>⚠️ There is no {@code UAnimMontage::EvaluateCurveData} override to look up: a montage
     * inherits {@code UAnimSequenceBase}'s, and the Combine is the caller's doing.
     */
    private final ClipCurve[] curves;
    private final float length;
    private final BranchingPoint[] branchingPoints;
    private final int[] branchingStateNotifyIndices;

    public Montage(String name, String group, List<MontageSlotTrack> slotTracks, List<MontageSection> sections,
                   MontageBlend blendIn, MontageBlend blendOut, float blendOutTriggerTime,
                   boolean enableAutoBlendOut, String syncGroup, int syncSlotIndex, NotifyEvent[] notifies) {
        this(name, group, slotTracks, sections, blendIn, blendOut, blendOutTriggerTime, enableAutoBlendOut,
                syncGroup, syncSlotIndex, notifies, new NotifyTrack[0]);
    }

    /** The full shape: named notify tracks as well. Missing track names are filled in by {@link NotifyTrack#covering}. */
    public Montage(String name, String group, List<MontageSlotTrack> slotTracks, List<MontageSection> sections,
                   MontageBlend blendIn, MontageBlend blendOut, float blendOutTriggerTime,
                   boolean enableAutoBlendOut, String syncGroup, int syncSlotIndex, NotifyEvent[] notifies,
                   NotifyTrack[] notifyTracks) {
        this(name, group, slotTracks, sections, blendIn, blendOut, blendOutTriggerTime, enableAutoBlendOut,
                syncGroup, syncSlotIndex, notifies, notifyTracks, new ClipCurve[0]);
    }

    /** And the montage's own curves. */
    public Montage(String name, String group, List<MontageSlotTrack> slotTracks, List<MontageSection> sections,
                   MontageBlend blendIn, MontageBlend blendOut, float blendOutTriggerTime,
                   boolean enableAutoBlendOut, String syncGroup, int syncSlotIndex, NotifyEvent[] notifies,
                   NotifyTrack[] notifyTracks, ClipCurve[] curves) {
        this.curves = curves == null ? new ClipCurve[0] : curves.clone();
        this.name = name == null ? "" : name;
        this.group = group == null || group.isEmpty() ? DEFAULT_GROUP : group;
        this.slotTracks = slotTracks.toArray(new MontageSlotTrack[0]);
        Set<String> slotNames = new HashSet<>();
        float furthest = 0f;
        for (MontageSlotTrack track : this.slotTracks) {
            if (!slotNames.add(track.slot())) {
                throw new IllegalArgumentException("montage '" + this.name + "' has two '" + track.slot() + "' tracks");
            }
            furthest = Math.max(furthest, track.length());
        }
        this.length = furthest;

        MontageSection[] sorted = sections.toArray(new MontageSection[0]);
        Arrays.sort(sorted, Comparator.comparingDouble(MontageSection::time));
        Set<String> sectionNames = new HashSet<>();
        for (MontageSection section : sorted) {
            if (!sectionNames.add(section.name())) {
                throw new IllegalArgumentException("montage '" + this.name + "' has two '" + section.name() + "' sections");
            }
        }
        for (int i = 0; i < sorted.length; i++) {
            MontageSection section = sorted[i];
            float time = i == 0 ? 0f : Math.min(section.time(), length);
            String next = sectionNames.contains(section.next()) ? section.next() : MontageSection.NONE;
            if (time != section.time() || !next.equals(section.next())) {
                sorted[i] = new MontageSection(section.name(), time, next);
            }
        }
        this.sections = sorted;

        this.blendIn = blendIn == null ? MontageBlend.DEFAULT : blendIn;
        this.blendOut = blendOut == null ? MontageBlend.DEFAULT : blendOut;
        this.blendOutTriggerTime = Float.isNaN(blendOutTriggerTime) ? BLEND_OUT_TRIGGER_DEFAULT : blendOutTriggerTime;
        this.enableAutoBlendOut = enableAutoBlendOut;
        this.syncGroup = syncGroup == null ? "" : syncGroup;
        this.syncSlotIndex = Math.max(0, syncSlotIndex);

        NotifyEvent[] clamped = notifies.clone();
        for (int i = 0; i < clamped.length; i++) {
            NotifyEvent notify = clamped[i];
            // ⚠️ A state keeps its span: pulled back so the whole window still fits, not pinned to
            // the end with its duration cut to nothing — that would turn it into a point, which
            // fires BEGIN and never END, and a damage window that never closes is worse than one
            // that moved
            float span = notify.isState() ? Math.min(notify.duration(), length) : 0f;
            float time = Math.max(0f, Math.min(notify.time(), length - span));
            float duration = notify.isState() ? Math.max(0f, Math.min(notify.duration(), length - time)) : 0f;
            if (time != notify.time() || duration != notify.duration()) {
                clamped[i] = notify.withTime(time).withDuration(duration);
            }
        }
        // By time, then by track — the same order Clip keeps, for the same reason
        Arrays.sort(clamped, Comparator.comparingDouble(NotifyEvent::time).thenComparingInt(NotifyEvent::track));
        this.notifies = clamped;
        this.notifyTracks = NotifyTrack.covering(notifyTracks.clone(), clamped);

        // RefreshBranchingPointMarkers (AnimMontage.cpp:663): a begin marker per branching point,
        // and for a state an end marker too; sorted by time so the sub-stepper finds the first
        List<BranchingPoint> markers = new ArrayList<>();
        List<Integer> stateIndices = new ArrayList<>();
        for (int i = 0; i < clamped.length; i++) {
            NotifyEvent notify = clamped[i];
            if (!notify.isBranchingPoint()) {
                continue;
            }
            markers.add(new BranchingPoint(triggerTime(notify.time(), sorted), i, true));
            if (notify.isState()) {
                markers.add(new BranchingPoint(triggerTime(notify.endTime(), sorted), i, false));
                stateIndices.add(i);
            }
        }
        markers.sort(Comparator.comparingDouble(BranchingPoint::triggerTime));
        this.branchingPoints = markers.toArray(new BranchingPoint[0]);
        this.branchingStateNotifyIndices = stateIndices.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * ⚠️ <b>How far before a section boundary a marker sitting on it is triggered</b> —
     * {@code NOTIFY_TRIGGER_OFFSET} ({@code AnimTypes.cpp:13}, {@code UE_KINDA_SMALL_NUMBER}).
     */
    public static final float NOTIFY_TRIGGER_OFFSET = 1e-4f;

    /**
     * When a branching point sits <b>exactly on a section boundary</b>, the instant the sub-stepper
     * stops on is nudged just before it — Unreal's {@code CalculateOffsetFromSections}
     * ({@code AnimMontage.cpp:887-898}) with {@code EAnimEventTriggerOffsets::OffsetBefore}.
     *
     * <p>This is what makes the most natural way to author a combo window work: a window that closes
     * exactly where the section ends. Without the nudge its end lands on the same instant the
     * sub-stepper consumes the boundary at, and the handler that would have queued the next section
     * runs <i>after</i> the montage has already decided there is none — so the window's last frame
     * silently does nothing. With it, the window closes on the section's last sub-step and the
     * boundary is consumed on the next one, which is the order everything else assumes.
     *
     * <p>⚠️ <b>Not below zero</b>, which is where we leave Unreal: a notify at the very start of a
     * montage coincides with the first section's own start, and Unreal nudges that one to
     * {@code -1e-4} — out of reach of a sub-stepper that starts at 0 and looks in
     * {@code (from, to]}, so the notify never fires at all. There is nothing to be "just before" at
     * the start of a montage.
     */
    private static float triggerTime(float time, MontageSection[] sections) {
        if (time <= NOTIFY_TRIGGER_OFFSET) {
            return time;
        }
        for (MontageSection section : sections) {
            if (Math.abs(section.time() - time) <= NOTIFY_TRIGGER_OFFSET) {
                return time - NOTIFY_TRIGGER_OFFSET;
            }
        }
        return time;
    }

    /** The sections a montage gets when it has none: one, called {@value #DEFAULT_SECTION}, at 0. */
    public static List<MontageSection> defaultSections() {
        return List.of(new MontageSection(DEFAULT_SECTION, 0f));
    }

    // ---- identity ----

    public String name() {
        return name;
    }

    public String group() {
        return group;
    }

    /** Derived: the furthest segment end. 0 for a montage with no segments, which cannot be played. */
    public float length() {
        return length;
    }

    // ---- the montage's own curves ----

    public int curveCount() {
        return curves.length;
    }

    public ClipCurve curve(int index) {
        return curves[index];
    }

    /** The one called {@code name}, or null — how the override rule finds a clip curve's twin. */
    @Nullable
    public ClipCurve curve(String name) {
        for (ClipCurve curve : curves) {
            if (curve.name().equals(name)) {
                return curve;
            }
        }
        return null;
    }

    public MontageBlend blendIn() {
        return blendIn;
    }

    public MontageBlend blendOut() {
        return blendOut;
    }

    /** Seconds before the end at which the auto blend-out starts; negative = the blend-out time. */
    public float blendOutTriggerTime() {
        return blendOutTriggerTime;
    }

    public boolean enableAutoBlendOut() {
        return enableAutoBlendOut;
    }

    public String syncGroup() {
        return syncGroup;
    }

    public int syncSlotIndex() {
        return syncSlotIndex;
    }

    // ---- slots ----

    public int slotTrackCount() {
        return slotTracks.length;
    }

    public MontageSlotTrack slotTrack(int index) {
        return slotTracks[index];
    }

    public int slotIndex(String slot) {
        for (int i = 0; i < slotTracks.length; i++) {
            if (slotTracks[i].slot().equals(slot)) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public MontageSlotTrack slotTrack(String slot) {
        int index = slotIndex(slot);
        return index < 0 ? null : slotTracks[index];
    }

    /** {@code UAnimMontage::IsValidSlot}: the slot exists <b>and</b> has at least one segment. */
    public boolean isValidSlot(String slot) {
        MontageSlotTrack track = slotTrack(slot);
        return track != null && !track.isEmpty();
    }

    /** {@code HasValidSlotSetup}: something to play on some slot. */
    public boolean hasValidSlotSetup() {
        for (MontageSlotTrack track : slotTracks) {
            if (!track.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    // ---- sections ----

    public int sectionCount() {
        return sections.length;
    }

    public MontageSection section(int index) {
        return sections[index];
    }

    private boolean isValidSectionIndex(int index) {
        return index >= 0 && index < sections.length;
    }

    /** {@code GetSectionIndex}: by name, or -1. */
    public int sectionIndex(String name) {
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public boolean isValidSectionName(String name) {
        return sectionIndex(name) >= 0;
    }

    /** {@code GetSectionName}: or empty for an invalid index. */
    public String sectionName(int index) {
        return isValidSectionIndex(index) ? sections[index].name() : "";
    }

    /** The asset's authored link out of section {@code index}, as an index, or -1. */
    public int nextSectionIndex(int index) {
        return isValidSectionIndex(index) ? sectionIndex(sections[index].next()) : -1;
    }

    /**
     * {@code IsWithinPos} ({@code AnimMontage.cpp:165}): {@code [start, end)} of the span between
     * two section indices, except that the very end of the montage is inclusive so a position
     * sitting exactly on the last frame still belongs to the last section.
     */
    private boolean isWithinPos(int first, int second, float position) {
        float start = isValidSectionIndex(first) ? sections[first].time() : 0f;
        float end = isValidSectionIndex(second) ? sections[second].time() : length;
        if (position >= length) {
            return start <= position && end >= position;
        }
        return start <= position && end > position;
    }

    /** {@code GetSectionIndexFromPosition}: the section containing {@code position}, or -1. */
    public int sectionIndexFromPosition(float position) {
        for (int i = 0; i < sections.length; i++) {
            if (isWithinPos(i, i + 1, position)) {
                return i;
            }
        }
        return -1;
    }

    /** {@code GetAnimCompositeSectionIndexFromPos}'s second answer: seconds into section {@code index}. */
    public float positionInSection(int index, float position) {
        return position - sections[index].time();
    }

    /** {@code CalculatePos}: a position inside a section, as a montage position. */
    public float calculatePos(int index, float positionWithin) {
        return sections[index].time() + positionWithin;
    }

    /** {@code GetSectionStartAndEndTime}'s start: 0 for an invalid index. */
    public float sectionStart(int index) {
        return isValidSectionIndex(index) ? sections[index].time() : 0f;
    }

    /** {@code GetSectionStartAndEndTime}'s end: the next section's time, or the montage's length. */
    public float sectionEnd(int index) {
        return isValidSectionIndex(index + 1) ? sections[index + 1].time() : length;
    }

    /** {@code GetSectionLength}. */
    public float sectionLength(int index) {
        return sectionEnd(index) - sectionStart(index);
    }

    // ---- notifies and branching points ----

    /** Sorted by time, then track. Clamped to the montage's length. */
    public int notifyCount() {
        return notifies.length;
    }

    public NotifyEvent notify(int index) {
        return notifies[index];
    }

    /** The sorted array itself, for the player's range walk. Not to be written to. */
    NotifyEvent[] notifies() {
        return notifies;
    }

    /** The named notify tracks; always covers every notify's track index. */
    public int notifyTrackCount() {
        return notifyTracks.length;
    }

    public NotifyTrack notifyTrack(int index) {
        return notifyTracks[index];
    }

    public NotifyTrack[] notifyTracks() {
        return notifyTracks.clone();
    }

    public BranchingPoint branchingPoint(int index) {
        return branchingPoints[index];
    }

    /** Indices into the notify list of every branching-point <b>state</b>. */
    public int[] branchingStateNotifyIndices() {
        return branchingStateNotifyIndices;
    }

    /**
     * {@code FindFirstBranchingPointMarker} ({@code AnimMontage.cpp:741}): the first marker the
     * sub-step from {@code start} to {@code end} would cross — {@code (start, end]} going forward,
     * {@code [end, start)} going backward — as an index into {@link #branchingPoint}, or -1.
     */
    public int findFirstBranchingPoint(float start, float end) {
        if (branchingPoints.length == 0 || start == end) {
            return -1;
        }
        if (end > start) {
            for (int i = 0; i < branchingPoints.length; i++) {
                float t = branchingPoints[i].triggerTime();
                if (t > start && t <= end) {
                    return i;
                }
            }
            return -1;
        }
        for (int i = branchingPoints.length - 1; i >= 0; i--) {
            float t = branchingPoints[i].triggerTime();
            if (t >= start) {
                continue;
            }
            if (t < end) {
                break;
            }
            return i;
        }
        return -1;
    }

    @Override
    public String toString() {
        return "Montage[" + name + ", " + length + "s, " + slotTracks.length + " slots, "
                + sections.length + " sections]";
    }
}
