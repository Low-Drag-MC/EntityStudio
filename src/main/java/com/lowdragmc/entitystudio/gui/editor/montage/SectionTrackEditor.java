package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The section row: named points the montage's playback jumps between — Persona's section markers,
 * with the {@code next} link chosen in the section's Details rather than in a separate tab
 * (doc 24 §9-15). The label always shows, and says where the section leads:
 * {@code Loop (loop)} points at itself, {@code Intro > Loop} leads on, {@code End} leads nowhere.
 *
 * <p>The rules are the document's ({@link MontageDocument#addSection} and friends): the first
 * section stays at 0, the last cannot be deleted, a rename relinks. This lane only draws and asks.
 */
public class SectionTrackEditor extends PointLaneEditor<MontageDocument.Section> {

    public static final SectionTrackEditor INSTANCE = new SectionTrackEditor();

    /** Amber, like Persona's {@code SectionTimingNodeColor}; not the notify green or the marker blue. */
    private static final int MARKER = 0xFFE0B040;

    private SectionTrackEditor() {
    }

    private static MontageDocument doc(ClipTimelineContext ctx) {
        return MontageEditorState.documentOf(ctx);
    }

    @Override
    protected List<MontageDocument.Section> points(ClipTimelineContext ctx, ClipTrack track) {
        return doc(ctx).sections();
    }

    @Override
    protected float timeOf(MontageDocument.Section point) {
        return point.time();
    }

    @Override
    protected String labelOf(MontageDocument.Section point) {
        if (!point.hasNext()) {
            return point.name();
        }
        return point.next().equals(point.name()) ? point.name() + " (loop)" : point.name() + " > " + point.next();
    }

    @Override
    protected boolean alwaysLabelled() {
        return true;
    }

    /** The name alone — {@link #labelOf} also draws where the section leads. */
    @Override
    protected String copyLabelOf(MontageDocument.Section point) {
        return point.name();
    }

    @Override
    protected MontageDocument.Section addPoint(TimelineDocument document, ClipTrack track, float time) {
        return ((MontageDocument) document).addSection(null, time);
    }

    @Override
    protected void movePoint(TimelineDocument document, MontageDocument.Section point, float time) {
        ((MontageDocument) document).moveSection(point, time);
    }

    @Override
    protected void removePoint(TimelineDocument document, MontageDocument.Section point) {
        ((MontageDocument) document).removeSection(point);
    }

    @Override
    protected int pointColour(ClipTimelineContext ctx, MontageDocument.Section point) {
        return MARKER;
    }

    @Override
    protected String laneId() {
        return "es_montage_lane_section";
    }

    @Override
    protected String headerId() {
        return "es_montage_section_header";
    }

    @Override
    protected String addKey() {
        return "es.montage.edit.add_section";
    }

    @Override
    protected String removeKey() {
        return "es.montage.edit.remove_section";
    }

    @Override
    protected String moveKey() {
        return "es.montage.edit.move_section";
    }

    @Override
    protected String menuAddKey() {
        return "es.montage.menu.add_section";
    }

    @Override
    protected String atKey() {
        return "es.montage.section.at";
    }

    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, MontageDocument.Section section,
                              ConfiguratorGroup group) {
        MontageDocument document = doc(ctx);
        boolean readOnly = !ctx.writable();
        boolean first = document.sections().indexOf(section) == 0;
        // every row through edit(): read-only refused there, and one history entry per change —
        // a rename relinks every section that named this one, which is not a thing to lose to
        // an undo that skips it. ⚠️ The 5th argument is forceUpdate, not read-only.
        group.addConfigurator(new StringConfigurator("es.montage.section.name",
                section::name, value -> edit(ctx, "es.montage.edit.section",
                        () -> document.renameSection(section, value)),
                section.name(), false));
        // forceUpdate: the marker is dragged on the lane, and the row has to follow it
        NumberConfigurator at = new NumberConfigurator("es.montage.section.time",
                section::time, value -> {
                    if (!first) {
                        edit(ctx, "es.montage.edit.section", () -> document.moveSection(section, value.floatValue()));
                    }
                }, section.time(), true);
        at.setRange(0f, Float.MAX_VALUE);
        if (first) {
            at.setTips(Component.translatable("es.montage.section.time.first"));
        }
        group.addConfigurator(at);
        // the link, Persona's "Next Section" combo: none, or any section — itself included, which loops
        List<String> targets = new ArrayList<>();
        targets.add("");
        for (MontageDocument.Section other : document.sections()) {
            targets.add(other.name());
        }
        SelectorConfigurator<String> next = new SelectorConfigurator<>("es.montage.section.next",
                section::next, value -> edit(ctx, "es.montage.edit.section",
                        () -> document.setSectionNext(section, value)),
                section.next(), false, targets,
                name -> name.isEmpty() ? Component.translatable("es.montage.section.next.none").getString() : name);
        next.selector.layout(l -> l.widthPercent(100));
        next.setTips(Component.translatable("es.montage.section.next.tips"));
        group.addConfigurator(next);
    }

    @Override
    protected void relabel(TimelineDocument document, MontageDocument.Section point, String label) {
        ((MontageDocument) document).renameSection(point, label);
    }

    // ---- undo snapshot ----

    private record SectionSnapshot(List<String[]> names, List<Float> times) {
    }

    @Override
    protected Object snapshot(TimelineDocument document) {
        List<String[]> names = new ArrayList<>();
        List<Float> times = new ArrayList<>();
        for (MontageDocument.Section section : ((MontageDocument) document).sections()) {
            names.add(new String[]{section.name(), section.next()});
            times.add(section.time());
        }
        return new SectionSnapshot(names, times);
    }

    @Override
    protected void restore(TimelineDocument document, Object snapshot) {
        SectionSnapshot s = (SectionSnapshot) snapshot;
        ((MontageDocument) document).replaceSections(s.names(), s.times());
    }

    @Override
    protected boolean sameTimes(Object a, Object b) {
        List<Float> x = ((SectionSnapshot) a).times();
        List<Float> y = ((SectionSnapshot) b).times();
        if (x.size() != y.size()) {
            return false;
        }
        for (int i = 0; i < x.size(); i++) {
            if (!x.get(i).equals(y.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** @see PointLaneEditor#selectionOf */
    public static Set<MontageDocument.Section> selectionOf(ClipTrackUIState state) {
        return PointLaneEditor.selectionOf(state);
    }
}
