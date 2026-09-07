package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;

import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.NotifyList;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyDocument;
import com.lowdragmc.entitystudio.runtime.asset.MontageCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The edit-time, mutable form of a {@link Montage} — the montage editor's document (doc 24 §4.7,
 * §4.9.4), the counterpart of {@link ClipDocument}.
 *
 * <p>{@link Montage} is immutable and normalises on construction (sections sorted and clamped,
 * the first pinned to 0, a {@code next} naming nothing read as none). Editing happens here, where
 * every method leaves the document in the state the Persona editor would leave it in, and
 * {@link #toAsset()} therefore never has anything to correct:
 * <ul>
 *   <li><b>Segments never have gaps</b> — every segment edit ends in {@link #collapse}
 *       ({@code FAnimTrack::CollapseAnimSegments}): sorted by start, the first at 0, each butted
 *       against the end of the one before. Dragging one past its neighbour reorders them.</li>
 *   <li><b>The length is derived</b>: the furthest segment end across every slot. Sections and
 *       notifies past it are clamped by {@link #toAsset()}, not refused here.</li>
 *   <li><b>Sections</b>: sorted by time, the first at 0, names unique, the last never deleted,
 *       deleting one unlinks it, renaming one <i>relinks</i> it (§9-13).</li>
 * </ul>
 *
 * <p>Segments, slots and sections are mutable objects rather than records so the timeline can
 * select them by identity and drag them without a rebuild — the same reason {@link ClipDocument}'s
 * notifies are.
 */
public final class MontageDocument implements NotifyDocument {

    public static final String EDITOR_TAG = "esEditor";
    public static final float TIME_EPSILON = 1e-4f;

    // ------------------------------------------------------------------ nested types

    /** A stretch of one clip on a slot — {@link MontageSegment}, mutable through the document. */
    public static final class Segment {
        private String clipRef;
        private float startPos;
        private float animStart;
        private float animEnd;
        private float playRate = 1f;
        private int loopCount = 1;

        private Segment(String clipRef, float startPos, float animStart, float animEnd, float playRate, int loopCount) {
            this.clipRef = clipRef;
            this.startPos = startPos;
            this.animStart = animStart;
            this.animEnd = animEnd;
            this.playRate = playRate;
            this.loopCount = loopCount;
        }

        public String clipRef() { return clipRef; }
        public float startPos() { return startPos; }
        public float animStart() { return animStart; }
        public float animEnd() { return animEnd; }
        public float playRate() { return playRate; }
        public int loopCount() { return loopCount; }

        /** The asset form, which is also where the length arithmetic lives. */
        public MontageSegment toSegment() {
            return new MontageSegment(clipRef, startPos, animStart, animEnd, playRate, loopCount);
        }

        public float length() { return MontageSegment.lengthOf(animStart, animEnd, playRate, loopCount); }
        public float endPos() { return startPos + length(); }

        Segment copy() {
            return new Segment(clipRef, startPos, animStart, animEnd, playRate, loopCount);
        }
    }

    /** One slot's row of segments — {@link MontageSlotTrack}. */
    public static final class Slot {
        private String name;
        private final List<Segment> segments = new ArrayList<>();

        private Slot(String name) {
            this.name = name;
        }

        public String name() { return name; }
        /** Live view, in track order. */
        public List<Segment> segments() { return segments; }

        public float length() {
            float end = 0f;
            for (Segment segment : segments) {
                end = Math.max(end, segment.endPos());
            }
            return end;
        }
    }

    /** A named point playback can jump to and chain from — {@link MontageSection}. */
    public static final class Section {
        private String name;
        private float time;
        private String next;

        private Section(String name, float time, String next) {
            this.name = name;
            this.time = time;
            this.next = next;
        }

        public String name() { return name; }
        public float time() { return time; }
        /** The section played after this one, or empty for none. */
        public String next() { return next; }
        public boolean hasNext() { return !next.isEmpty(); }
    }

    // ------------------------------------------------------------------ state

    private String name;
    private String group = Montage.DEFAULT_GROUP;
    private final List<Slot> slots = new ArrayList<>();
    private final List<Section> sections = new ArrayList<>();
    private MontageBlend blendIn = MontageBlend.DEFAULT;
    private MontageBlend blendOut = MontageBlend.DEFAULT;
    private float blendOutTriggerTime = Montage.BLEND_OUT_TRIGGER_DEFAULT;
    private boolean autoBlendOut = true;
    private String syncGroup = "";
    private int syncSlotIndex;
    /** The montage's own notify tracks — the edits live on {@link NotifyList}, shared with the clip document. */
    private final NotifyList notifyLanes = new NotifyList(this::touch);

    // editor-only, saved in the esEditor segment: the subject (a Source Model or a Prefab), the
    // skeleton the montage is authored for when that is not the subject's own, and the slot
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    private String previewSkeletonRef = "";
    private String previewSlot = "";
    /** What a pre-subject file recorded under {@code previewMesh}; read for migration, never written. */
    private String legacyPreviewMeshRef = "";

    /** Bumped by every mutation; {@link #toAsset()} rebuilds only when it moved. */
    private int version;
    @Nullable
    private Montage cachedAsset;
    private int cachedVersion = -1;

    private MontageDocument(String name) {
        this.name = name;
    }

    // ------------------------------------------------------------------ construction

    public static MontageDocument fromAsset(Montage montage) {
        MontageDocument doc = new MontageDocument(montage.name());
        doc.group = montage.group();
        for (int s = 0; s < montage.slotTrackCount(); s++) {
            MontageSlotTrack track = montage.slotTrack(s);
            Slot slot = new Slot(track.slot());
            for (MontageSegment segment : track.segments()) {
                slot.segments.add(new Segment(segment.clipName(), segment.startPos(), segment.animStart(),
                        segment.animEnd(), segment.playRate(), segment.loopCount()));
            }
            doc.slots.add(slot);
        }
        for (int i = 0; i < montage.sectionCount(); i++) {
            MontageSection section = montage.section(i);
            doc.sections.add(new Section(section.name(), section.time(), section.next()));
        }
        doc.blendIn = montage.blendIn();
        doc.blendOut = montage.blendOut();
        doc.blendOutTriggerTime = montage.blendOutTriggerTime();
        doc.autoBlendOut = montage.enableAutoBlendOut();
        doc.syncGroup = montage.syncGroup();
        doc.syncSlotIndex = montage.syncSlotIndex();
        for (int n = 0; n < montage.notifyCount(); n++) {
            doc.notifyLanes.addFromEvent(montage.notify(n));
        }
        doc.notifyLanes.setTracks(montage.notifyTracks());
        doc.ensureSlot();
        doc.ensureStartingSection();
        return doc;
    }

    /** An empty document: one default slot with nothing on it, one section at 0. */
    public static MontageDocument empty(String name) {
        MontageDocument doc = new MontageDocument(name);
        doc.ensureSlot();
        doc.ensureStartingSection();
        return doc;
    }

    /**
     * The immutable asset this document currently describes. Cached: the same document at the
     * same {@link #version()} hands back the <b>same instance</b>, which is what lets the preview
     * tell "did anything change" with an identity comparison.
     */
    public Montage toAsset() {
        if (cachedAsset != null && cachedVersion == version) {
            return cachedAsset;
        }
        List<MontageSlotTrack> tracks = new ArrayList<>(slots.size());
        for (Slot slot : slots) {
            List<MontageSegment> segments = new ArrayList<>(slot.segments.size());
            for (Segment segment : slot.segments) {
                segments.add(segment.toSegment());
            }
            tracks.add(new MontageSlotTrack(slot.name, segments));
        }
        List<MontageSection> built = new ArrayList<>(sections.size());
        for (Section section : sections) {
            built.add(new MontageSection(section.name, section.time, section.next));
        }
        float length = duration();
        NotifyEvent[] events = notifyLanes.toEvents(length);
        cachedAsset = new Montage(name, group, tracks, built, blendIn, blendOut, blendOutTriggerTime,
                autoBlendOut, syncGroup, syncSlotIndex, events, notifyLanes.toTracks());
        cachedVersion = version;
        return cachedAsset;
    }

    // ------------------------------------------------------------------ TimelineDocument

    /** Derived: the furthest segment end across every slot. 0 for a montage with nothing on it. */
    @Override
    public float duration() {
        float end = 0f;
        for (Slot slot : slots) {
            end = Math.max(end, slot.length());
        }
        return end;
    }

    @Override
    public int version() {
        return version;
    }

    private void touch() {
        version++;
    }

    // ------------------------------------------------------------------ identity and blends

    public String name() { return name; }

    public void setName(String value) {
        String next = value == null || value.isEmpty() ? "Montage" : value;
        if (next.equals(name)) return;
        name = next;
        touch();
    }

    public String group() { return group; }

    public void setGroup(String value) {
        String next = value == null || value.isEmpty() ? Montage.DEFAULT_GROUP : value;
        if (next.equals(group)) return;
        group = next;
        touch();
    }

    public MontageBlend blendIn() { return blendIn; }

    public void setBlendIn(MontageBlend value) {
        if (value == null || value.equals(blendIn)) return;
        blendIn = value;
        touch();
    }

    public MontageBlend blendOut() { return blendOut; }

    public void setBlendOut(MontageBlend value) {
        if (value == null || value.equals(blendOut)) return;
        blendOut = value;
        touch();
    }

    public float blendOutTriggerTime() { return blendOutTriggerTime; }

    /** Negative means "the blend-out time"; anything else is seconds before the end. */
    public void setBlendOutTriggerTime(float value) {
        float next = Float.isNaN(value) || value < 0f ? Montage.BLEND_OUT_TRIGGER_DEFAULT : value;
        if (next == blendOutTriggerTime) return;
        blendOutTriggerTime = next;
        touch();
    }

    public boolean autoBlendOut() { return autoBlendOut; }

    public void setAutoBlendOut(boolean value) {
        if (value == autoBlendOut) return;
        autoBlendOut = value;
        touch();
    }

    public String syncGroup() { return syncGroup; }

    public void setSyncGroup(String value) {
        String next = value == null ? "" : value;
        if (next.equals(syncGroup)) return;
        syncGroup = next;
        touch();
    }

    public int syncSlotIndex() { return syncSlotIndex; }

    // ------------------------------------------------------------------ preview (editor-only)

    public PreviewSubject previewSubject() { return previewSubject; }

    /** The bare mesh a file from before the subject existed named, or {@code ""} — see {@code PreviewSubjects.forLegacyMesh}. */
    public String legacyPreviewMeshRef() { return legacyPreviewMeshRef; }

    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        PreviewSubject next = subject == null ? PreviewSubject.NONE : subject;
        if (next.equals(previewSubject)) return;
        previewSubject = next;
        touch();
    }

    public String previewSkeletonRef() { return previewSkeletonRef; }

    public void setPreviewSkeletonRef(@Nullable String ref) {
        String next = ref == null ? "" : ref;
        if (next.equals(previewSkeletonRef)) return;
        previewSkeletonRef = next;
        touch();
    }

    /** What the montage did not carry — opening a tab is not an edit. Does not touch. */
    public void setPreviewIfUnset(@Nullable PreviewSubject subject, @Nullable String skeletonRef) {
        if (previewSubject.isEmpty() && subject != null) {
            previewSubject = subject;
        }
        if (previewSkeletonRef.isEmpty()) {
            previewSkeletonRef = skeletonRef == null ? "" : skeletonRef;
        }
    }

    /** The slot the preview graph listens on — Persona's "Preview Slot"; the first slot when unset. */
    public String previewSlot() {
        if (!previewSlot.isEmpty() && slotNamed(previewSlot) != null) {
            return previewSlot;
        }
        return slots.isEmpty() ? MontageSlotTrack.DEFAULT_SLOT : slots.get(0).name;
    }

    public void setPreviewSlot(@Nullable String slot) {
        String next = slot == null ? "" : slot;
        if (next.equals(previewSlot)) return;
        previewSlot = next;
        touch();
    }

    // ------------------------------------------------------------------ slots

    /** Live view, in row order. Never empty: a montage always has a slot to drop a clip on. */
    public List<Slot> slots() { return slots; }

    @Nullable
    public Slot slotNamed(String name) {
        for (Slot slot : slots) {
            if (slot.name.equals(name)) {
                return slot;
            }
        }
        return null;
    }

    @Nullable
    private Slot slotOf(Segment segment) {
        for (Slot slot : slots) {
            if (slot.segments.contains(segment)) {
                return slot;
            }
        }
        return null;
    }

    /** A new, empty slot with a name nothing else has — Persona's "New Slot". */
    public Slot addSlot(@Nullable String wanted) {
        Slot slot = new Slot(uniqueSlotName(wanted == null || wanted.isEmpty() ? "Slot" : wanted));
        slots.add(slot);
        touch();
        return slot;
    }

    /** Refused for the last slot: a montage always has one. */
    public boolean removeSlot(Slot slot) {
        if (slots.size() <= 1 || !slots.remove(slot)) {
            return false;
        }
        clampToLength();
        touch();
        return true;
    }

    /** Persona's "Duplicate Slot": the same segments on a new slot, named after this one. */
    public Slot duplicateSlot(Slot slot) {
        Slot copy = new Slot(uniqueSlotName(slot.name + " Copy"));
        for (Segment segment : slot.segments) {
            copy.segments.add(segment.copy());
        }
        slots.add(slots.indexOf(slot) + 1, copy);
        touch();
        return copy;
    }

    /** Renames; refused for an empty or taken name. The preview slot follows. */
    public boolean renameSlot(Slot slot, String name) {
        if (name == null || name.isEmpty() || name.equals(slot.name)) {
            return false;
        }
        if (slotNamed(name) != null) {
            return false;
        }
        if (previewSlot.equals(slot.name)) {
            previewSlot = name;
        }
        slot.name = name;
        touch();
        return true;
    }

    private String uniqueSlotName(String base) {
        String candidate = base;
        for (int i = 2; slotNamed(candidate) != null; i++) {
            candidate = base + " " + i;
        }
        return candidate;
    }

    private void ensureSlot() {
        if (slots.isEmpty()) {
            slots.add(new Slot(MontageSlotTrack.DEFAULT_SLOT));
        }
    }

    // ------------------------------------------------------------------ segments

    /**
     * Drops a clip onto a slot at a track position — the whole clip once, at rate 1. It lands
     * where the collapse puts it: after whichever segment ends before {@code atTrackPos}.
     */
    public Segment addSegment(Slot slot, String clipRef, float clipDuration, float atTrackPos) {
        float duration = Math.max(TIME_EPSILON, clipDuration);
        Segment segment = new Segment(clipRef, Math.max(0f, atTrackPos), 0f, duration, 1f, 1);
        slot.segments.add(segment);
        collapse(slot);
        clampToLength();
        touch();
        return segment;
    }

    public boolean removeSegment(Segment segment) {
        Slot slot = slotOf(segment);
        if (slot == null || !slot.segments.remove(segment)) {
            return false;
        }
        collapse(slot);
        clampToLength();
        touch();
        return true;
    }

    /**
     * A drag: the requested start, then the collapse decides the order. ⚠️ Not clamped before the
     * sort — a block dragged left of the first one asks for a negative start, and that is exactly
     * what puts it first; the collapse pins it to 0 afterwards.
     */
    public void moveSegment(Segment segment, float startPos) {
        Slot slot = slotOf(segment);
        if (slot == null || Float.isNaN(startPos) || startPos == segment.startPos) {
            return;
        }
        segment.startPos = startPos;
        collapse(slot);
        clampToLength();
        touch();
    }

    /** Another clip in the same place, its whole length. */
    public void setSegmentClip(Segment segment, String clipRef, float clipDuration) {
        Slot slot = slotOf(segment);
        if (slot == null) {
            return;
        }
        segment.clipRef = clipRef == null ? "" : clipRef;
        segment.animStart = 0f;
        segment.animEnd = Math.max(TIME_EPSILON, clipDuration);
        collapse(slot);
        clampToLength();
        touch();
    }

    /** The clip range the segment plays; refused when it would be empty or negative. */
    public boolean setSegmentRange(Segment segment, float animStart, float animEnd) {
        Slot slot = slotOf(segment);
        float start = Math.max(0f, animStart);
        if (slot == null || Float.isNaN(animEnd) || animEnd < start + TIME_EPSILON) {
            return false;
        }
        if (start == segment.animStart && animEnd == segment.animEnd) {
            return true;
        }
        segment.animStart = start;
        segment.animEnd = animEnd;
        collapse(slot);
        clampToLength();
        touch();
        return true;
    }

    /** Negative plays the clip backwards; a rate of about zero reads as 1, like the asset's. */
    public void setSegmentPlayRate(Segment segment, float playRate) {
        Slot slot = slotOf(segment);
        if (slot == null || Float.isNaN(playRate) || playRate == segment.playRate) {
            return;
        }
        segment.playRate = playRate;
        collapse(slot);
        clampToLength();
        touch();
    }

    public void setSegmentLoopCount(Segment segment, int loopCount) {
        Slot slot = slotOf(segment);
        int laps = Math.max(1, loopCount);
        if (slot == null || laps == segment.loopCount) {
            return;
        }
        segment.loopCount = laps;
        collapse(slot);
        clampToLength();
        touch();
    }

    /** Persona's "Reset Segment Length": the clip's whole range again. */
    public void resetSegmentLength(Segment segment, float clipDuration) {
        setSegmentRange(segment, 0f, Math.max(TIME_EPSILON, clipDuration));
    }

    /**
     * {@code FAnimModel_AnimMontage::ClampToEndTime}: sections and notifies past the new end are
     * pulled back to it.
     *
     * <p>⚠️ Done <b>here</b>, when the length changes, and not left to {@link Montage}'s
     * constructor. The constructor clamps too — it has to, an asset cannot describe something
     * after its own end — but it is only reached on the way to disk, so a montage whose segments
     * got shorter would go on showing a section at 1.5 s in a 1 s montage and then silently
     * rewrite it to 1 s the moment the author pressed Save.
     */
    private void clampToLength() {
        float end = duration();
        for (Section section : sections) {
            if (section.time > end) {
                section.time = end;
            }
        }
        // ⚠️ Over a copy: move() re-sorts the live list, and the second notify past the end would
        // have been the iterator's ConcurrentModificationException. A state is pulled back whole
        // where it fits rather than pinned to the end with no duration left — that would make it
        // a point (BEGIN and no END), the same rule Montage's constructor keeps on the way to disk.
        for (ClipDocument.NotifyItem notify : List.copyOf(notifyLanes.notifies())) {
            float span = Math.min(notify.duration(), end);
            if (notify.time() > end - span) {
                notifyLanes.move(notify, Math.max(0f, end - span));
            }
            if (notify.endTime() > end) {
                notifyLanes.setDuration(notify, Math.max(0f, end - notify.time()));
            }
        }
        sections.sort(Comparator.comparingDouble(Section::time));
    }

    /** {@code FAnimTrack::CollapseAnimSegments}: sorted by start, packed from 0, no gaps. */
    private static void collapse(Slot slot) {
        slot.segments.sort(Comparator.comparingDouble(Segment::startPos));
        float cursor = 0f;
        for (Segment segment : slot.segments) {
            segment.startPos = cursor;
            cursor = segment.endPos();
        }
    }

    // ------------------------------------------------------------------ sections

    /** Live view, in time order. Never empty: the first is always at 0. */
    public List<Section> sections() { return sections; }

    @Nullable
    private Section sectionNamed(String name) {
        for (Section section : sections) {
            if (section.name.equals(name)) {
                return section;
            }
        }
        return null;
    }

    /**
     * {@code UAnimMontage::AddAnimCompositeSection}: a name (or {@code Section<n>}), unique; the
     * section appended before this one gets it as {@code next} if it had none. Sorted afterwards.
     */
    public Section addSection(@Nullable String wanted, float time) {
        String base = wanted == null || wanted.isEmpty() ? "Section" + (sections.size() + 1) : wanted;
        String unique = base;
        for (int i = 2; sectionNamed(unique) != null; i++) {
            unique = base + " " + i;
        }
        Section section = new Section(unique, Math.max(0f, Math.min(time, Math.max(0f, duration()))),
                MontageSection.NONE);
        sections.add(section);
        ensureStartingSection();
        // ⚠️ The section BEFORE this one in time, which is what an author inserting one in the
        // middle means. Unreal links the array-previous entry, and its array is in insertion
        // order; ours is kept sorted, so "the last element" is the latest in time — linking that
        // one makes playback jump backwards from the end of the montage to the new section.
        int index = sections.indexOf(section);
        if (index > 0) {
            Section previous = sections.get(index - 1);
            if (!previous.hasNext()) {
                previous.next = unique;
            }
        }
        touch();
        return section;
    }

    /** Refused for the last section; every link to it is cleared; the new first is pinned to 0. */
    public boolean removeSection(Section section) {
        if (sections.size() <= 1 || !sections.remove(section)) {
            return false;
        }
        for (Section other : sections) {
            if (other.next.equals(section.name)) {
                other.next = MontageSection.NONE;
            }
        }
        ensureStartingSection();
        touch();
        return true;
    }

    /** The first section does not move: it is where the montage starts. */
    public void moveSection(Section section, float time) {
        int index = sections.indexOf(section);
        if (index <= 0) {
            return;
        }
        float at = Math.max(0f, Math.min(time, Math.max(0f, duration())));
        if (at == section.time) {
            return;
        }
        section.time = at;
        ensureStartingSection();
        touch();
    }

    /** Renames and <b>relinks</b>: every {@code next} that named the old name names the new one. */
    public boolean renameSection(Section section, String name) {
        if (name == null || name.isEmpty() || name.equals(section.name) || sectionNamed(name) != null) {
            return false;
        }
        String old = section.name;
        section.name = name;
        for (Section other : sections) {
            if (other.next.equals(old)) {
                other.next = name;
            }
        }
        touch();
        return true;
    }

    /** Empty unlinks; anything else must name a section. */
    public boolean setSectionNext(Section section, @Nullable String next) {
        String wanted = next == null ? "" : next;
        if (!wanted.isEmpty() && sectionNamed(wanted) == null) {
            return false;
        }
        if (wanted.equals(section.next)) {
            return true;
        }
        section.next = wanted;
        touch();
        return true;
    }

    /** Persona's "Create Default": each section leads to the next by time, the last to none. */
    public void linkSectionsInOrder() {
        boolean changed = false;
        for (int i = 0; i < sections.size(); i++) {
            String wanted = i + 1 < sections.size() ? sections.get(i + 1).name : MontageSection.NONE;
            changed |= !wanted.equals(sections.get(i).next);
            sections.get(i).next = wanted;
        }
        if (changed) {
            touch();
        }
    }

    /** Persona's "Clear": no section leads anywhere. */
    public void clearSectionLinks() {
        boolean changed = false;
        for (Section section : sections) {
            changed |= section.hasNext();
            section.next = MontageSection.NONE;
        }
        if (changed) {
            touch();
        }
    }

    /** Wholesale, from an undo snapshot: {@code {name, time, next}} triples. */
    public void replaceSections(List<String[]> names, List<Float> times) {
        sections.clear();
        for (int i = 0; i < names.size(); i++) {
            sections.add(new Section(names.get(i)[0], times.get(i), names.get(i)[1]));
        }
        ensureStartingSection();
        touch();
    }

    /** {@code EnsureStartingSection}: at least {@code Default}; sorted; the first at 0. */
    private void ensureStartingSection() {
        if (sections.isEmpty()) {
            sections.add(new Section(Montage.DEFAULT_SECTION, 0f, MontageSection.NONE));
        }
        sections.sort(Comparator.comparingDouble(Section::time));
        sections.get(0).time = 0f;
    }

    // ------------------------------------------------------------------ notifies (NotifyDocument)

    @Override
    public com.lowdragmc.entitystudio.core.notify.NotifySource notifySource() {
        return com.lowdragmc.entitystudio.core.notify.NotifySource.MONTAGE;
    }

    @Override
    public List<ClipDocument.NotifyItem> notifies() { return notifyLanes.notifies(); }

    @Override
    public List<String> notifyTrackNames() { return notifyLanes.trackNames(); }

    @Override
    public int notifyTrackCount() { return notifyLanes.trackCount(); }

    @Override
    public ClipDocument.NotifyItem addNotify(float time, int track, com.lowdragmc.entitystudio.core.notify.Notify notify) {
        return notifyLanes.add(time, track, notify);
    }

    @Override
    public boolean removeNotify(ClipDocument.NotifyItem notify) { return notifyLanes.remove(notify); }

    @Override
    public void moveNotify(ClipDocument.NotifyItem notify, float time) { notifyLanes.move(notify, time); }

    @Override
    public void setNotifyDuration(ClipDocument.NotifyItem notify, float duration) { notifyLanes.setDuration(notify, duration); }

    @Override
    public void setNotifyTrack(ClipDocument.NotifyItem notify, int track) { notifyLanes.setTrack(notify, track); }

    @Override
    public void replaceNotify(ClipDocument.NotifyItem notify, com.lowdragmc.entitystudio.core.notify.Notify replacement) { notifyLanes.replaceNotify(notify, replacement); }

    @Override
    public void notifyEdited(ClipDocument.NotifyItem notify) { notifyLanes.notifyEdited(notify); }

    @Override
    public boolean relabelNotify(ClipDocument.NotifyItem notify, String label) { return notifyLanes.relabel(notify, label); }

    @Override
    public void setNotifyWeightThreshold(ClipDocument.NotifyItem notify, float threshold) { notifyLanes.setWeightThreshold(notify, threshold); }

    @Override
    public void setNotifyChance(ClipDocument.NotifyItem notify, float chance) { notifyLanes.setChance(notify, chance); }

    @Override
    public void setNotifyDedicatedServer(ClipDocument.NotifyItem notify, boolean on) { notifyLanes.setDedicatedServer(notify, on); }

    @Override
    public void setNotifyFollower(ClipDocument.NotifyItem notify, boolean on) { notifyLanes.setFollower(notify, on); }

    @Override
    public void setNotifyTickType(ClipDocument.NotifyItem notify, NotifyTickType tickType) { notifyLanes.setTickType(notify, tickType); }

    @Override
    public void setNotifyFireInEditor(ClipDocument.NotifyItem notify, boolean on) { notifyLanes.setFireInEditor(notify, on); }

    @Override
    public void setNotifyColor(ClipDocument.NotifyItem notify, int argb) { notifyLanes.setColor(notify, argb); }

    @Override
    public int insertNotifyTrack(int at) { return notifyLanes.insertTrack(at); }

    @Override
    public boolean isNotifyTrackOccupied(int index) { return notifyLanes.isTrackOccupied(index); }

    @Override
    public void renameNotifyTrack(int index, String name) { notifyLanes.renameTrack(index, name); }

    @Override
    @Nullable
    public ClipDocument.NotifyItem notifyById(int id) { return notifyLanes.byId(id); }

    @Override
    public java.util.Set<String> usedNotifyNames() { return notifyLanes.usedNames(); }

    @Override
    public int addNotifyTrack() { return notifyLanes.addTrack(); }

    @Override
    public boolean removeNotifyTrack(int index, boolean withNotifies) { return notifyLanes.removeTrack(index, withNotifies); }

    @Override
    public void replaceNotifies(List<ClipDocument.NotifyItem> snapshot, List<String> trackNames) { notifyLanes.replace(snapshot, trackNames); }

    // ------------------------------------------------------------------ undo snapshots / disk

    /** The whole document as a tag — the asset plus the editor-only segment. What an undo restores. */
    public CompoundTag snapshot() {
        return toFileTag();
    }

    /** Replaces this document's contents in place, so open panels keep their reference to it. */
    public void restore(CompoundTag tag) {
        MontageDocument other = fromFileTag(tag);
        name = other.name;
        group = other.group;
        slots.clear();
        slots.addAll(other.slots);
        sections.clear();
        sections.addAll(other.sections);
        blendIn = other.blendIn;
        blendOut = other.blendOut;
        blendOutTriggerTime = other.blendOutTriggerTime;
        autoBlendOut = other.autoBlendOut;
        syncGroup = other.syncGroup;
        syncSlotIndex = other.syncSlotIndex;
        notifyLanes.copyFrom(other.notifyLanes);
        previewSubject = other.previewSubject;
        previewSkeletonRef = other.previewSkeletonRef;
        previewSlot = other.previewSlot;
        touch();
    }

    /** What the runtime never reads: the preview subject, rig and slot, and an empty notify lane the author added. */
    private CompoundTag editorSegment() {
        CompoundTag tag = new CompoundTag();
        previewSubject.write(tag);
        if (!previewSkeletonRef.isEmpty()) {
            tag.putString("previewSkeleton", previewSkeletonRef);
        }
        if (!previewSlot.isEmpty()) {
            tag.putString("previewSlot", previewSlot);
        }
        return tag;
    }

    private void applyEditorSegment(@Nullable CompoundTag tag) {
        previewSubject = PreviewSubject.read(tag);
        // a pre-subject file's bare mesh: kept for whoever opens the tab to turn into the source it
        // came from (that takes the library), never written back
        legacyPreviewMeshRef = tag == null ? "" : tag.getString("previewMesh");
        previewSkeletonRef = tag == null ? "" : tag.getString("previewSkeleton");
        previewSlot = tag == null ? "" : tag.getString("previewSlot");
        touch();
    }

    /** The tag to put on disk: the asset, plus the editor-only segment beside it. */
    public CompoundTag toFileTag() {
        CompoundTag tag = MontageCodec.write(toAsset());
        tag.put(EDITOR_TAG, editorSegment());
        return tag;
    }

    public static MontageDocument fromFileTag(CompoundTag tag) {
        MontageDocument doc = fromAsset(MontageCodec.read(tag));
        doc.applyEditorSegment(tag.contains(EDITOR_TAG, Tag.TAG_COMPOUND) ? tag.getCompound(EDITOR_TAG) : null);
        return doc;
    }

    /** "2 slots, 5 segments, 3 sections, 1.250s" — for the Details pane's default view. */
    public String summary() {
        int segments = 0;
        for (Slot slot : slots) {
            segments += slot.segments.size();
        }
        return String.format(java.util.Locale.ROOT, "%d slots, %d segments, %d sections, %.3fs",
                slots.size(), segments, sections.size(), duration());
    }

    /** The curve names an author picks from — {@link AlphaBlendOption}'s, as strings. */
    public static List<String> blendOptionNames() {
        List<String> names = new ArrayList<>();
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            names.add(option.name());
        }
        return names;
    }
}
