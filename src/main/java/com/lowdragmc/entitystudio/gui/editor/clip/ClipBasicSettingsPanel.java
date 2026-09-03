package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;

/**
 * Basic Settings — the left column's first tab, Unreal's Details-on-the-asset for an animation.
 *
 * <p>The rows fall into two kinds and the split is the point: <b>the clip's own properties</b>
 * (name, loop, padding) are edits and go through the undo stack, while <b>preview and timeline
 * settings</b> (which model to pose it on, frame rate, snapping) belong to this view and are
 * written nowhere. See {@link ClipPreviewSource} for why the preview model in particular is not
 * allowed anywhere near the asset.
 */
public class ClipBasicSettingsPanel extends UIElement {

    private final ClipEditorState state;
    private final ClipEditorView view;
    private final Inspector inspector = new Inspector();
    /**
     * Rebuilds happen on the tick, never inside a configurator's own change callback.
     *
     * <p>Re-inspecting from inside that callback detaches the widget still on the dispatch stack,
     * and ModularUI goes on pointing {@code focusedElement} at the detached one — every later
     * keystroke is then swallowed with nothing reported. The blueprint editor learned this the
     * same way.
     */
    private boolean rebuildPending;
    /** Document version the rows were built from — see {@link #refresh}. */
    private int drawnVersion = -1;

    public ClipBasicSettingsPanel(ClipEditorState state, ClipEditorView view) {
        this.state = state;
        this.view = view;
        addClass("es-clip-basic-settings");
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

    private void rebuild() {
        drawnVersion = state.document.version();
        inspector.inspect(build());
    }

    /**
     * Rebuilds only when the document changed and it was <b>not</b> one of these rows that changed
     * it — the Duration row in particular follows the content, so a keyframe dragged past the end
     * of the clip moves it. Rebuilding on a row's own edit would tear down the field mid-keystroke;
     * see {@link ClipEditorView#editRow}.
     */
    public void refresh() {
        int version = state.document.version();
        if (version != drawnVersion && version != view.lastRowEditVersion()) {
            rebuildPending = true;
        }
    }

    private IConfigurable build() {
        ClipDocument document = state.document;
        return IConfigurable.create(group -> {
            // Clip properties: only offered when they can actually be written. A greyed-out row
            // that looks like a control is a worse answer than not showing one — the read-only
            // summary below says what the clip is, which is all a cache asset can honestly offer.
            if (state.writable) {
                group.addConfigurator(new StringConfigurator("es.clip.name",
                        document::name,
                        value -> view.editRow("es.clip.edit.rename", () -> document.setName(value)),
                        document.name(), false));

                BooleanConfigurator loop = new BooleanConfigurator("es.clip.loop",
                        document::loop,
                        value -> view.editRow("es.clip.edit.loop", () -> document.setLoop(value)),
                        document.loop(), false);
                loop.setTips(Component.translatable("es.clip.loop.tips"));
                group.addConfigurator(loop);

                BooleanConfigurator rootMotion = new BooleanConfigurator("es.clip.root_motion",
                        document::enableRootMotion,
                        value -> view.editRow("es.clip.edit.root_motion", () -> document.setEnableRootMotion(value)),
                        document.enableRootMotion(), false);
                rootMotion.setTips(Component.translatable("es.clip.root_motion.tips"));
                group.addConfigurator(rootMotion);

                // Reads the EFFECTIVE duration and writes the authored floor. Typing a value below
                // the content is not refused, it simply does not take: the row snaps back on the
                // next rebuild, which is the honest way to show "the keys decide this".
                NumberConfigurator duration = new NumberConfigurator("es.clip.duration",
                        document::duration,
                        value -> view.editRow("es.clip.edit.duration",
                                () -> document.setAuthoredDuration(value.floatValue())),
                        document.duration(), false);
                duration.setRange(ClipDocument.MIN_DURATION, Float.MAX_VALUE);
                duration.setTips(Component.translatable("es.clip.duration.tips"));
                group.addConfigurator(duration);
            } else {
                group.addConfigurator(readOnlyRow("es.clip.name", document::name));
                group.addConfigurator(readOnlyRow("es.clip.duration",
                        () -> String.format(java.util.Locale.ROOT, "%.3fs", document.duration())));
                group.addConfigurator(readOnlyRow("es.clip.loop",
                        () -> String.valueOf(document.loop())));
                group.addConfigurator(readOnlyRow("es.clip.root_motion",
                        () -> String.valueOf(document.enableRootMotion())));
            }
            group.addConfigurator(readOnlyRow("es.clip.summary", this::summary));

            // --- view settings: not the clip's, written nowhere, available read-only or not
            //
            // ⚠️ TWO references, not one imported file. Unreal has one because a USkeletalMesh
            // carries its own USkeleton; ours are separate assets, so a mesh with no rig and a rig
            // with no mesh are both ordinary things to have imported.
            group.addConfigurator(new AssetRefConfigurator<>("es.clip.preview_mesh",
                    state::previewMeshRef,
                    state::setPreviewMeshRef,
                    MeshResource.INSTANCE, com.lowdragmc.entitystudio.core.mesh.Mesh.class,
                    ref -> Icons.MESH));
            group.addConfigurator(new AssetRefConfigurator<>("es.clip.preview_skeleton",
                    state::previewSkeletonRef,
                    state::setPreviewSkeletonRef,
                    SkeletonResource.INSTANCE, com.lowdragmc.entitystudio.core.skeleton.Skeleton.class,
                    ref -> Icons.MODEL));

            // ⚠️ Kept, and renamed to say what it does. The panel infers both references on its own
            // when the tab opens; once either has been set by hand there is otherwise no way back to
            // that answer, and "Detect / Auto" said nothing about which direction it went.
            ButtonConfigurator autoDetect = new ButtonConfigurator("es.clip.preview_auto",
                    "es.clip.preview_auto.button",
                    button -> state.setPreviewRig(
                            ClipPreviewSource.infer(view.assetPath(), document.toAsset())));
            autoDetect.setTips(Component.translatable("es.clip.preview_auto.tips"));
            group.addConfigurator(autoDetect);

            NumberConfigurator frameRate = new NumberConfigurator("es.clip.frame_rate",
                    state::frameRate,
                    value -> state.setFrameRate(value.intValue()),
                    state.frameRate(), false);
            frameRate.setRange(1, 240);
            frameRate.setTips(Component.translatable("es.clip.frame_rate.tips"));
            group.addConfigurator(frameRate);

            // ⚠️ forceUpdate, unlike every other row here. This is the SAME setting as the toggle on
            // the timeline's transport bar — one field on ClipEditorState, two controls — and a
            // checkbox that reads its supplier once at build time shows whatever it was when the tab
            // opened while the timeline's toggle says the opposite. The rows above are deliberately
            // not force-updated because they are typed into, and re-reading a text field mid-word
            // destroys what is being typed; a checkbox has nothing to lose.
            BooleanConfigurator snap = new BooleanConfigurator("es.clip.snap",
                    state::snapToFrames,
                    state::setSnapToFrames,
                    state.snapToFrames(), true);
            snap.setTips(Component.translatable("es.clip.snap.tips"));
            snap.setId("es_clip_snap_setting");   // so a test can read what this row is showing
            group.addConfigurator(snap);

            // ⚠️ No record checkbox here any more. It used to be the ONLY way into record mode,
            // three tabs away from the bone it records — which is why the viewport gizmo looked
            // broken. It now lives on the Additive Layer Track row that does the recording, where
            // Photon and Unreal both put it.
        });
    }

    /**
     * A labelled row that only reports — no control, so nothing looks editable that is not.
     *
     * <p>⚠️ The value label needs {@code adaptiveWidth} and a vertical alignment of its own.
     * {@link Configurator} gives its NAME both ({@code Configurator:68-73}) and the inline container
     * is {@code flex(1)}, so a bare Label handed to it is stretched across the row and draws its
     * text at the top-left of that box — beside a name that is centred in 14 pixels. That is the
     * whole of "the text is not centred".
     */
    private static Configurator readOnlyRow(String nameKey, java.util.function.Supplier<String> value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(
                () -> Component.literal(value.get())));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(true)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        label.layout(l -> l.height(14));
        row.addInlineChild(label);
        return row;
    }

    /** "25 joints, 74 keys" — what the read-only view is mostly for. */
    private String summary() {
        int keys = 0;
        for (ClipDocument.Channel channel : state.document.channels()) {
            keys += channel.keyCount();
        }
        return state.document.animatedJoints().size() + " joints, " + keys + " keys, "
                + state.document.notifies().size() + " notifies";
    }
}
