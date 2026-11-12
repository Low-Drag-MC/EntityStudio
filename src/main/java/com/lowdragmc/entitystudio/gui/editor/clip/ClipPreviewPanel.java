package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.notify.PreviewFxScrub;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The clip editor's viewport — Persona's Preview Scene, one per open clip.
 *
 * <p>It owns its own {@link ESObject} tree, instantiated from the mesh and skeleton the
 * {@link ClipEditorState}'s two preview references name, and drives that tree's own
 * {@link AnimationComponent} from the <b>live, unsaved</b> document via
 * {@link AnimationComponent#setLiveClip}. Nothing here reads the open prefab.
 *
 * <p><b>A {@link SceneEditor}, not a bare {@link com.lowdragmc.lowdraglib2.gui.ui.elements.Scene}</b>
 * — unlike the blueprint's preview. The difference is the transform gizmo: posing a bone in the
 * viewport and keying it is a thing a clip editor does and a blueprint editor does not, and the
 * gizmo needs the scene-object mirror ({@link PrefabSceneAdapter}) that only the scene editor has.
 * The mirror also brings rendering and per-frame advancement with it, so this class has no draw
 * hook of its own.
 */
public class ClipPreviewPanel extends UIElement
        implements com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost.Preview {

    /**
     * No source ref can equal this, so the first tick always builds — including for {@code ""}.
     *
     * <p>⚠️ Written as an escape, not as the character. It was a raw NUL byte in the file, which
     * compiles and runs correctly and makes the whole source file <b>binary</b> to git, grep and
     * every diff viewer — a reviewer sees "Binary files differ" instead of the change.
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
    private final Vector3f rootMotionAccumulated = new Vector3f();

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
    private com.lowdragmc.lowdraglib2.math.ITransform gizmoTarget;
    /** What the gizmo goes back to when a timeline row lets go of it — the recorder's bone handle. */
    private java.util.function.Supplier<com.lowdragmc.lowdraglib2.math.ITransform> gizmoFallback = () -> null;
    /** The begin/end of a gizmo drag, for whichever timeline row holds the gizmo; null headless. */
    @Nullable
    private com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket gizmoBracket;

    /** @see #weightedJoints() */
    @Nullable
    private ESObject weightedFor;

    private java.util.Set<String> weighted = java.util.Set.of();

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
        gizmoBracket = new com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket(sceneEditor);
        // Photon's particle manager goes onto the level BEFORE createScene, which copies it into the
        // renderer; an effect notify crossed by this preview plays into it (PreviewPhotonFx)
        TrackedDummyWorld level = new TrackedDummyWorld();
        effects = PreviewPhotonFx.attach(level);
        sceneEditor.scene.createScene(level).setTickWorld(true).useCacheBuffer();
        // ⚠️ A wireframe ground plane, not a floor made of concrete blocks. The blend space and
        // blueprint previews both draw PreviewGrid; a checkerboard of real blocks made this one the
        // odd viewport out, and it put a lit, shadowed, world-shaded surface under a model that is
        // being judged on its silhouette.
        //
        // ⚠️⚠️ Through setBeforeWorldRender, and BOTH halves of that matter.
        //
        // Not `renderer.setAfterWorldRender`: Scene.createScene has already claimed that slot for
        // `renderBlockOverLay` (Scene:267), which is what ends by calling the scene's own
        // afterWorldRender — which is what SceneEditor hangs its entire scene-object pass on. Taking
        // it silently stopped every object in the viewport from being drawn or advanced, so nothing
        // animated and no notify ever fired, with no error anywhere.
        //
        // Not `scene.setAfterWorldRender` either, for the same reason from the other end: that one
        // is SceneEditor's. Before is free, and drawing the ground before the model is what the
        // blueprint preview wants anyway — the model's translucent passes then sort over it.
        sceneEditor.scene.setBeforeWorldRender(scene -> drawGrid());
        // ⚠️ One invisible block, purely so there IS a core. The world renderer skips its pass
        // entirely when nothing is registered, and that pass is where renderBlockOverLay — and so
        // the whole scene-object pass above — is invoked from. The position is left as air, so the
        // core renders nothing; see the blueprint preview, which needs no core because it draws its
        // tree by hand rather than through scene objects.
        sceneEditor.scene.setRenderedCore(java.util.List.of(new net.minecraft.core.BlockPos(0, -1, 0)));
        adapter = new PrefabSceneAdapter(sceneEditor);
        adapter.setAfterFrame(this::onFrame);
        // the rig's bones through the body while the skeleton tree is on one of them
        adapter.setOverlay(this::drawSkeleton);
        addChild(sceneEditor);
        // ⚠️ In the SCENE EDITOR's own header, not in a bar of this panel's own. It already has one,
        // with the projection selector in it and the gizmo toggles below — a second strip above it
        // was a second place to look for controls of the same viewport.
        buildViewportActions(sceneEditor.topBar);
        com.lowdragmc.entitystudio.gui.editor.view.ViewAxes.attachTo(sceneEditor.scene);
        com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay.attachTo(
                sceneEditor,
                com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay.of(
                        adapter, this::previewRoot, this::skeleton, this::previewPhotonFx),
                com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay::isShown);

        addEventListener(UIEvents.TICK, e -> tick());
    }

    /**
     * <b>Key</b> and <b>Reset</b>, and a count of what is waiting for them — appended to the scene
     * editor's own header, hard right.
     *
     * <p>⚠️ <b>No Move / Rotate / Scale toggles, and no bar of our own.</b> There were three
     * letter-toggles here once, under a comment claiming LDLib2 has no gizmo glyphs. It has them —
     * {@code Icons.TRANSFORM_TRANSLATE/ROTATE/SCALE} — and {@code SceneEditor.initGizmos()} already
     * builds that exclusive toggle group with a local/global toggle beside it. What was left after
     * deleting them was a strip holding three things, sitting above a header that already existed.
     *
     * <p>⚠️ Buttons take NO layout override. {@code Button}'s constructor already sets height 14,
     * padding 2, justify CENTER and {@code adaptiveWidth} on its text, so a bare one is exactly
     * "14 tall, as wide as its label". The header is 16 tall, so they are asked for 14 explicitly
     * rather than overflowing it.
     */
    private void buildViewportActions(UIElement header) {
        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

        // how many bones are waiting to be keyed — without it, "I moved something" and "I moved
        // nothing" look identical the moment the cursor leaves the bone
        Label posed = new Label();
        posed.setId("es_clip_posed_count");
        posed.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(
                () -> Component.translatable("es.clip.posed_count", posedCount())));
        // ⚠️ textAlignVertical, not just alignItems on the row. A Label draws its text at the TOP
        // of whatever box it is given unless told otherwise, so a full-height label reads as sitting
        // above the buttons beside it.
        posed.textStyle(style -> style.textColor(ColorPattern.YELLOW.color)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        posed.layout(l -> l.width(58).heightPercent(100));
        // ⚠️ The tick listener is on the HEADER, not on the label. A hidden element stops receiving
        // ticks, so a label that hides itself can never decide to come back — it went dark on the
        // first frame (nothing posed yet) and stayed dark forever, which reads as "I moved nothing".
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

        // ⚠️ One button rather than a switch each: this header already holds two selectors and two
        // buttons, and switches with labels overlapped into a smear — see PreviewOptionsMenu
        header.addChildren(
                rootMotionProcessSelector(),
                rootMotionShowSelector(),
                com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.button(
                        "es_clip_view_options",
                        "es.preview.options",
                        java.util.List.of(
                                new com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.Option(
                                        "es.preview.skeleton", state::showSkeleton, state::setShowSkeleton),
                                new com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.Option(
                                        "es.preview.fx_scrub", state::scrubFx, state::setScrubFx),
                                new com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.Option(
                                        "es.preview.fx_clear_on_loop", state::clearFxOnLoop, state::setClearFxOnLoop),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay.option())),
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
    private void drawSkeleton(
            com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffers) {
        // ⚠️ Before the Bones switch is consulted: the selected Attack Window's volume is not part of
        // the skeleton drawing and must not be hidden with it
        com.lowdragmc.entitystudio.gui.editor.view.PreviewAttackVolume.draw(poseStack, buffers, gizmoTarget);
        String focused = state.focusedJoint();
        Skeleton rig = skeleton();
        if (!state.showSkeleton() || focused == null || rig == null) {
            return;
        }
        com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.draw(
                poseStack,
                buffers,
                rig,
                this::boneObject,
                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.focusing(focused),
                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.emphasising(focused));
    }

    /**
     * Unreal's two root motion viewport radio groups, as the two selectors this toolkit has
     * ({@code AnimViewportShowCommands.cpp:18-24}).
     *
     * <p>They sit at the <b>left</b> of the header, beside the projection selector that is already
     * there — these say what the viewport is doing, while Key / Reset on the right act on the clip.
     * Grouping them by what they affect rather than by what they look like is the same reason the
     * gizmo toggles were deleted from here and left on {@code SceneEditor.gizmoBar}.
     */
    private UIElement rootMotionProcessSelector() {
        return new com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<RootMotionPreview.Process>()
                .setCandidates(java.util.List.of(RootMotionPreview.Process.values()))
                .setValue(state.rootMotionProcess(), false)
                .setOnValueChanged(state::setRootMotionProcess)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style -> style.textAlignHorizontal(
                                        com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER))
                        .setText(candidate == null ? "---" : candidate.translationKey()))
                .setId("es_clip_root_motion_process")
                .layout(l -> l.width(62).height(14))
                .style(style -> style.tooltips(Component.translatable("es.clip.root_motion.process.tips")))
                .moveInlineAsDefault();
    }

    private UIElement rootMotionShowSelector() {
        return new com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<RootMotionPreview.Visualize>()
                .setCandidates(java.util.List.of(RootMotionPreview.Visualize.values()))
                .setValue(state.rootMotionShow(), false)
                .setOnValueChanged(state::setRootMotionShow)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style -> style.textAlignHorizontal(
                                        com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER))
                        .setText(candidate == null ? "---" : candidate.translationKey()))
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
        com.mojang.blaze3d.vertex.PoseStack poseStack = new com.mojang.blaze3d.vertex.PoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        com.lowdragmc.entitystudio.gui.editor.view.PreviewGrid.draw(poseStack, buffers, sceneEditor.scene);
        drawRootMotionTrajectory(poseStack, buffers);
    }

    /**
     * The travel curve, drawn on the ground — Unreal's {@code VisualizeRootMotionTrajectory}.
     *
     * <p><b>This is the whole point of the feature.</b> The importer lifts a clip's horizontal
     * travel out of the pose, so the preview plays on the spot no matter how far the clip moves.
     * Without a line on the floor, "walks across the room" and "walks on the spot" are the same
     * picture, and the curve that tells them apart is in the file where nobody can see it.
     *
     * <p>Drawn from the curve rather than from where the mesh ends up, deliberately: it is then
     * still the answer when {@link RootMotionPreview.Process#IGNORE} is selected and the mesh is not
     * moving at all, which is the default and the case that needed the line most.
     */
    private void drawRootMotionTrajectory(
            com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffers) {
        if (state.rootMotionShow() != RootMotionPreview.Visualize.TRAJECTORY) {
            return;
        }
        var motion = state.document.toAsset().rootMotion();
        if (motion == null) {
            return; // nothing was extracted; there is no second half to show
        }
        float duration = Math.max(1e-4f, state.document.toAsset().duration());
        var consumer = buffers.getBuffer(net.minecraft.client.renderer.RenderType.lines());
        var pose = poseStack.last();
        Vector3f prev = motion.samplePosition(0f, new Vector3f());
        Vector3f next = new Vector3f();
        for (int i = 1; i <= TRAJECTORY_SEGMENTS; i++) {
            motion.samplePosition(duration * i / TRAJECTORY_SEGMENTS, next);
            trajectoryVertex(consumer, pose, prev, next, TRAJECTORY_COLOR);
            prev.set(next);
        }
        // where the playhead is on that path, so scrubbing reads as a position and not just a shape
        motion.samplePosition(state.playhead(), next);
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

    /** ⚠️ The lines shader reads the normal as the line DIRECTION — see {@code PreviewGrid.vertex}. */
    private static void trajectoryVertex(
            com.mojang.blaze3d.vertex.VertexConsumer consumer,
            com.mojang.blaze3d.vertex.PoseStack.Pose pose,
            Vector3f from,
            Vector3f to,
            int color) {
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
     * Moves the preview by the clip's extracted travel — Unreal's {@code ProcessRootMotion*}.
     *
     * <p>Applied to the preview <b>root object</b> rather than pushed back onto the root joint's
     * pose: the pose is what the author is editing and what Key writes, and writing travel into it
     * here would make the gizmo, the Details rows and the bake all see a bone that has been moved by
     * the viewport's display setting.
     */
    private void applyRootMotionToPreview() {
        ESObject root = previewRoot;
        AnimationComponent current = driver;
        if (root == null || current == null) {
            return;
        }
        // ⚠️ getTime(), not state.playhead(). The playhead is normalized for the ruler's benefit;
        // lap counting needs the raw monotonic clock — see RootMotionPreview.offset.
        float raw = current.getTime();
        root.transform()
                .localPosition(RootMotionPreview.offset(
                        state.rootMotionProcess(),
                        state.document.toAsset(),
                        rootMotionPrevTime,
                        raw,
                        rootMotionAccumulated,
                        new Vector3f()));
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
        // The rig resolves lazily, a frame or two after the preview is built, and the additive bake
        // needs it for a correction on a joint the animation does not animate. Set every tick and
        // compared by identity, so this is one reference check until the model actually changes.
        state.document.setBakeSkeleton(skeleton());
        // one string for two references, so "did either change" is one compare. A ref can never
        // contain a newline — it is a resource path — so the pair round-trips unambiguously.
        String rig = state.previewSubject() + "\n" + state.previewSkeletonRef();
        if (!rig.equals(builtFrom)) {
            builtFrom = rig;
            rebuild(state.previewSubject(), state.previewSkeletonRef());
        }
        if (adapter != null) {
            // structure changes register scene objects into the very map the scene iterates while
            // rendering, so the mirror is reconciled on the UI tick and never mid-frame
            adapter.syncStructure();
        }
        frameCameraWhenReady();
    }

    /**
     * Once per drawn frame, right after the adapter advanced the tree — not on the UI tick.
     *
     * <p>PrefabSceneAdapter's per-frame walk advances the component — an editor document is on
     * neither ESLevelRuntime nor ESFrameDriver, so the adapter is what pumps it, and
     * AnimationComponent.updateFrame is where the time lands. The playhead follows the component
     * rather than the other way round, or the two would fight over one number; and it follows it
     * <b>per frame</b>, because a playhead moved on the 20 Hz tick over a viewport redrawing at the
     * monitor's rate stepped seven frames at a time.
     */
    private void onFrame() {
        reconcileGizmo();
        AnimationComponent current = driver;
        if (current == null) {
            return;
        }
        if (state.isPlaying()) {
            // NORMALISED, because a looping clip's playhead is raw monotonic time and keeps
            // counting past the duration — the ruler would show it stuck at the end forever.
            state.setPlayhead(state.document.toAsset().normalizeTime(current.getTime()));
            if (!current.isPlaying()) {
                state.setPlaying(false); // a non-looping clip ran out and stopped itself
            }
        } else {
            current.setTime(state.playhead());
        }
        // AFTER the playhead is settled for this frame, or LOOP integrates against last frame's
        // time and the travel lags the pose by one frame at every speed.
        applyRootMotionToPreview();
        // a looping clip's playhead wraps rather than counting on, so a jump backwards while
        // playing is the clip coming round — the same signal the montage preview reads
        if (state.isPlaying() && state.playhead() + 1e-4f < lastPlayhead) {
            fxScrub.looped(state.clearFxOnLoop());
        }
        lastPlayhead = state.playhead();
        // ⚠️ After the tree's frame, which is where the notify dispatch spawned whatever the new
        // playhead opened, aged zero: the replay clears that too and puts back what the moment
        // calls for. The document's version is part of the trigger, so an effect notify moved with
        // the gizmo or edited in the Details pane updates without touching the timeline.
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
        public com.lowdragmc.entitystudio.core.notify.BoneLocator bones() {
            return ClipPreviewPanel.this.bones();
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
     * A delivery the preview just made, back to the document object the timeline drew.
     *
     * <p>Matched on name, track, time <b>and</b> duration rather than by index: {@code toAsset}
     * happens to build the event array in notify order today, and a highlight that lights the wrong
     * marker the day it stops doing so would be a very quiet lie. Two notifies that genuinely agree
     * on all four light together, which is the honest answer — they are indistinguishable to
     * everything downstream too.
     */
    private void onNotifyFired(com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
        // by id: the asset is rebuilt on every edit, so the event object is never the document's,
        // but its id is — and two identical notifies on one lane no longer light together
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
        current.play();
        state.setPlaying(true);
    }

    public void pause() {
        state.setPlaying(false);
    }

    /**
     * The document changed — show it now rather than on the next transport tick.
     *
     * <p>Cheap on purpose: the driver holds a supplier of the live document
     * ({@link AnimationComponent#setLiveClip}), so it would pick the change up on its own next
     * frame anyway. This only stops a dragged keyframe lagging the cursor by one.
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
            // the component's own stop, not a scrub to 0: it also cuts every open notify window
            // short, which is what takes a Timed Effect's particles away — a rewind that left the
            // window open kept them in the air for as long as the effect cared to run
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

    private void rebuild(PreviewSubject subject, String skeletonRef) {
        // ⚠️ Told, not dropped. Assigning null over the old tree frees nothing a component can
        // notice: no onDisable, no onDestroy, and a pose source that never hands its bones back — so
        // changing the preview model left the previous rig frozen on a pose nothing would evaluate
        // again. The blueprint preview learned this the same way.
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        previewRoot = null;
        driver = null;
        if (adapter != null) {
            adapter.show(null);
        }
        // The subject, whole — every mesh a source imported, or the prefab as assembled — with its
        // own rig; or a bare rig when only a skeleton is named, which an animation-only import is
        // and which still has bones worth listing, posing and correcting. One builder for every
        // animation editor: see PreviewRig.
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
     * Points the camera at the model rather than at a guessed spot, once the pose exists.
     *
     * <p>Bone world positions only mean anything after the tree has been updated at least once,
     * hence the countdown; framing on the build frame leaves the subject off to one side with its
     * feet cut off.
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

    /** The component posing the preview, or null while no source model resolves. */
    /** The particle scene effect notifies play into here, for a test that counts what is in the air. */
    @Nullable
    public PreviewPhotonFx previewPhotonFx() {
        return effects;
    }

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
            if (object.getComponent(com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase.class) != null) {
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
     * The object a skeleton joint drives in the preview tree.
     *
     * <p>Read out of the component's baked {@code bones[]} rather than looked up by name: the
     * importer wrote that array when it built the rig, and joint index is positional. Matching by
     * name here would be a second, guessing answer to a question that already has a stated one.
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

    private final com.lowdragmc.entitystudio.gui.editor.view.BoneObjects boneObjects =
            new com.lowdragmc.entitystudio.gui.editor.view.BoneObjects();

    /**
     * The joints the previewed meshes are actually <b>skinned to</b> — Unreal's
     * {@code FSkeletonTreeBoneItem::IsBoneWeighted}, which is the question its skeleton tree greys a
     * bone on ({@code SkeletonTreeBoneItem.cpp:290-337, 550-565}): does any vertex give this bone a
     * non-zero weight.
     *
     * <p>Read off the renderers rather than off the source asset, so it answers for the model that
     * is on screen. A mesh's {@code JOINTS_0} bytes index the mesh's <b>own</b> joint-name table
     * (glTF's skin order), which is why the answer is a set of names and not of indices.
     *
     * <p>Cached against the tree that produced it: this walks every vertex of every submesh, which
     * is fine once per model and not fine once per frame.
     */
    public java.util.Set<String> weightedJoints() {
        ESObject root = previewRoot;
        if (root == null) {
            return java.util.Set.of();
        }
        // ⚠️ An EMPTY answer is never cached. A renderer resolves its mesh lazily, so the first few
        // ticks after a tree is built report nothing skinned to anything — latching that would grey
        // the whole skeleton tree for the life of the tab, which is exactly what it did.
        if (root == weightedFor && !weighted.isEmpty()) {
            return weighted;
        }
        java.util.Set<String> found = new java.util.HashSet<>();
        root.forEachInSubtree(object -> {
            var renderer = object.getComponent(com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase.class);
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
     * <p>⚠️ <b>An {@code ITransform}, and deliberately not the bone's own.</b> The scene editor
     * points its gizmo at {@code ESObject.transform()}, which is right there and wrong here:
     * {@code ESTransform} <b>refuses</b> world-space writes while an animation drives the bone, so
     * the drag would silently do nothing. This viewport hands it a {@link JointPoseHandle} instead —
     * see that class for why a clip editor is exactly the case that interface was separated out for.
     */
    public void focusJoint(@Nullable com.lowdragmc.lowdraglib2.math.ITransform target) {
        if (sceneEditor == null) {
            return;
        }
        gizmoTarget = target;
        installedGizmo = target;
        sceneEditor.setTransformGizmoTarget(target);
    }

    /** What was last handed to the scene editor, so {@link #reconcileGizmo} only writes on a change. */
    @Nullable
    private com.lowdragmc.lowdraglib2.math.ITransform installedGizmo;

    /**
     * <b>Takes the gizmo off a placement that has stopped being one, and gives it back when it is one
     * again</b> — per frame, because what decides is a field of the notify.
     *
     * <p>An attack window placed on a bone has offsets to drag; the same window switched to swinging
     * the prefab's own colliders has the same fields driving nothing, and a gizmo that writes fields
     * nothing reads is worse than no gizmo. That switch is a row in the Inspector rather than a
     * re-selection, so it cannot be decided when the notify is inspected — see
     * {@code NotifyTrackEditor.placeInViewport}.
     *
     * <p>⚠️ Only on a change. Writing the target every frame would restart whatever the gizmo is in the
     * middle of.
     */
    private void reconcileGizmo() {
        if (sceneEditor == null) {
            return;
        }
        var wanted = com.lowdragmc.entitystudio.gui.editor.view.PreviewAttackVolume.placementIsLive(gizmoTarget)
                ? gizmoTarget
                : gizmoFallback.get();
        if (wanted != installedGizmo) {
            installedGizmo = wanted;
            sceneEditor.setTransformGizmoTarget(wanted);
        }
    }

    /** What the gizmo returns to when a timeline row lets go of it — installed by the view that owns the recorder. */
    public void setGizmoFallback(java.util.function.Supplier<com.lowdragmc.lowdraglib2.math.ITransform> fallback) {
        gizmoFallback = fallback;
    }

    // ---- TimelineHost.Preview: what a timeline row places against, and the gizmo it may borrow

    @Override
    @Nullable
    public com.lowdragmc.entitystudio.core.notify.BoneLocator bones() {
        AnimationComponent current = driver;
        return current == null ? null : current.notifyEnvironment().bones();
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
    public void focusTransform(
            @Nullable com.lowdragmc.lowdraglib2.math.ITransform target,
            @Nullable com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost.GizmoDrag drag) {
        if (gizmoBracket != null) {
            gizmoBracket.listen(target == null ? null : drag);
        }
        focusJoint(target != null ? target : gizmoFallback.get());
    }

    /**
     * What was last handed to the transform gizmo — used by the client autotest harness.
     *
     * <p>The gizmo itself is not reachable from outside {@link SceneEditor}, and the interesting
     * half is on this side anyway: joint name → joint index → the component's baked {@code bones[]}
     * → the object. Every step of that can come back null, and a gizmo that is simply not on
     * anything looks exactly like one nobody has dragged yet.
     */
    @Nullable
    public com.lowdragmc.lowdraglib2.math.ITransform gizmoTarget() {
        // ⚠️ What the gizmo is ON, not what was last handed over: a placement that has stopped being
        // one is taken off the gizmo per frame ({@link #reconcileGizmo}) while the handle is still
        // remembered, and "is there a gizmo on this" is a question about the screen.
        return installedGizmo;
    }
}
