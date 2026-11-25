package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Objects;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Details — the right pane. It shows whatever it was handed, and when it has been handed nothing, the focused
 * bone's transform.
 *
 * <p>It does not read a selection. An earlier version asked {@code ClipEditorState} what was selected, so this class
 * had to know every kind of selectable thing and they all had to agree on one selection model. Photon's seam
 * replaced that: through {@code ClipTimelineContext.inspectProperty}, whoever selects something says what to show.
 * A notify pushes notify rows, a keyframe pushes key rows, and neither is mentioned in this file.
 *
 * <p>With nothing pushed it shows the focused joint's live local pose: position, rotation in euler degrees, scale,
 * refreshed every tick. An empty pane on selecting a bone in the Skeleton Tree was a fair complaint: the pane is
 * where Unreal shows a transform, and without it there is no way to type a pose at all. Writing one moves the bone
 * exactly as dragging the gizmo does, since both go through {@link JointPoseHandle}, the object these rows are drawn
 * from. There is no mode to arm: see {@link ClipRecorder}.
 */
public class ClipDetailsPanel extends UIElement implements TimelineHost.Details {

    private final ClipEditorState state;
    private final ClipEditorView view;
    private final Inspector inspector = new Inspector();

    /** What was pushed in, or null for the default view. */
    @Nullable
    private IConfigurable pushed;
    /** Identity of what the current rows describe; a change means they are for something else. */
    @Nullable
    private String drawnSignature;
    /** Document version the rows were built from — see {@link #refresh}. */
    private int drawnVersion = -1;

    private boolean rebuildPending;

    public ClipDetailsPanel(ClipEditorState state, ClipEditorView view) {
        this.state = state;
        this.view = view;
        addClass("es-clip-details");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(inspector);
        // Pushed rows (a notify's own fields, a key's Time) edit through the timeline, not ClipEditorView#editRow, so
        // their changes are recognised here as they bubble out: what the rows show is that change. Unmarked, the next
        // playhead step during playback rebuilt the pane after the first keystroke and the rest of the word was lost.
        inspector.addEventListener(Configurator.CHANGE_EVENT, e -> drawnVersion = state.document.version());
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildPending) {
                rebuildPending = false;
                rebuild();
            }
            // The bone rows are drawn straight off the handle's fields (a configurator row reads the field, not a
            // getter), so without this they would show the pose from when they were built while the character
            // animated underneath. Unreal's UBoneProxy::Tick; done only while the rows are on screen, so a bone
            // nobody is looking at costs nothing.
            if (pushed == null) {
                JointPoseHandle handle = focusedHandle();
                if (handle != null) {
                    handle.refreshFromRig();
                }
            }
        });
        rebuild();
        state.addReloadListener(() -> rebuildPending = true);
    }

    // ------------------------------------------------------------------ the seam

    /**
     * Shows something's own fields; called by whoever selected it. Rebuilt on the next tick rather than at once:
     * this is often called from inside a mouse handler on an element the inspector is about to destroy.
     */
    public void inspect(IConfigurable configurable) {
        pushed = configurable;
        rebuildPending = true;
    }

    /** Back to the default view — nothing is selected in the timeline. */
    public void inspectDefault() {
        pushed = null;
        rebuildPending = true;
    }

    // ------------------------------------------------------------------ rebuild policy

    private void rebuild() {
        drawnSignature = signature();
        drawnVersion = state.document.version();
        inspector.inspect(pushed != null ? pushed : IConfigurable.create(this::buildDefault));
    }

    /**
     * Redraws when what is shown changed (different rows), or when the document changed and not through this panel
     * (same rows, stale numbers: a {@code NumberConfigurator} reads its supplier once at build time, so after a key
     * is dragged in the timeline the Time row would go on reporting where it used to be).
     *
     * <p>This panel's own rows are excluded deliberately: they commit on every keystroke, and rebuilding mid-word
     * destroys the field being typed into. See {@link ClipEditorView#editRow} and the change listener in the
     * constructor.
     */
    public void refresh() {
        if (!Objects.equals(drawnSignature, signature())) {
            rebuildPending = true;
            return;
        }
        int version = state.document.version();
        if (version != drawnVersion && version != view.lastRowEditVersion()) {
            rebuildPending = true;
        }
    }

    /**
     * The playhead is deliberately not part of it: the handle's values are pulled from the rig every tick (see the
     * tick listener), so the rows follow scrubbing on their own, and the frame in here would rebuild them many times a
     * second during playback, destroying whichever field was being typed into.
     *
     * <p>The handle's identity is in it: the recorder makes a new one whenever the focused joint or the previewed rig
     * changes, and rows on the previous one would go on reporting a bone of a model no longer in the viewport.
     */
    private String signature() {
        if (pushed != null) {
            return "pushed:" + System.identityHashCode(pushed);
        }
        return "joint:" + state.focusedJoint() + ":" + System.identityHashCode(focusedHandle());
    }

    /** The handle for the focused joint, or null when nothing is focused or nothing is previewed. */
    @Nullable
    private JointPoseHandle focusedHandle() {
        ClipRecorder recorder = view.recorder();
        if (recorder == null || state.focusedJoint() == null) {
            return null;
        }
        JointPoseHandle handle = recorder.handle();
        return handle != null && handle.jointName().equals(state.focusedJoint()) ? handle : null;
    }

    // ------------------------------------------------------------------ the default view

    /**
     * The focused bone: where it is, and the two buttons that resolve a pose.
     *
     * <p>The pose, not the correction: the joint's {@link BonePose} reads {@code 0,0,0 / 0,0,0 / 1,1,1} on a plainly
     * animating clip. As Unreal does ({@code UBoneProxy::Tick}, {@code SetKeyImplementation}), this shows the bone's
     * local transform and computes the correction only when Key is pressed. The object drawn is
     * {@link JointPoseHandle}, the very thing the gizmo drags, so a number typed here does exactly what dragging the
     * bone does, with no copying back.
     */
    private void buildDefault(ConfiguratorGroup group) {
        // One row, not a "Bone" header over a "Joint <name>" row, which said the same thing twice.
        String joint = state.focusedJoint();
        if (joint == null) {
            group.addConfigurator(readOnlyRow("es.clip.details.bone", "es.clip.details.pick_bone"));
            return;
        }
        group.addConfigurator(readOnlyRow("es.clip.details.bone", joint));
        ClipRecorder recorder = view.recorder();
        JointPoseHandle handle = focusedHandle();
        if (recorder == null || handle == null || view.preview().skeleton() == null) {
            group.addConfigurator(readOnlyRow("es.clip.details.bone", "es.clip.details.no_preview"));
            return;
        }

        handle.refreshFromRig(); // so the rows are right on their very first frame, not one late
        handle.buildConfigurator(group);
        if (!state.writable) {
            // the numbers are worth seeing on a cache clip; the writes are refused by the handle
            // itself, and this says so rather than leaving a row that silently does nothing
            group.addConfigurator(readOnlyRow("es.clip.details.bone", "es.clip.details.read_only"));
            return;
        }

        group.addConfigurator(
                new ButtonConfigurator("es.clip.key", "es.clip.key.button", button -> view.keyPosedBones()));
        group.addConfigurator(new ButtonConfigurator(
                "es.clip.key.reset", "es.clip.key.reset.button", button -> recorder.resetPosed()));
    }

    // ------------------------------------------------------------------ small helpers

    /**
     * A labelled row that only reports.
     *
     * <p>The value label needs {@code adaptiveWidth} and a vertical alignment of its own. {@link Configurator} gives
     * only its name label both, and the inline container is {@code flex(1)}, so a bare Label handed to it is
     * stretched across the row and draws its text at the top-left of that box, beside a name centred in 14 pixels.
     *
     * @param value a literal when it names something (a joint), a lang key when it is a sentence
     */
    private static Configurator readOnlyRow(String nameKey, String value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.setValue(value.startsWith("es.clip.") ? Component.translatable(value) : Component.literal(value));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(true)
                .textAlignVertical(Vertical.CENTER));
        label.layout(l -> l.height(14));
        row.addInlineChild(label);
        return row;
    }
}
