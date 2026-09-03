package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Details — the right pane. It shows <b>whatever it was handed</b>, and when it has been handed
 * nothing, the focused bone's transform.
 *
 * <h2>⚠️ It no longer reads a selection</h2>
 *
 * <p>The previous version asked {@code ClipEditorState} what was selected and built rows for it,
 * which meant this class had to know about every kind of thing that could be selected, and every
 * kind of thing had to agree on one selection model. Photon's seam replaces it:
 * {@code ClipTimelineContext.inspectProperty} — whoever selects something says what to show, and
 * this pane shows it. A notify pushes notify rows, a keyframe pushes key rows, and neither is
 * mentioned anywhere in this file.
 *
 * <h2>The default: the focused bone</h2>
 *
 * <p>Selecting a bone in the Skeleton Tree and getting an empty Details pane was complaint 7, and it
 * was a fair one — the pane is where a transform belongs, it is where Unreal shows one, and without
 * it there is no way to type a pose at all. So with nothing pushed, this shows the focused joint's
 * <b>live local pose</b>: position, rotation in euler degrees, scale, refreshed every tick.
 *
 * <p>Writing one moves the bone, exactly as dragging the gizmo does — both go through
 * {@link JointPoseHandle}, which is the object these rows are drawn from. There is no mode to arm:
 * see {@link ClipRecorder}.
 */
public class ClipDetailsPanel extends UIElement
        implements com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost.Details {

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
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildPending) {
                rebuildPending = false;
                rebuild();
            }
            // ⚠️ The bone rows are drawn straight off the handle's fields, and a configurator row
            // reads the field rather than a getter — so without this the pose shown would be the one
            // from whenever the rows were built, while the character animated underneath them. This
            // is Unreal's UBoneProxy::Tick, and it is only done while the rows are actually on
            // screen: a bone nobody is looking at costs nothing.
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
     * Shows something's own fields. Called by whoever selected it.
     *
     * <p>Rebuilt on the next tick rather than immediately: this is often called from inside a mouse
     * handler on an element the inspector is about to destroy.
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

    /** What is currently pushed, or null — a test hook. */
    @Nullable
    public IConfigurable pushedConfigurable() {
        return pushed;
    }

    /**
     * The object the bone rows are drawn from, or null when they are not being shown — a test hook.
     *
     * <p>Worth being able to ask, because the failure this replaced was invisible from outside: the
     * rows were <i>there</i>, laid out, correct-looking, and reporting the wrong quantity at every
     * frame of the clip. What a test can check is whether the thing behind them reports the bone's
     * pose and whether that pose follows the playhead.
     */
    @Nullable
    public JointPoseHandle boneSubject() {
        return pushed == null ? focusedHandle() : null;
    }

    // ------------------------------------------------------------------ rebuild policy

    private void rebuild() {
        drawnSignature = signature();
        drawnVersion = state.document.version();
        inspector.inspect(pushed != null ? pushed : IConfigurable.create(this::buildDefault));
    }

    /**
     * Two reasons to redraw, and both are needed.
     *
     * <ul>
     *   <li><b>What is being shown changed</b> — different rows entirely.</li>
     *   <li><b>The document changed and it was not this panel that changed it</b> — same rows, stale
     *       numbers. Dragging a key in the timeline moves its time, and a {@code NumberConfigurator}
     *       reads its supplier once at build time and never again, so the Time row would go on
     *       reporting where the key used to be.</li>
     * </ul>
     *
     * <p>The second condition excludes this panel's own rows deliberately: they commit on every
     * keystroke, and rebuilding mid-word destroys the field being typed into. See
     * {@link ClipEditorView#editRow}.
     */
    public void refresh() {
        if (!java.util.Objects.equals(drawnSignature, signature())) {
            rebuildPending = true;
            return;
        }
        int version = state.document.version();
        if (version != drawnVersion && version != view.lastRowEditVersion()) {
            rebuildPending = true;
        }
    }

    /**
     * Whether the rows on screen describe the document as it is right now — used by the client
     * autotest harness.
     *
     * <p>Worth being able to ask: these rows read their suppliers once, so "the panel is showing the
     * wrong number" is a state the panel itself cannot see, and it looks exactly like a panel
     * showing the right one.
     */
    public boolean isUpToDate() {
        return !rebuildPending && drawnVersion == state.document.version()
                && java.util.Objects.equals(drawnSignature, signature());
    }

    /**
     * ⚠️ The playhead is deliberately NOT part of it.
     *
     * <p>The bone rows are drawn from a live {@link JointPoseHandle}, and the values in it are pulled
     * from the rig every tick (see the tick listener), so scrubbing needs no rebuild — the rows
     * follow on their own. Putting the frame in here instead would tear the rows down and build them
     * again sixty times a second during playback, destroying whichever field was being typed into
     * every time it did.
     *
     * <p>The handle's identity <b>is</b> in it: the recorder makes a new one whenever the focused
     * joint or the previewed rig changes, and rows pointing at the previous one would go on reporting
     * a bone of a model that is no longer in the viewport.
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
     * The focused bone: <b>where it is</b>, and the two buttons that resolve a pose.
     *
     * <p>⚠️ <b>The pose, not the correction.</b> This used to show the joint's {@link BonePose} — the
     * un-keyed additive offset — which reads {@code 0,0,0 / 0,0,0 / 1,1,1} on a clip that is plainly
     * animating, because that is what "no correction yet" is. Unreal shows the bone's local
     * transform here and computes the correction only when Key is pressed
     * ({@code BoneProxy.cpp:52-105}, {@code AnimPreviewInstance.cpp:339-403}); so does this now.
     *
     * <p>The object drawn is {@link JointPoseHandle} — the very thing the gizmo drags. One object,
     * no copying back, and a number typed here does exactly what dragging the bone there does.
     */
    private void buildDefault(com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group) {
        // ⚠️ ONE row, not a "Bone" header with a "Joint <name>" row under it. Two lines said the
        // same thing twice and the first of them carried no information at all.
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

        handle.refreshFromRig();   // so the rows are right on their very first frame, not one late
        handle.buildConfigurator(group);
        if (!state.writable) {
            // the numbers are worth seeing on a cache clip; the writes are refused by the handle
            // itself, and this says so rather than leaving a row that silently does nothing
            group.addConfigurator(readOnlyRow("es.clip.details.bone", "es.clip.details.read_only"));
            return;
        }

        group.addConfigurator(new ButtonConfigurator("es.clip.key", "es.clip.key.button",
                button -> view.keyPosedBones()));
        group.addConfigurator(new ButtonConfigurator("es.clip.key.reset", "es.clip.key.reset.button",
                button -> recorder.resetPosed()));
    }

    // ------------------------------------------------------------------ small helpers

    /**
     * A labelled row that only reports.
     *
     * <p>⚠️ The value label needs {@code adaptiveWidth} and a vertical alignment of its own.
     * {@link Configurator} gives its NAME both ({@code Configurator:68-73}) and the inline container
     * is {@code flex(1)}, so a bare Label handed to it is stretched across the row and draws its
     * text at the top-left of that box, beside a name centred in 14 pixels.
     *
     * @param value a literal when it names something (a joint), a lang key when it is a sentence
     */
    private static Configurator readOnlyRow(String nameKey, String value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.setValue(value.startsWith("es.clip.")
                ? Component.translatable(value) : Component.literal(value));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(true)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        label.layout(l -> l.height(14));
        row.addInlineChild(label);
        return row;
    }
}
