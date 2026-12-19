package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.notify.PreviewFxHandoff;
import com.lowdragmc.entitystudio.client.notify.PreviewFxScrub;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.*;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The clip editor's viewport — Persona's Preview Scene, one per open clip.
 *
 * <p>It owns its own {@link ESObject} tree, built from the preview subject and skeleton the {@link ClipEditorState}
 * names, and drives that tree's own {@link AnimationComponent} from the live, unsaved document via
 * {@link AnimationComponent#setLiveClip}. Nothing here reads the open prefab.
 *
 * <p>A {@link SceneEditor}, not a bare {@link com.lowdragmc.lowdraglib2.gui.ui.elements.Scene} as the blueprint's
 * preview is, because of the transform gizmo: a clip editor poses bones in the viewport and keys them, and the gizmo
 * needs the scene editor the tree is put into ({@link PrefabSceneAdapter}). That also brings rendering and per-frame
 * advancement, so this class has no draw hook of its own for the tree.
 */
public class ClipPreviewPanel extends UIElement implements TimelineHost.Preview {

    /**
     * No source ref can equal this, so the first tick always builds, including for {@code ""}. Written as an escape:
     * a raw NUL byte compiles fine but makes the source file binary to git, grep and every diff viewer.
     */
    private static final String NEVER_BUILT = "\u0000";

    private final ClipEditorState state;

    @Nullable
    private final SceneEditor sceneEditor;

    @Nullable
    private final PrefabSceneAdapter adapter;

    @Nullable
    private ESObject previewRoot;
    /** Segments the travel curve is drawn with — it is a polyline, not a key-per-vertex trace. */
    private static final int TRAJECTORY_SEGMENTS = 64;

    private static final int TRAJECTORY_COLOR = 0xFFFFC24A;
    private static final int TRAJECTORY_HEAD_COLOR = 0xFFFFFFFF;
    /** Where {@link RootMotionPreview.Process#LOOP} has walked to; reset by the other two modes. */
    private final RootMotionPreview.Placement rootMotionAccumulated = new RootMotionPreview.Placement();

    private final RootMotionPreview.Placement rootMotionPlacement = new RootMotionPreview.Placement();

    private float rootMotionPrevTime;
    /** The tree's owner — held so it can be freed; see {@link #rebuild}. */
    @Nullable
    private PrefabInstance previewTree;

    @Nullable
    private AnimationComponent driver;
    /** The preview's particle scene, for effect notifies; null on a headless server. */
    @Nullable
    private PreviewPhotonFx effects;

    private String builtFrom = NEVER_BUILT;

    /** What {@link #focusJoint} last put the gizmo on; see {@link #gizmoTarget()}. */
    @Nullable
    private ITransform gizmoTarget;
    /** What the gizmo goes back to when a timeline row lets go of it — the recorder's bone handle. */
    private Supplier<ITransform> gizmoFallback = () -> null;
    /** The begin/end of a gizmo drag, for whichever timeline row holds the gizmo; null headless. */
    @Nullable
    private GizmoDragBracket gizmoBracket;

    /** @see #weightedJoints() */
    @Nullable
    private ESObject weightedFor;

    private Set<String> weighted = Set.of();

    /** Counts down to the frame the camera is framed on — bone poses must exist first. */
    private int framesPending;
    /** Object count the framing last saw, so a tree still assembling re-arms it. */
    private int lastObjectCount = -1;

    public ClipPreviewPanel(ClipEditorState state) {
        this.state = state;
        addClass("es-clip-preview");
        Style.defaultPipeline(
                getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        // headless guard: the GameTest server constructs views with no client
        if (Minecraft.getInstance() == null) {
            sceneEditor = null;
            adapter = null;
            return;
        }

        sceneEditor = new SceneEditor();
        sceneEditor.layout(layout -> {
            layout.widthPercent(100);
            layout.flex(1);
        });
        gizmoBracket = new GizmoDragBracket(sceneEditor);
        // Photon's particle manager goes onto the level BEFORE createScene, which copies it into the
        // renderer; an effect notify crossed by this preview plays into it (PreviewPhotonFx)
        TrackedDummyWorld level = new TrackedDummyWorld();
        effects = PreviewPhotonFx.attach(level);
        sceneEditor.scene.createScene(level).setTickWorld(true).useCacheBuffer();
        // A wireframe ground plane (PreviewGrid, as the blend space and blueprint previews draw), not a floor of
        // real blocks, which put a lit, shaded surface under a model being judged on its silhouette.
        //
        // Through setBeforeWorldRender, and both alternatives are wrong. Not `renderer.setAfterWorldRender`:
        // Scene.createScene has claimed that slot for `renderBlockOverLay`, which ends by calling the scene's own
        // afterWorldRender, where SceneEditor hangs its whole scene-object pass; taking it silently stopped every
        // object in the viewport from being drawn or advanced, so nothing animated and no notify fired. Not
        // `scene.setAfterWorldRender` either: that one is SceneEditor's. Before is free, and drawing the ground
        // first lets the model's translucent passes sort over it.
        sceneEditor.scene.setBeforeWorldRender(scene -> drawGrid());
        // One invisible block, purely so there is a core: the world renderer skips its pass entirely when nothing
        // is registered, and that pass is where renderBlockOverLay, and so the scene-object pass above, is invoked
        // from. The position is left as air, so the core renders nothing. (The blueprint preview needs no core: it
        // draws its tree by hand rather than through scene objects.)
        sceneEditor.scene.setRenderedCore(List.of(new BlockPos(0, -1, 0)));
        adapter = new PrefabSceneAdapter(sceneEditor);
        adapter.setAfterFrame(this::onFrame);
        // the rig's bones through the body while the skeleton tree is on one of them
        adapter.setOverlay(this::drawSkeleton);
        addChild(sceneEditor);
        // In the scene editor's own header (projection selector in it, gizmo toggles below), not a bar of this
        // panel's own: a second strip was a second place to look for controls of the same viewport.
        buildViewportActions(sceneEditor.topBar);
        ViewportNavigation.install(sceneEditor, ViewportNavigation.gizmoOr(sceneEditor, () -> previewRoot));
        PreviewStatsOverlay.attachTo(
                sceneEditor,
                PreviewStatsOverlay.of(adapter, this::previewRoot, this::skeleton, this::previewPhotonFx),
                PreviewStatsOverlay::isShown);

        addEventListener(UIEvents.TICK, e -> tick());
    }

    /**
     * Key and Reset, and a count of what is waiting for them, appended hard right to the scene editor's own header.
     *
     * <p>No Move / Rotate / Scale toggles here: LDLib2 has the glyphs ({@code Icons.TRANSFORM_TRANSLATE/ROTATE/SCALE})
     * and {@code SceneEditor.initGizmos()} already builds that exclusive toggle group, with a local/global toggle
     * beside it. Three letter-toggles once sat here under a comment claiming LDLib2 had no gizmo glyphs.
     *
     * <p>Buttons take no layout override but the height: {@code Button}'s constructor already sets height 14,
     * padding 2, justify CENTER and {@code adaptiveWidth} on its text, so a bare one is 14 tall and as wide as its
     * label. The header is 16 tall, so they are asked for 14 explicitly rather than overflowing it.
     */
    private void buildViewportActions(UIElement header) {
        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

        // how many bones are waiting to be keyed: without it, "I moved something" and "I moved nothing" look
        // identical the moment the cursor leaves the bone
        Label posed = new Label();
        posed.setId("es_clip_posed_count");
        posed.bindDataSource(SupplierDataSource.of(() -> Component.translatable("es.clip.posed_count", posedCount())));
        // textAlignVertical, not just alignItems on the row: a Label draws its text at the top of whatever box it
        // is given, so a full-height label reads as sitting above the buttons beside it
        posed.textStyle(style -> style.textColor(ColorPattern.YELLOW.color).textAlignVertical(Vertical.CENTER));
        posed.layout(l -> l.width(58).heightPercent(100));
        // The tick listener is on the header, not the label: a hidden element stops receiving ticks, so a label
        // that hides itself never comes back (it went dark on the first frame, nothing posed yet, for good).
        header.addEventListener(UIEvents.TICK, e -> posed.setDisplay(posedCount() > 0));

        Button key = new Button();
        key.setText("es.clip.key.button")
                .setOnClick(e -> onKey.run())
                .setId("es_clip_key")
                .layout(l -> l.height(14));
        key.style(style -> style.tooltips(Component.translatable("es.clip.key.tips")));

        Button reset = new Button();
        reset.setText("es.clip.key.reset.button")
                .setOnClick(e -> onReset.run())
                .setId("es_clip_key_reset")
                .layout(l -> l.height(14));
        reset.style(style -> style.tooltips(Component.translatable("es.clip.key.reset.tips")));

        // One button rather than a switch each: this header already holds two selectors and two buttons, and
        // switches with labels overlapped into a smear (see PreviewOptionsMenu)
        header.addChildren(
                rootMotionProcessSelector(),
                rootMotionShowSelector(),
                PreviewOptionsMenu.button(
                        "es_clip_view_options",
                        "es.preview.options",
                        List.of(
                                new PreviewOptionsMenu.Option(
                                        "es.preview.skeleton", state::showSkeleton, state::setShowSkeleton),
                                new PreviewOptionsMenu.Option("es.preview.fx_scrub", state::scrubFx, state::setScrubFx),
                                new PreviewOptionsMenu.Option(
                                        "es.preview.fx_clear_on_loop", state::clearFxOnLoop, state::setClearFxOnLoop),
                                PreviewStatsOverlay.option())),
                ViewportSnap.button("es_clip_snap"),
                spacer,
                posed,
                key,
                reset);
    }

    /**
     * The previewed rig drawn through the body, the focused joint white — only while the skeleton
     * tree is on a joint and the top bar's Bones switch is on. Unreal's Skeleton Tree highlights the
     * selected bone in the viewport the same way; here it also says which bone the gizmo is on.
     */
    private void drawSkeleton(PoseStack poseStack, MultiBufferSource buffers) {
        // Before the Bones switch is consulted: the selected Attack Window's volume is not part of the skeleton
        // drawing and must not be hidden with it
        PreviewAttackVolume.draw(poseStack, buffers, gizmoTarget);
        String focused = state.focusedJoint();
        Skeleton rig = skeleton();
        if (!state.showSkeleton() || focused == null || rig == null) {
            return;
        }
        PreviewSkeletonLines.draw(
                poseStack,
                buffers,
                rig,
                this::boneObject,
                PreviewSkeletonLines.focusing(focused),
                PreviewSkeletonLines.emphasising(focused));
    }

    /**
     * Unreal's two root motion viewport radio groups ({@code FAnimViewportShowCommands}), as the two selectors this
     * toolkit has. They sit at the left of the header beside the projection selector, since they say what the
     * viewport is doing, while Key / Reset on the right act on the clip: grouped by what they affect, as the gizmo
     * toggles are left on {@code SceneEditor.gizmoBar}.
     */
    private UIElement rootMotionProcessSelector() {
        return new Selector<RootMotionPreview.Process>()
                .setCandidates(List.of(RootMotionPreview.Process.values()))
                .setValue(state.rootMotionProcess(), false)
                .setOnValueChanged(state::setRootMotionProcess)
                .setCandidateUIProvider(UIElementProvider.text(
                        candidate -> Component.translatable(candidate == null ? "---" : candidate.translationKey())))
                .setId("es_clip_root_motion_process")
                .layout(l -> l.width(62).height(14))
                .style(style -> style.tooltips(Component.translatable("es.clip.root_motion.process.tips")))
                .moveInlineAsDefault();
    }

    private UIElement rootMotionShowSelector() {
        return new Selector<RootMotionPreview.Visualize>()
                .setCandidates(List.of(RootMotionPreview.Visualize.values()))
                .setValue(state.rootMotionShow(), false)
                .setOnValueChanged(state::setRootMotionShow)
                .setCandidateUIProvider(UIElementProvider.text(
                        candidate -> Component.translatable(candidate == null ? "---" : candidate.translationKey())))
                .setId("es_clip_root_motion_show")
                .layout(l -> l.width(62).height(14))
                .style(style -> style.tooltips(Component.translatable("es.clip.root_motion.show.tips")))
                .moveInlineAsDefault();
    }

    /** The wireframe ground plane, inside the scene's render pass. See the constructor. */
    private void drawGrid() {
        if (sceneEditor == null) {
            return;
        }
        PoseStack poseStack = new PoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        PreviewGrid.draw(poseStack, buffers, sceneEditor.scene);
        drawRootMotionTrajectory(poseStack, buffers);
    }

    /**
     * The travel curve, drawn on the ground — Unreal's {@code VisualizeRootMotionTrajectory}. The importer lifts a
     * clip's horizontal travel out of the pose, so without a line on the floor "walks across the room" and "walks on
     * the spot" are the same picture.
     *
     * <p>Drawn from the curve rather than from where the mesh ends up, deliberately: it is then still the answer when
     * {@link RootMotionPreview.Process#IGNORE} is selected and the mesh does not move at all, the case that needed
     * the line most.
     */
    private void drawRootMotionTrajectory(PoseStack poseStack, MultiBufferSource buffers) {
        if (state.rootMotionShow() != RootMotionPreview.Visualize.TRAJECTORY) {
            return;
        }
        var motion = state.document.toAsset().rootMotion();
        if (motion == null) {
            return; // nothing was extracted; there is no second half to show
        }
        float duration = Math.max(1e-4f, state.document.toAsset().duration());
        var consumer = buffers.getBuffer(RenderType.lines());
        var pose = poseStack.last();
        // the curve is the root joint's own position, a hips root's a metre up: lowered by its first key's height,
        // so the line starts on the floor and rises only with the clip (a jump)
        float lift = -motion.startHeight();
        Vector3f prev = motion.samplePosition(0f, new Vector3f()).add(0f, lift, 0f);
        Vector3f next = new Vector3f();
        for (int i = 1; i <= TRAJECTORY_SEGMENTS; i++) {
            motion.samplePosition(duration * i / TRAJECTORY_SEGMENTS, next).add(0f, lift, 0f);
            trajectoryVertex(consumer, pose, prev, next, TRAJECTORY_COLOR);
            prev.set(next);
        }
        // where the playhead is on that path, so scrubbing reads as a position and not just a shape
        motion.samplePosition(state.playhead(), next).add(0f, lift, 0f);
        float tick = 0.06f * Math.max(1f, sceneEditor.scene.getZoom());
        trajectoryVertex(
                consumer,
                pose,
                new Vector3f(next.x - tick, next.y, next.z),
                new Vector3f(next.x + tick, next.y, next.z),
                TRAJECTORY_HEAD_COLOR);
        trajectoryVertex(
                consumer,
                pose,
                new Vector3f(next.x, next.y, next.z - tick),
                new Vector3f(next.x, next.y, next.z + tick),
                TRAJECTORY_HEAD_COLOR);
    }

    /** The lines shader reads the normal as the line direction — see {@code PreviewGrid.vertex}. */
    private static void trajectoryVertex(
            VertexConsumer consumer, PoseStack.Pose pose, Vector3f from, Vector3f to, int color) {
        Vector3f direction = new Vector3f(to).sub(from);
        if (direction.lengthSquared() < 1e-12f) {
            return; // a clip that stands still would otherwise hand the shader a zero normal
        }
        direction.normalize();
        consumer.addVertex(pose, from.x, from.y, from.z)
                .setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
        consumer.addVertex(pose, to.x, to.y, to.z)
                .setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
    }

    /**
     * Moves the preview by the clip's extracted travel — Unreal's {@code ProcessRootMotion*}. Applied to the preview
     * root object rather than the root joint's pose: the pose is what the author edits and Key writes, and travel
     * written into it would make the gizmo, the Details rows and the bake see a bone moved by a display setting.
     */
    private void applyRootMotionToPreview() {
        ESObject root = previewRoot;
        AnimationComponent current = driver;
        if (root == null || current == null) {
            return;
        }
        // getTime(), not state.playhead(): the playhead is normalized for the ruler, and lap counting needs the raw
        // monotonic clock (see RootMotionPreview.place)
        float raw = current.getTime();
        RootMotionPreview.Placement placement = RootMotionPreview.place(
                state.rootMotionProcess(),
                state.document.toAsset(),
                rootMotionPrevTime,
                raw,
                rootMotionAccumulated,
                rootMotionPlacement);
        root.transform().localPosition(placement.position);
        root.transform().localRotation(new Quaternionf().rotationY(placement.yaw));
        rootMotionPrevTime = raw;
    }

    private int posedCount() {
        int count = 0;
        for (BonePose pose : state.document.posedBones().values()) {
            if (!pose.isIdentity()) {
                count++;
            }
        }
        return count;
    }

    /** What the Key / Reset buttons do. Set by {@link ClipEditorView} once it has a recorder. */
    private Runnable onKey = () -> {};

    private Runnable onReset = () -> {};

    public void setPoseActions(Runnable onKey, Runnable onReset) {
        this.onKey = onKey;
        this.onReset = onReset;
    }

    // ------------------------------------------------------------------ per-tick

    private void tick() {
        state.decayFiredNotifies();
        // The rig resolves lazily, a frame or two after the preview is built, and the additive bake needs it for a
        // correction on a joint the animation does not animate. Set every tick; the bake cache compares it by
        // identity, so this costs one reference check until the model changes.
        state.document.setBakeSkeleton(skeleton());
        // one string for two references, so "did either change" is one compare; a ref is a resource path and
        // never contains a newline
        String rig = state.previewSubject() + "\n" + state.previewSkeletonRef();
        if (!rig.equals(builtFrom)) {
            builtFrom = rig;
            rebuild(state.previewSubject(), state.previewSkeletonRef());
        }
        frameCameraWhenReady();
    }

    /**
     * Once per drawn frame, right after the adapter advanced the tree — not on the UI tick.
     *
     * <p>An editor document is on neither ESLevelRuntime nor ESFrameDriver, so PrefabSceneAdapter's per-frame walk is
     * what advances the component (AnimationComponent.updateFrame is where the time lands). The playhead follows the
     * component rather than the other way round, or the two would fight over one number; and it follows per frame,
     * because a playhead moved on the 20 Hz tick over a viewport redrawing at the monitor's rate stepped seven frames
     * at a time.
     */
    private void onFrame() {
        reconcileGizmo();
        AnimationComponent current = driver;
        if (current == null) {
            return;
        }
        if (state.isPlaying()) {
            // normalised: a looping clip's component time keeps counting past the duration, and the ruler would show
            // it stuck at the end
            state.setPlayhead(state.document.toAsset().normalizeTime(current.getTime()));
            if (!current.isPlaying()) {
                state.setPlaying(false); // a non-looping clip ran out and stopped itself
            }
        } else {
            current.setTime(state.playhead());
        }
        // after the playhead is settled for this frame, or LOOP integrates against last frame's time and the travel
        // lags the pose by one frame at every speed
        applyRootMotionToPreview();
        // a looping clip's playhead wraps, so a jump backwards while playing is the clip coming round (the same
        // signal the montage preview reads)
        if (state.isPlaying() && state.playhead() + 1e-4f < lastPlayhead) {
            fxScrub.looped(state.clearFxOnLoop());
        }
        lastPlayhead = state.playhead();
        // After the tree's frame, where the notify dispatch spawned whatever the new playhead opened, aged zero: the
        // replay clears that too and puts back what the moment calls for. The document's version is part of the
        // trigger, so an effect notify moved with the gizmo or edited in the Details pane updates without touching
        // the timeline.
        fxScrub.follow(
                state.scrubFx(),
                state.isPlaying(),
                state.playhead(),
                state.document.version(),
                state.document.notifies());
    }

    /** The playhead the frame before — a wrap while playing is a loop. */
    private float lastPlayhead;

    /** Holds the effects to the playhead while the viewport's FX Scrub option is on. */
    private final PreviewFxScrub fxScrub = new PreviewFxScrub(new PreviewFxScrub.Scene() {
        @Override
        public PreviewPhotonFx effects() {
            return effects;
        }

        @Override
        public BoneLocator bones() {
            return ClipPreviewPanel.this.bones();
        }

        @Override
        public BoneLocator bonesAt(float seconds) {
            return ClipPreviewPanel.this.bonesAt(seconds);
        }

        @Override
        public ESObject body() {
            return previewRoot;
        }

        @Override
        public PrefabInstance tree() {
            return previewTree;
        }
    });

    /**
     * A delivery the preview just made, back to the document object the timeline drew. Matched by id, not by index
     * or by the event object: the asset is rebuilt on every edit, so the event object is never the document's, but
     * its id is, and two identical notifies on one lane do not light together.
     */
    private void onNotifyFired(NotifyFire fire) {
        ClipDocument.NotifyItem notify = state.document.notifyById(fire.event().id());
        if (notify != null) {
            state.notifyFired(notify, fire.phase());
        }
    }

    /** Starts playback, rewinding first if the last run left the playhead at the end. */
    public void play() {
        AnimationComponent current = driver;
        if (current == null) {
            return;
        }
        if (state.playhead() >= state.document.duration() - 1e-4f) {
            current.setTime(0f);
            state.setPlayhead(0f);
        }
        fxScrub.playingFrom(state.playhead(), state.document.version());
        current.play();
        state.setPlaying(true);
    }

    public void pause() {
        state.setPlaying(false);
    }

    /**
     * The document changed — show it now rather than on the next transport tick. Cheap on purpose: the driver holds a
     * supplier of the live document ({@link AnimationComponent#setLiveClip}) and would pick the change up next frame
     * anyway; this only stops a dragged keyframe lagging the cursor by one.
     */
    public void refresh() {
        AnimationComponent current = driver;
        if (current != null && !state.isPlaying()) {
            current.setTime(state.playhead());
        }
    }

    public void stop() {
        state.setPlaying(false);
        state.setPlayhead(0f);
        AnimationComponent current = driver;
        if (current != null) {
            // the component's own stop, not a scrub to 0: it also cuts every open notify window short, which is what
            // takes a Timed Effect's particles away (a rewind left them in the air as long as the effect ran)
            current.stop();
        }
    }

    /** Persona's playback speed: the adapter scales every frame it feeds the tree. */
    private float playRate = 1f;

    @Override
    public float playRate() {
        return playRate;
    }

    @Override
    public void setPlayRate(float rate) {
        playRate = rate;
        if (adapter != null) {
            adapter.setTimeScale(rate);
        }
    }

    // ------------------------------------------------------------------ the private preview world

    /**
     * The preview tree destroyed and the viewport emptied: on a new subject, and as the editor closes. Destroyed, not
     * dropped: assigning null over a tree frees nothing a component can notice (no onDisable, no onDestroy, a pose
     * source that never hands its bones back).
     */
    public void dispose() {
        if (previewTree != null) {
            fxScrub.treeDestroyed();
            previewTree.destroy();
        }
        previewTree = null;
        previewRoot = null;
        driver = null;
        if (adapter != null) {
            adapter.show(null);
        }
    }

    private void rebuild(PreviewSubject subject, String skeletonRef) {
        dispose();
        // The subject, whole (every mesh a source imported, or the prefab as assembled) with its own rig; or a bare
        // rig when only a skeleton is named, as for an animation-only import, which still has bones worth listing,
        // posing and correcting. One builder for every animation editor: see PreviewRig.
        PreviewRig.Built built = PreviewRig.build(subject, skeletonRef, state::isPlaying);
        if (built == null) {
            if (!subject.isEmpty() || !skeletonRef.isEmpty()) {
                // an empty viewport with no explanation is the worst answer
                EntityStudio.LOGGER.warn(
                        "clip preview: {} with skeleton '{}' resolves to nothing to show."
                                + " Pick a model in Basic Settings.",
                        subject,
                        skeletonRef);
            }
            return;
        }
        // the clip player takes the subject's own pose source's place — and its bones with it,
        // rather than working them out by name again
        AnimationComponent component = PreviewRig.takeOver(built, new AnimationComponent());
        component.setLiveClip(state.document::toAsset);
        component.setNotifyListener(this::onNotifyFired);
        component.notifyEnvironment().putService(PreviewPhotonFx.class, effects);
        component.notifyEnvironment().putService(PreviewFxHandoff.class, fxScrub.handoff());
        if (effects != null) {
            LivePhotonFx.of(built.tree()).bindLevel(effects.level());
        }
        previewTree = built.tree();
        previewRoot = built.root();
        driver = component;
        framesPending = 3;
        lastObjectCount = -1;
        if (adapter != null) {
            adapter.show(built.tree());
        }
    }

    /**
     * Points the camera at the model rather than at a guessed spot, once the pose exists. Bone world positions only
     * mean anything after the tree has been updated at least once, hence the countdown; framing on the build frame
     * leaves the subject off to one side with its feet cut off.
     */
    private void frameCameraWhenReady() {
        ESObject root = previewRoot;
        if (root == null || sceneEditor == null) {
            return;
        }
        int[] count = {0};
        root.forEachInSubtree(object -> count[0]++);
        if (count[0] != lastObjectCount) {
            lastObjectCount = count[0];
            framesPending = 3;
        }
        if (framesPending > 0 && --framesPending == 0) {
            frameCamera(root);
        }
    }

    private void frameCamera(ESObject root) {
        if (sceneEditor != null) {
            PreviewCamera.frame(sceneEditor.scene, root);
        }
    }

    // ------------------------------------------------------------------ accessors

    /** The particle scene effect notifies play into here; the stats overlay counts what is in the air. */
    @Nullable
    public PreviewPhotonFx previewPhotonFx() {
        return effects;
    }

    /** The component posing the preview, or null while no source model resolves. */
    @Nullable
    public AnimationComponent driver() {
        return driver;
    }

    /** The rig the preview resolved — what the skeleton tree lists and the recorder keys against. */
    @Nullable
    public Skeleton skeleton() {
        AnimationComponent current = driver;
        return current == null ? null : current.poseSkeleton();
    }

    /** The reference of that rig — the subject's own unless the clip named another. */
    public String skeletonRef() {
        AnimationComponent current = driver;
        return current == null ? "" : current.skeletonRef();
    }

    /** How many renderers the subject brought — 0 for a bare rig, every mesh a source imported otherwise. */
    public int meshCount() {
        ESObject root = previewRoot;
        if (root == null) {
            return 0;
        }
        int[] count = {0};
        root.forEachInSubtree(object -> {
            if (object.getComponent(MeshRendererBase.class) != null) {
                count[0]++;
            }
        });
        return count[0];
    }

    @Nullable
    public ESObject previewRoot() {
        return previewRoot;
    }

    @Nullable
    public SceneEditor sceneEditor() {
        return sceneEditor;
    }

    @Nullable
    public PrefabSceneAdapter adapter() {
        return adapter;
    }

    /**
     * The object a skeleton joint drives in the preview tree. Read out of the component's baked {@code bones[]}
     * rather than looked up by name: the importer wrote that array when it built the rig, and matching by name
     * would be a second, guessing answer to a question that already has a stated one.
     */
    @Nullable
    public ESObject boneObject(int jointIndex) {
        AnimationComponent current = driver;
        ESObject root = previewRoot;
        if (current == null || root == null || jointIndex < 0) {
            return null;
        }
        return boneObjects.get(current.bones(), jointIndex, root);
    }

    private final BoneObjects boneObjects = new BoneObjects();

    /**
     * The joints the previewed meshes are actually skinned to — Unreal's {@code FSkeletonTreeBoneItem::IsBoneWeighted},
     * the question its skeleton tree greys a bone on: does any vertex give this bone a non-zero weight.
     *
     * <p>Read off the renderers rather than the source asset, so it answers for the model on screen. A mesh's
     * {@code JOINTS_0} bytes index the mesh's own joint-name table (glTF's skin order), which is why the answer is a
     * set of names, not indices.
     *
     * <p>Cached against the tree that produced it: this walks every vertex of every submesh, fine once per model and
     * not once per frame.
     */
    public Set<String> weightedJoints() {
        ESObject root = previewRoot;
        if (root == null) {
            return Set.of();
        }
        // An empty answer is never cached: a renderer resolves its mesh lazily, so the first few ticks after a tree
        // is built report nothing skinned, and latching that greyed the whole skeleton tree for the life of the tab.
        if (root == weightedFor && !weighted.isEmpty()) {
            return weighted;
        }
        Set<String> found = new HashSet<>();
        root.forEachInSubtree(object -> {
            var renderer = object.getComponent(MeshRendererBase.class);
            Mesh mesh = renderer == null ? null : renderer.mesh();
            if (mesh == null || !mesh.isSkinned()) {
                return;
            }
            mesh.weightedJointNames(found);
        });
        if (!found.isEmpty()) {
            weightedFor = root;
            weighted = found;
        }
        return found;
    }

    /** Joint index of a name in the previewed rig, or -1. */
    public int jointIndex(@Nullable String jointName) {
        Skeleton bones = skeleton();
        return bones == null || jointName == null ? -1 : bones.indexOf(jointName);
    }

    /**
     * Puts the transform gizmo on something, or takes it off.
     *
     * <p>An {@code ITransform}, deliberately not the bone's own. The scene editor points its gizmo at
     * {@code ESObject.transform()}, which is wrong here: {@code ESTransform} refuses world-space writes while an
     * animation drives the bone, so the drag would silently do nothing. This viewport hands it a
     * {@link JointPoseHandle} instead; see that class.
     */
    public void focusJoint(@Nullable ITransform target) {
        if (sceneEditor == null) {
            return;
        }
        gizmoTarget = target;
        installedGizmo = target;
        sceneEditor.setTransformGizmoTarget(target);
    }

    /** What was last handed to the scene editor, so {@link #reconcileGizmo} only writes on a change. */
    @Nullable
    private ITransform installedGizmo;

    @Nullable
    private TimelineHost.GizmoDrag gizmoFallbackDrag;

    @Nullable
    private TimelineHost.GizmoDrag notifyDrag;

    /**
     * Takes the gizmo off a placement that has stopped being one, and gives it back when it is one again — per frame,
     * because what decides is a field of the notify.
     *
     * <p>An attack window placed on a bone has offsets to drag; the same window switched to swinging the prefab's own
     * colliders has the same fields driving nothing, and a gizmo that writes fields nothing reads is worse than no
     * gizmo. That switch is a row in the Inspector rather than a re-selection, so it cannot be decided when the
     * notify is inspected (see {@code NotifyTrackEditor.placeInViewport}).
     *
     * <p>Writes only on a change: writing the target every frame would restart whatever the gizmo is in the middle
     * of.
     */
    private void reconcileGizmo() {
        if (sceneEditor == null) {
            return;
        }
        boolean notifyLive = PreviewAttackVolume.placementIsLive(gizmoTarget);
        var wanted = notifyLive ? gizmoTarget : gizmoFallback.get();
        if (wanted != installedGizmo) {
            installedGizmo = wanted;
            if (gizmoBracket != null) {
                gizmoBracket.listen(notifyLive ? notifyDrag : gizmoFallbackDrag);
            }
            sceneEditor.setTransformGizmoTarget(wanted);
        }
    }

    /** What the gizmo returns to when a timeline row lets go of it — installed by the view that owns the recorder. */
    public void setGizmoFallback(Supplier<ITransform> fallback) {
        setGizmoFallback(fallback, null);
    }

    /** What the gizmo returns to (and its drag bracket) when a timeline row lets go of it. */
    public void setGizmoFallback(Supplier<ITransform> fallback, @Nullable TimelineHost.GizmoDrag fallbackDrag) {
        gizmoFallback = fallback;
        gizmoFallbackDrag = fallbackDrag;
        if (notifyDrag == null && gizmoBracket != null) {
            gizmoBracket.listen(gizmoFallbackDrag);
        }
    }

    // ---- TimelineHost.Preview: what a timeline row places against, and the gizmo it may borrow

    @Override
    @Nullable
    public BoneLocator bones() {
        AnimationComponent current = driver;
        return current == null ? null : current.notifyEnvironment().bones();
    }

    /**
     * The pose as the preview showed it at {@code seconds} of the clip, or null while nothing is posed: what an effect
     * a scrub replays is placed from and copies, as it fired then ({@link ClipPoseAt}).
     */
    @Nullable
    private BoneLocator bonesAt(float seconds) {
        AnimationComponent current = driver;
        if (current == null) {
            return null;
        }
        // where Root Motion's setting had the root then: from where it stands now, back along the clip
        RootMotionPreview.Placement then = RootMotionPreview.place(
                state.rootMotionProcess(),
                state.document.toAsset(),
                rootMotionPrevTime,
                seconds,
                new RootMotionPreview.Placement().set(rootMotionAccumulated),
                new RootMotionPreview.Placement());
        return ClipPoseAt.of(current, rootMotionPlacement, then, seconds);
    }

    @Override
    @Nullable
    public ESObject body() {
        return previewRoot;
    }

    /**
     * A timeline row borrowing the gizmo, or handing it back. Handing it back restores the recorder's
     * bone handle, so selecting and then deselecting a notify leaves the viewport as it was.
     */
    @Override
    public void focusTransform(@Nullable ITransform target, @Nullable TimelineHost.GizmoDrag drag) {
        notifyDrag = target == null ? null : drag;
        if (gizmoBracket != null) {
            gizmoBracket.listen(notifyDrag != null ? notifyDrag : gizmoFallbackDrag);
        }
        focusJoint(target != null ? target : gizmoFallback.get());
    }

    /**
     * What the transform gizmo is on. The gizmo itself is not reachable from outside {@link SceneEditor}, and every
     * step from a joint name to the object can come back null; a gizmo on nothing looks exactly like one nobody has
     * dragged yet.
     */
    @Nullable
    public ITransform gizmoTarget() {
        // What the gizmo is on, not what was last handed over: a placement that has stopped being one is taken off
        // the gizmo per frame (reconcileGizmo) while the handle is still remembered, and "is there a gizmo on this"
        // is a question about the screen.
        return installedGizmo;
    }
}
