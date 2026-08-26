package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
 * it there is no way to type a correction at all. So with nothing pushed, this shows the focused
 * joint's <b>live local pose</b>: position, rotation in euler degrees, scale.
 *
 * <p>Those fields are editable only while the timeline is recording, and that is not a limitation
 * being worked around — it is the same rule as the gizmo's. A bone an animation drives takes its
 * transform from the pose; writing one outside record mode would be overwritten on the next frame
 * with nothing said. Inside record mode the value is handed to {@link ClipRecorder} and the
 * recording row keys it, which is what makes it stay.
 */
public class ClipDetailsPanel extends UIElement {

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
     * ⚠️ The frame number is part of it, and only while <b>not</b> recording.
     *
     * <p>The bone rows read the live pose once, at build time — so without this they would go on
     * reporting the pose from whenever the panel was last built while the author scrubbed the clip
     * underneath them. Frames rather than raw seconds so playback rebuilds this at most once per
     * frame instead of once per render.
     *
     * <p>Excluded while recording because that is when the fields are being typed into, and a
     * rebuild mid-word destroys the field. It costs nothing: the record poll refuses to write while
     * the time is moving, so a recording playhead is a stationary one.
     */
    private String signature() {
        if (pushed != null) {
            return "pushed:" + System.identityHashCode(pushed);
        }
        return "joint:" + state.focusedJoint() + ":" + state.isRecording()
                + (state.isRecording() ? "" : ":f" + state.frameOf(state.playhead()));
    }

    // ------------------------------------------------------------------ the default view

    private void buildDefault(com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group) {
        String joint = state.focusedJoint();
        if (joint == null) {
            group.addConfigurator(header("es.clip.details.empty"));
            return;
        }
        ClipRecorder recorder = view.recorder();
        // ⚠️ The joint's POSED local transform, from the recorder — not `ESObject.transform()`.
        // For a bone an animation is driving, that field holds the bone's reference pose and says
        // nothing about where the bone is; the pose is in its world matrix. Showing the field would
        // put a T-pose's numbers in front of an author looking at a running character.
        Vector3f position = new Vector3f();
        Quaternionf rotation = new Quaternionf();
        Vector3f scale = new Vector3f(1f, 1f, 1f);
        boolean posed = recorder != null && recorder.posedLocal(joint, position, rotation, scale);
        group.addConfigurator(header("es.clip.details.bone"));
        group.addConfigurator(readOnlyRow("es.clip.details.joint", joint));
        if (!posed) {
            group.addConfigurator(readOnlyRow("es.clip.details.no_preview", ""));
            return;
        }
        boolean editable = state.writable && state.isRecording();
        if (!editable) {
            // said in as many words rather than left as greyed-out fields nobody can explain
            group.addConfigurator(readOnlyRow("es.clip.details.pose_locked", ""));
        }
        float[] euler = AdditiveBake.quaternionToEuler(rotation);

        for (int i = 0; i < 3; i++) {
            final int axis = i;
            group.addConfigurator(boneRow("es.clip.bone.position." + axisKey(i), position.get(i), editable,
                    value -> {
                        position.setComponent(axis, value);
                        pose(recorder, joint, position, euler, scale);
                    }));
        }
        for (int i = 0; i < 3; i++) {
            final int axis = i;
            group.addConfigurator(boneRow("es.clip.bone.rotation." + eulerKey(i), euler[i], editable,
                    value -> {
                        euler[axis] = value;
                        pose(recorder, joint, position, euler, scale);
                    }));
        }
        for (int i = 0; i < 3; i++) {
            final int axis = i;
            group.addConfigurator(boneRow("es.clip.bone.scale." + axisKey(i), scale.get(i), editable,
                    value -> {
                        scale.setComponent(axis, value);
                        pose(recorder, joint, position, euler, scale);
                    }));
        }
        if (state.writable) {
            group.addConfigurator(new ButtonConfigurator("es.clip.joint.add_track", "es.clip.add",
                    button -> com.lowdragmc.entitystudio.gui.editor.clip.timeline.AdditiveTrackEditor
                            .addJoint(view.timeline(), joint)));
        }
    }

    /**
     * Hands a typed pose to the recorder, exactly as the gizmo hands it a dragged one.
     *
     * <p>Not written into the clip here. One writer — the recording row's poll — because two places
     * keying the same bone is how they come to write different things.
     */
    private void pose(@Nullable ClipRecorder recorder, String joint,
                      Vector3f position, float[] euler, Vector3f scale) {
        if (recorder == null) {
            return;
        }
        recorder.capture(joint, position, AdditiveBake.eulerToQuaternion(euler), scale);
    }

    private NumberConfigurator boneRow(String nameKey, float value, boolean editable,
                                       java.util.function.Consumer<Float> onChanged) {
        return new NumberConfigurator(nameKey, () -> value,
                next -> onChanged.accept(next.floatValue()), value, !editable);
    }

    private static String axisKey(int component) {
        return switch (component) {
            case 0 -> "x";
            case 1 -> "y";
            default -> "z";
        };
    }

    private static String eulerKey(int component) {
        return switch (component) {
            case 0 -> "roll";
            case 1 -> "pitch";
            default -> "yaw";
        };
    }

    // ------------------------------------------------------------------ small helpers

    private static Configurator header(String nameKey) {
        Configurator row = new Configurator(nameKey);
        row.addClass("es-clip-details-header");
        return row;
    }

    private static Configurator readOnlyRow(String nameKey, String value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.setValue(Component.literal(value));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        row.addInlineChild(label);
        return row;
    }
}
