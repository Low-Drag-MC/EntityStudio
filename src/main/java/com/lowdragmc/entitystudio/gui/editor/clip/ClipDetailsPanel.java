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
     * <p>⚠️ The bone rows are NOT in it, and must not be: they are a live {@link BonePose} object,
     * so LDLib2 reads and writes the same fields the gizmo does. Rebuilding while one is being typed
     * into would destroy the field mid-word, and there is nothing to gain — the values are never
     * stale.
     */
    private String signature() {
        if (pushed != null) {
            return "pushed:" + System.identityHashCode(pushed);
        }
        return "joint:" + state.focusedJoint();
    }

    // ------------------------------------------------------------------ the default view

    /**
     * The focused bone: its un-keyed {@link BonePose}, and the two buttons that resolve it.
     *
     * <p>⚠️ <b>The pose object itself, not nine hand-rolled number rows.</b> {@link BonePose} is
     * {@code @Configurable}, so LDLib2 draws the same three-component offset / rotation / scale
     * widgets every other transform in this editor gets, and the fields it writes are the ones the
     * gizmo writes — one object, no copying back, nothing to go stale. The previous version built
     * nine separate {@code NumberConfigurator}s out of a snapshot, which is both uglier than the
     * editor's own transform panel and a second answer to "where is this bone".
     */
    private void buildDefault(com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group) {
        String joint = state.focusedJoint();
        group.addConfigurator(header("es.clip.details.bone"));
        if (joint == null) {
            group.addConfigurator(readOnlyRow("es.clip.details.pick_bone", ""));
            return;
        }
        group.addConfigurator(readOnlyRow("es.clip.details.joint", joint));
        ClipRecorder recorder = view.recorder();
        if (recorder == null || view.preview().skeleton() == null) {
            group.addConfigurator(readOnlyRow("es.clip.details.no_preview", ""));
            return;
        }
        if (!state.writable) {
            group.addConfigurator(readOnlyRow("es.clip.details.read_only", ""));
            return;
        }

        BonePose pose = state.document.posedBone(joint);
        pose.setOnChanged(() -> {
            state.document.posesChanged();
            state.notifyChanged();
        });
        pose.buildConfigurator(group);

        group.addConfigurator(new ButtonConfigurator("es.clip.key", "es.clip.key.button",
                button -> view.keyPosedBones()));
        group.addConfigurator(new ButtonConfigurator("es.clip.key.reset", "es.clip.key.reset.button",
                button -> recorder.resetPosed()));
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
