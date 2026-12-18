package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.DetailsRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.*;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * Basic Settings — the left column's first tab, Unreal's Details-on-the-asset for an animation.
 *
 * <p>Two kinds of row. The clip's own properties (name, loop, padding) are edits and go through the undo stack.
 * Preview and timeline settings belong to this view and never reach the clip the game loads: the preview subject
 * and skeleton are kept in the file's editor segment (in the library sidecar for a read-only import), while frame
 * rate and snapping last as long as the tab. See
 * {@link PreviewSubjects} for how the preview subject is inferred when the clip does not say.
 */
public class ClipBasicSettingsPanel extends UIElement {

    private final ClipEditorState state;
    private final ClipEditorView view;
    private final Inspector inspector = new Inspector();
    /**
     * Rebuilds happen on the tick, never inside a configurator's own change callback: re-inspecting there detaches
     * the widget still on the dispatch stack, ModularUI goes on pointing {@code focusedElement} at it, and every
     * later keystroke is swallowed with nothing reported.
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
     * Rebuilds only when the document changed and not through one of these rows. The Duration row in particular
     * follows the content, so a keyframe dragged past the end of the clip moves it; rebuilding on a row's own edit
     * would tear down the field mid-keystroke (see {@link ClipEditorView#editRow}).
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
            // Clip properties: only offered when they can be written. A greyed-out row that looks like a control is
            // worse than none; the read-only summary below says what the clip is, all a cache asset can offer.
            if (state.writable) {
                group.addConfigurator(new StringConfigurator(
                        "es.clip.name",
                        document::name,
                        value -> view.editRow("es.clip.edit.rename", () -> document.setName(value)),
                        document.name(),
                        false));

                BooleanConfigurator loop = new BooleanConfigurator(
                        "es.clip.loop",
                        document::loop,
                        value -> view.editRow("es.clip.edit.loop", () -> document.setLoop(value)),
                        document.loop(),
                        false);
                loop.setTips(Component.translatable("es.clip.loop.tips"));
                group.addConfigurator(loop);

                addRootMotionRows(group, document);

                addAdditiveRows(group, document, view);

                // Reads the effective duration and writes the authored floor. A value below the content is not
                // refused, it simply does not take: the row snaps back on the next rebuild, showing that the keys
                // decide this.
                NumberConfigurator duration = new NumberConfigurator(
                        "es.clip.duration",
                        document::duration,
                        value -> view.editRow(
                                "es.clip.edit.duration", () -> document.setAuthoredDuration(value.floatValue())),
                        document.duration(),
                        false);
                duration.setRange(ClipDocument.MIN_DURATION, Float.MAX_VALUE);
                duration.setTips(Component.translatable("es.clip.duration.tips"));
                group.addConfigurator(duration);
            } else {
                group.addConfigurator(DetailsRows.readOnlyRow("es.clip.name", document::name));
                group.addConfigurator(DetailsRows.readOnlyRow(
                        "es.clip.duration", () -> String.format(Locale.ROOT, "%.3fs", document.duration())));
                group.addConfigurator(DetailsRows.readOnlyRow("es.clip.loop", () -> String.valueOf(document.loop())));
                if (state.importFlagsWritable) {
                    // the two an import keeps for its clips (ImportedClips): saved with the source, so a re-import
                    // writes the clip with them again
                    addRootMotionRows(group, document);
                } else {
                    group.addConfigurator(DetailsRows.readOnlyRow(
                            "es.clip.root_motion", () -> String.valueOf(document.enableRootMotion())));
                    group.addConfigurator(DetailsRows.readOnlyRow(
                            "es.clip.force_root_lock", () -> String.valueOf(document.forceRootLock())));
                }
            }
            group.addConfigurator(DetailsRows.readOnlyRow("es.clip.summary", this::summary));

            // --- view settings: not read by the game, offered read-only or not
            //
            // One subject (a Source Model, whole as imported, or a Prefab, the character as assembled) and, apart
            // from it, the skeleton the clip is authored for when that is not the subject's own: Unreal's
            // PreviewSkeletalMesh beside the asset's Skeleton.
            group.addConfigurator(
                    PreviewRows.subjectRow("es.preview.subject", state::previewSubject, state::setPreviewSubject));
            group.addConfigurator(PreviewRows.skeletonRow(
                    "es.clip.preview_skeleton", state::previewSkeletonRef, state::setPreviewSkeletonRef));

            // The panel infers the subject when the tab opens; once it is set by hand this is the only way back to
            // that answer. (Named for what it does: "Detect / Auto" did not say which way it went.)
            ButtonConfigurator autoDetect = new ButtonConfigurator(
                    "es.clip.preview_auto",
                    "es.clip.preview_auto.button",
                    button -> state.setPreview(
                            PreviewSubjects.infer(view.assetPath(), document.toAsset(), null, ""), ""));
            autoDetect.setTips(Component.translatable("es.clip.preview_auto.tips"));
            group.addConfigurator(autoDetect);

            NumberConfigurator frameRate = new NumberConfigurator(
                    "es.clip.frame_rate",
                    state::frameRate,
                    value -> state.setFrameRate(value.intValue()),
                    state.frameRate(),
                    false);
            frameRate.setRange(1, 240);
            frameRate.setTips(Component.translatable("es.clip.frame_rate.tips"));
            group.addConfigurator(frameRate);

            // forceUpdate, unlike every other row here: the same setting as the toggle on the timeline's transport
            // bar (one field, two controls), and a checkbox reading its supplier once at build time would contradict
            // the timeline's toggle. The rows above are not force-updated because re-reading a text field mid-word
            // destroys what is being typed; a checkbox has nothing to lose.
            BooleanConfigurator snap = new BooleanConfigurator(
                    "es.clip.snap", state::snapToFrames, state::setSnapToFrames, state.snapToFrames(), true);
            snap.setTips(Component.translatable("es.clip.snap.tips"));
            snap.setId("es_clip_snap_setting");
            group.addConfigurator(snap);

            // No record checkbox: there is no record mode any more. When this checkbox was the only way into it,
            // three tabs away from the bone it records, the viewport gizmo looked broken. Keying is the Key button,
            // as in Unreal; ours sits in the viewport header.
        });
    }

    /** Enable Root Motion and Force Root Lock: undoable edits of the document, written by Save. */
    private void addRootMotionRows(ConfiguratorGroup group, ClipDocument document) {
        BooleanConfigurator rootMotion = new BooleanConfigurator(
                "es.clip.root_motion",
                document::enableRootMotion,
                value -> view.editRow("es.clip.edit.root_motion", () -> document.setEnableRootMotion(value)),
                document.enableRootMotion(),
                false);
        rootMotion.setTips(Component.translatable("es.clip.root_motion.tips"));
        rootMotion.setId("es_clip_root_motion");
        group.addConfigurator(rootMotion);

        BooleanConfigurator rootLock = new BooleanConfigurator(
                "es.clip.force_root_lock",
                document::forceRootLock,
                value -> view.editRow("es.clip.edit.force_root_lock", () -> document.setForceRootLock(value)),
                document.forceRootLock(),
                false);
        rootLock.setTips(Component.translatable("es.clip.force_root_lock.tips"));
        rootLock.setId("es_clip_force_root_lock");
        group.addConfigurator(rootLock);
    }

    /**
     * The additive rows — Unreal's {@code AdditiveSettings} category on an Animation Sequence (doc 30 §3.2): what the
     * poses mean, and what they are measured from.
     *
     * <p>All four, always, as Unreal's own Details panel shows them. Showing the base clip and frame only for the
     * modes that read them would be friendlier but cannot work here: {@link #refresh} deliberately does not rebuild
     * when the change came from one of these rows, so a row that changes which rows exist would leave the old set on
     * screen until something else rebuilt it. The tips say which modes read which row instead.
     *
     * <p>Not the Additive Layer rows further down the editor, a correction baked into this clip's own tracks
     * ({@link AdditiveBake}); this says the finished clip is a delta from something else.
     */
    private static void addAdditiveRows(ConfiguratorGroup group, ClipDocument document, ClipEditorView view) {
        SelectorConfigurator<AdditiveType> type = new SelectorConfigurator<>(
                "es.clip.additive",
                () -> document.additive().type(),
                value -> view.editRow("es.clip.edit.additive", () -> document.setAdditiveType(value)),
                AdditiveType.NONE,
                false,
                List.of(AdditiveType.values()),
                ClipBasicSettingsPanel::additiveName);
        type.setTips(Component.translatable("es.clip.additive.tips"));
        group.addConfigurator(type);
        SelectorConfigurator<AdditiveBasePose> basePose = new SelectorConfigurator<>(
                "es.clip.additive.base",
                () -> document.additive().basePose(),
                value -> view.editRow("es.clip.edit.additive_base", () -> document.setAdditiveBasePose(value)),
                AdditiveBasePose.REF_POSE,
                false,
                List.of(AdditiveBasePose.values()),
                ClipBasicSettingsPanel::basePoseName);
        basePose.setTips(Component.translatable("es.clip.additive.base.tips"));
        group.addConfigurator(basePose);
        AssetRefConfigurator<Clip> baseClip = new AssetRefConfigurator<>(
                "es.clip.additive.base_clip",
                () -> document.additive().baseClipRef(),
                value -> view.editRow("es.clip.edit.additive_base_clip", () -> document.setAdditiveBaseClip(value)),
                ClipResource.INSTANCE,
                Clip.class,
                ref -> Icons.NODE);
        baseClip.setTips(Component.translatable("es.clip.additive.base_clip.tips"));
        group.addConfigurator(baseClip);
        NumberConfigurator frame = new NumberConfigurator(
                "es.clip.additive.base_frame",
                () -> document.additive().baseFrame(),
                value -> view.editRow(
                        "es.clip.edit.additive_base_frame", () -> document.setAdditiveBaseFrame(value.intValue())),
                document.additive().baseFrame(),
                false);
        frame.setRange(0, Integer.MAX_VALUE);
        frame.setTips(Component.translatable("es.clip.additive.base_frame.tips"));
        group.addConfigurator(frame);
    }

    private static String additiveName(AdditiveType type) {
        return Component.translatable("es.clip.additive." + type.name().toLowerCase(Locale.ROOT))
                .getString();
    }

    private static String basePoseName(AdditiveBasePose basePose) {
        return Component.translatable("es.clip.additive.base." + basePose.name().toLowerCase(Locale.ROOT))
                .getString();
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
