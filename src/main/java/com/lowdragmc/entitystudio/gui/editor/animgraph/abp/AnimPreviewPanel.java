package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewGrid;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay;
import com.lowdragmc.entitystudio.gui.editor.view.TransportBar;
import com.lowdragmc.entitystudio.gui.editor.view.ViewAxes;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The blueprint's own preview viewport — Unreal Persona's Preview Scene, one per open document.
 *
 * <p>It owns everything: its own {@link ESObject} tree (built from the blueprint's
 * {@code previewSubject} — a Source Model or a Prefab — via {@link PreviewRig}), its own
 * {@link AnimationBlueprintComponent} driving that tree from the <b>live, unsaved</b> document,
 * and its own transport. It reads nothing from the currently open prefab.
 *
 * <p>That independence is the point. The previous version borrowed a prefab object that happened
 * to reference this asset, which meant the answer to "what model and skeleton does the preview
 * use?" was "whatever the open prefab decided" — and no prefab meant no preview at all. Now the
 * blueprint answers it, and the preview is live regardless of the Scene's own play state.
 *
 * <h2>The same viewport as the clip and montage editors</h2>
 *
 * <p>A {@link SceneEditor} with its projection selector (perspective / orthographic), the shared
 * ground grid and view axes, and the tree shown through {@link PrefabSceneAdapter} — which is also
 * what advances it, once per drawn frame. Its own gizmo bar is off: a blueprint's preview is a body
 * to look at, not a rig to pose. Before this the panel drew a hand-rolled {@code Scene} of its own,
 * with no projection switch and a transport of three words.
 *
 * <h2>Root motion</h2>
 *
 * <p>Persona's "Process Root Motion", the same three modes as the clip and montage editors and the
 * same default — <b>Loop and Reset</b> ({@code DebugSkelMeshComponent.cpp}: the requested mode from
 * the start). The graph's own root motion mode decides what is extracted; this only decides whether
 * the body consumes it: Ignore pins it (the driver's {@code setPreviewInPlace}), Loop lets it walk,
 * Loop and Reset walks and comes home when the animation loops. A graph has no loop of its own to
 * notice, so the owner may hand one in ({@link #setLoopPhase}) — the blend space editor does, with
 * its samples' shared phase — and otherwise the body comes home on restart.
 */
public class AnimPreviewPanel extends UIElement {

    /**
     * No subject can print like this, so the first tick always builds — including for none.
     *
     * <p>⚠️ Written as an escape, not as the character. A raw NUL byte compiles and runs correctly
     * and makes the whole source file <b>binary</b> to git, grep and every diff viewer.
     */
    private static final String NEVER_BUILT = "\0";

    private final AnimationBlueprint blueprint;

    @Nullable
    private final SceneEditor sceneEditor;

    @Nullable
    private final PrefabSceneAdapter adapter;

    /** This viewport's private object tree; null until a preview subject resolves. */
    @Nullable
    private PrefabInstance previewTree;

    @Nullable
    private AnimationBlueprintComponent driver;
    /** The preview's particle scene, for effect notifies; null on a headless server. */
    @Nullable
    private PreviewPhotonFx effects;
    /** The subject the current tree was built from — both halves, model AND rig override. */
    private String builtFrom = NEVER_BUILT;
    /** Counts down to the frame the camera is framed on (bone poses must exist first). */
    private int framesPending;
    /** Object count the framing last saw, so a tree that is still assembling re-arms it. */
    private int lastObjectCount = -1;

    private RootMotionPreview.Process rootMotionProcess = RootMotionPreview.Process.LOOP_AND_RESET;

    @Nullable
    private RootMotionPreview.Process appliedProcess;
    /** The object the driver moves with root motion, and where it was put down. */
    @Nullable
    private ESObject host;

    private final Vector3f hostHomePosition = new Vector3f();
    private final Quaternionf hostHomeRotation = new Quaternionf();
    /** What the owner says the animation's phase is, if it has one; a drop is a loop. */
    @Nullable
    private Supplier<Float> loopPhase;

    private float lastPhase = -1f;
    private float playRate = 1f;

    @Nullable
    private Consumer<AnimationBlueprintComponent> onDriverBuilt;

    @Nullable
    private BiConsumer<PoseStack, MultiBufferSource> overlay;

    public AnimPreviewPanel(AnimationBlueprint blueprint) {
        this(blueprint, true);
    }

    /**
     * @param withTransport false for a viewport whose subject does not play — the blend profile
     *                      editor judges a mask against the reference pose, and a transport there
     *                      is a row of buttons that can only do nothing.
     */
    public AnimPreviewPanel(AnimationBlueprint blueprint, boolean withTransport) {
        this(blueprint, withTransport, "es_abp_view_options");
    }

    /**
     * @param viewOptionsId what to call the View button, for an editor that opens this viewport
     *                      <b>beside</b> a blueprint's own — the skeleton editor does, and two
     *                      buttons under one name is a UI test aiming at whichever it finds first.
     */
    public AnimPreviewPanel(AnimationBlueprint blueprint, boolean withTransport, String viewOptionsId) {
        this.blueprint = blueprint;
        addClass("es-abp-preview");
        Style.defaultPipeline(
                getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        // headless guard (GameTest server constructs views without a client)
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
        // Photon's particle manager on the level BEFORE createScene copies it into the renderer;
        // an effect notify the blueprint crosses plays into it (PreviewPhotonFx)
        TrackedDummyWorld level = new TrackedDummyWorld();
        effects = PreviewPhotonFx.attach(level);
        sceneEditor.scene.createScene(level).setTickWorld(true).useCacheBuffer();
        // ⚠️ BEFORE, never after: Scene.createScene has claimed the after-slot for the pass that
        // draws and advances every scene object — see ClipPreviewPanel for what taking it costs
        sceneEditor.scene.setBeforeWorldRender(scene -> drawGrid());
        // one invisible block so the world pass runs at all; see ClipPreviewPanel
        sceneEditor.scene.setRenderedCore(List.of(new net.minecraft.core.BlockPos(0, -1, 0)));
        sceneEditor.scene.setCameraYawAndPitch(35f, 15f);
        // a body to look at, not a rig to pose: no transform gizmo, no gizmo bar
        sceneEditor.disableTransformGizmo();
        if (withTransport) {
            // a viewport that does not play has no root motion to process either
            sceneEditor.topBar.addChild(rootMotionProcessSelector());
        }
        // ⚠️ Whatever the transport says: a viewport that does not play still costs what it costs,
        // and the skeleton editor — the one built without a transport — is a viewport an author opens
        // precisely to look at a body. The clip and montage editors carry the same entry.
        // and Persona's Floor: the ground the grid draws and a Foot Placement stands on
        sceneEditor.topBar.addChild(PreviewOptionsMenu.button(
                viewOptionsId,
                "es.preview.options",
                List.of(
                        com.lowdragmc.entitystudio.gui.editor.view.PreviewFloor.option(),
                        PreviewStatsOverlay.option())));
        ViewAxes.attachTo(sceneEditor.scene);
        // ⚠️ The same menu the prefab viewport has, because this is the viewport a physics chain is
        // actually tuned in: a gizmo an author cannot switch on where they are looking is one they
        // will conclude does not exist.
        var gizmos = com.lowdragmc.entitystudio.gui.editor.view.GizmoOptions.button();
        if (gizmos != null) {
            sceneEditor.topBar.addChild(gizmos);
        }
        adapter = new PrefabSceneAdapter(sceneEditor);
        PreviewStatsOverlay.attachTo(
                sceneEditor,
                PreviewStatsOverlay.of(adapter, this::previewRoot, this::previewedSkeleton, this::previewPhotonFx),
                PreviewStatsOverlay::isShown);
        // no Hierarchy here, so nothing is ever the selected object — draw the gizmos that are
        // switched on rather than none of them, see PrefabSceneAdapter.setSelectionDriven
        adapter.setSelectionDriven(false);
        addChild(sceneEditor);
        if (withTransport) {
            addChild(new TransportBar(transport, "es_abp_preview").layout(l -> {
                l.widthPercent(100);
                l.height(16);
                l.paddingHorizontal(2);
            }));
        }

        addEventListener(UIEvents.TICK, e -> tick());
    }

    // ---- the viewport's controls

    /** Persona's Process Root Motion radio group, as the selector the clip editor already has. */
    private UIElement rootMotionProcessSelector() {
        return new com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<RootMotionPreview.Process>()
                .setCandidates(List.of(RootMotionPreview.Process.values()))
                .setValue(rootMotionProcess, false)
                .setOnValueChanged(this::setRootMotionProcess)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style -> style.textAlignHorizontal(
                                        com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER))
                        .setText(candidate == null ? "---" : candidate.translationKey()))
                .setId("es_abp_root_motion_process")
                .layout(l -> l.width(62).height(14))
                .style(style -> style.tooltips(Component.translatable("es.clip.root_motion.process.tips")))
                .moveInlineAsDefault();
    }

    public RootMotionPreview.Process rootMotionProcess() {
        return rootMotionProcess;
    }

    /** A view setting: what the body does with the graph's root motion. Applied on the next tick. */
    public void setRootMotionProcess(@Nullable RootMotionPreview.Process process) {
        this.rootMotionProcess = process == null ? RootMotionPreview.Process.LOOP_AND_RESET : process;
    }

    /**
     * Where the animation is in its cycle, in {@code [0, 1)}, for a subject that has a cycle — the
     * blend space editor hands in its samples' shared phase. Loop and Reset brings the body home
     * when it drops; without one, only a restart does.
     */
    public AnimPreviewPanel setLoopPhase(@Nullable Supplier<Float> phase) {
        this.loopPhase = phase;
        this.lastPhase = -1f;
        return this;
    }

    private final TransportBar.Target transport = new TransportBar.Target() {
        @Override
        public boolean isPlaying() {
            AnimationBlueprintComponent current = driver;
            return current != null && current.isPlaying();
        }

        @Override
        public void play() {
            AnimationBlueprintComponent current = driver;
            if (current != null) {
                current.play();
            }
        }

        @Override
        public void pause() {
            AnimationBlueprintComponent current = driver;
            if (current != null) {
                current.pause();
            }
        }

        /** Persona's ToFront on a graph: players to their start, state machines to Entry, playing state kept. */
        @Override
        public void toStart() {
            AnimationBlueprintComponent current = driver;
            if (current == null) {
                return;
            }
            boolean wasPlaying = current.isPlaying();
            current.stop();
            if (wasPlaying) {
                current.play();
            }
            if (rootMotionProcess != RootMotionPreview.Process.LOOP) {
                resetHost();
            }
            lastPhase = -1f;
        }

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
    };

    // ---- the private preview world

    private void tick() {
        String subject = blueprint.previewSubject() + "\n" + blueprint.targetSkeleton();
        if (!subject.equals(builtFrom)) {
            builtFrom = subject;
            rebuildPreview(blueprint.previewSubject());
        }
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            applyRootMotionProcess(current);
            watchLoop(current);
        }
        if (adapter != null) {
            // structure changes register scene objects into the very map the scene iterates while
            // rendering, so the mirror is reconciled on the UI tick and never mid-frame
            adapter.syncStructure();
        }
        ESObject root = previewRoot();
        if (root != null) {
            // NOTE: the tree is advanced per FRAME by the adapter, from the scene's render pass —
            // not here. This callback is the UI tick (20 Hz), and evaluating the pose at 20 Hz while
            // the viewport redraws at the monitor's rate is visibly stepped.
            // Re-arm whenever the tree grows: the bone objects the framing measures are mirrored
            // from the pose and only appear once the graph has resolved, which is a retry cooldown
            // away — a fixed countdown framed on an empty tree and zoomed to 1.5.
            int[] count = {0};
            root.forEachInSubtree(object -> count[0]++);
            if (count[0] != lastObjectCount) {
                lastObjectCount = count[0];
                framesPending = 3;
            }
            if (framesPending > 0 && --framesPending == 0 && sceneEditor != null) {
                PreviewCamera.frame(sceneEditor.scene, root);
            }
        }
    }

    /** Tells the driver the current mode, and goes home when it changed — Persona resets the root transform on a mode change too. */
    private void applyRootMotionProcess(AnimationBlueprintComponent current) {
        if (rootMotionProcess == appliedProcess) {
            return;
        }
        appliedProcess = rootMotionProcess;
        current.setPreviewInPlace(rootMotionProcess == RootMotionPreview.Process.IGNORE);
        resetHost();
        lastPhase = -1f;
    }

    /** Loop and Reset: the owner's phase dropped — the cycle came round — so the body goes home. */
    private void watchLoop(AnimationBlueprintComponent current) {
        if (loopPhase == null
                || rootMotionProcess != RootMotionPreview.Process.LOOP_AND_RESET
                || !current.isPlaying()) {
            lastPhase = -1f;
            return;
        }
        Float phase = loopPhase.get();
        if (phase == null) {
            return;
        }
        if (lastPhase >= 0f && phase + 1e-4f < lastPhase) {
            resetHost();
        }
        lastPhase = phase;
    }

    /** Puts the body back where it was put down. */
    private void resetHost() {
        ESObject current = host;
        if (current != null) {
            current.transform().localPosition(new Vector3f(hostHomePosition));
            current.transform().localRotation(new Quaternionf(hostHomeRotation));
        }
    }

    private void rebuildPreview(PreviewSubject subject) {
        // ⚠️ Told, not dropped. Assigning null over the old tree frees nothing a component can
        // notice: no onDisable, no onDestroy, and a PoseSourceComponent that never hands its bones
        // back — so every change of subject left the previous rig frozen on a pose nothing would
        // ever evaluate again.
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        driver = null;
        host = null;
        appliedProcess = null;
        lastPhase = -1f;
        if (adapter != null) {
            adapter.show(null);
        }
        // The subject whole — every mesh a source imported, or the prefab as assembled — on its own
        // rig, or the Target Skeleton when the blueprint names one: that is what the field is for,
        // and blank falls back to the subject's own rig. One builder for every animation editor.
        PreviewRig.Built built = PreviewRig.build(subject, blueprint.targetSkeleton(), () -> true);
        if (built == null) {
            return;
        }
        // The subject brings its own pose source — an import's single-clip component, a prefab's
        // blueprint component — and in THIS viewport that component is a rival: the blueprint under
        // edit is the subject, and one object may carry only one pose source. So the driver TAKES
        // ITS PLACE, and its rig with it — re-bound by name when the Target Skeleton is another rig.
        AnimationBlueprintComponent component = PreviewRig.takeOver(built, new AnimationBlueprintComponent());
        if (component.physicsAssetRef().isEmpty() && subject.kind() == PreviewSubject.Kind.SOURCE_MODEL) {
            // UE's preview mesh brings its physics asset, so a Rigid Body node simulates the moment it is placed; a
            // model
            // has no field for one here, so it is the asset made to preview this model (its editor's record), if any
            component.setPhysicsAssetRef(
                    com.lowdragmc.entitystudio.runtime.prefab.AssetRef.of(physicsAssetOf(subject)));
        }
        component.putNotifyService(PreviewPhotonFx.class, effects);
        if (effects != null) {
            LivePhotonFx.of(built.tree()).bindLevel(effects.level());
        }
        host = built.driverHost();
        hostHomePosition.set(host.transform().localPosition());
        hostHomeRotation.set(host.transform().localRotation());
        appliedProcess = rootMotionProcess;
        component.setPreviewInPlace(
                appliedProcess == RootMotionPreview.Process.IGNORE); // before the first compile: the mode is baked in
        component.setLiveIr(this::translateLive);
        // the Event Graph is not in the IR — without this the preview would follow pose-graph
        // edits instantly and Event Graph edits never
        component.setLiveEventGraph(this::serializeLiveEventGraph);
        // the floor under the feet follows the View menu's Floor, frame by frame
        component.setPreviewGround(com.lowdragmc.entitystudio.gui.editor.view.PreviewFloor::probe);
        previewTree = built.tree();
        driver = component;
        framesPending = 3;
        lastObjectCount = -1;
        if (adapter != null) {
            adapter.setTimeScale(playRate);
            adapter.show(built.tree());
        }
        if (onDriverBuilt != null) {
            // before the first frame resolves the graph: anything the owner has to teach the
            // component (extra asset resolvers, for one) has to be in place by then, or the first
            // compile silently binds without it
            onDriverBuilt.accept(component);
        }
    }

    /**
     * The physics asset whose editor previews {@code subject} — the first the library lists — else the one made with the
     * model on import, or {@code ""}.
     */
    private static String physicsAssetOf(PreviewSubject subject) {
        for (var entry : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource.INSTANCE)) {
            var path = com.lowdragmc.lowdraglib2.editor.resource.IResourcePath.parse(entry.getKey());
            if (subject.equals(com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta.previewSubject(path))) {
                return entry.getKey();
            }
        }
        return com.lowdragmc.entitystudio.gui.editor.importer.ImportPhysics.madeWith(subject.sourceRef());
    }

    /** The wireframe ground plane and the owner's overlay, inside the scene's render pass. */
    private void drawGrid() {
        if (sceneEditor == null || !com.lowdragmc.entitystudio.gui.editor.view.PreviewFloor.isShown()) {
            return;
        }
        PoseStack poseStack = new PoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        PreviewGrid.draw(poseStack, buffers, sceneEditor.scene);
    }

    /**
     * The IR the open (unsaved) document currently translates to, or null when it does not
     * translate — a half-built graph is normal while editing, and the component keeps its last good
     * instance rather than blanking the preview.
     */
    @Nullable
    private CompoundTag translateLive() {
        try {
            return AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * The open document's Event Graph, serialised — what the preview actually runs.
     *
     * <p>The graph model rather than any compiled form, because there is no compiled form: the Event
     * Graph is a KilaGraph blueprint and KilaGraph's interpreter walks the model. Serialising it is
     * also what makes the change detectable — an equal tag means nothing moved.
     */
    @Nullable
    private CompoundTag serializeLiveEventGraph() {
        try {
            return blueprint
                    .eventGraph()
                    .graphModel
                    .serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Called with each freshly built driver, before it compiles. The blend space editor uses this to
     * attach its live asset resolver.
     */
    public AnimPreviewPanel setOnDriverBuilt(@Nullable Consumer<AnimationBlueprintComponent> onDriverBuilt) {
        this.onDriverBuilt = onDriverBuilt;
        return this;
    }

    /**
     * Gives this viewport's private tree back, for a document that is closing.
     *
     * <p>⚠️ <b>Told, not dropped</b> — the same rule {@link #rebuildPreview} already follows when it
     * swaps models, and the reason is the same: letting the tree become garbage frees nothing a
     * component can notice. Idempotent, and it leaves the panel able to rebuild: a caller that
     * disposes a panel still on screen gets its preview back on the next tick rather than an empty
     * viewport.
     */
    public void dispose() {
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        driver = null;
        host = null;
        builtFrom = NEVER_BUILT;
        if (adapter != null) {
            adapter.show(null);
        }
    }

    /** The live evaluation instance behind the preview — what the Preview Values panel writes to. */
    /** The particle scene effect notifies play into here, for a test that counts what is in the air. */
    @Nullable
    public PreviewPhotonFx previewPhotonFx() {
        return effects;
    }

    /**
     * Which chain of the graph this viewport is looking at, by bound bone — see
     * {@code GizmoContext.chainFocus}. The editor that owns both this panel and the graph is what
     * knows; this panel only carries it to the viewport that draws.
     */
    public void setChainFocus(@Nullable Supplier<String> focus) {
        if (adapter != null) {
            adapter.setChainFocus(focus);
        }
    }

    @Nullable
    public AnimationBlueprintComponent driver() {
        return driver;
    }

    /** Root of this viewport's private tree, or null while no preview subject resolves. */
    @Nullable
    public ESObject previewRoot() {
        return previewTree == null ? null : previewTree.root();
    }

    /** The rig the body on screen is posed on — what the viewport's statistics count bones from. */
    @Nullable
    public Skeleton previewedSkeleton() {
        AnimationBlueprintComponent current = driver;
        return current == null ? null : current.poseSkeleton();
    }

    /** The viewport itself — its projection selector and header are the scene editor's. */
    @Nullable
    public SceneEditor sceneEditor() {
        return sceneEditor;
    }

    /** The transport's playback speed. */
    public float playRate() {
        return playRate;
    }

    /** The playback speed, for a viewport whose owner runs its own transport. */
    public void setPlayRate(float rate) {
        transport.setPlayRate(rate);
    }

    /** What the transport drives — play, pause, back to the start — for an owner that lays its own bar out. */
    public TransportBar.Target transport() {
        return transport;
    }

    /**
     * Something extra to draw over the model, inside the scene's own render pass — the blend
     * profile editor draws its bone-weight skeleton here. Called with the camera matrices active,
     * <b>after</b> the model's meshes and into the same buffer source, so an x-ray line lands on
     * top of the body rather than under it.
     */
    public AnimPreviewPanel setOverlayRenderer(@Nullable BiConsumer<PoseStack, MultiBufferSource> overlay) {
        this.overlay = overlay;
        if (adapter != null) {
            adapter.setOverlay(overlay);
        }
        return this;
    }

    /** Runs right after the preview's tree has been advanced, once a drawn frame — before the frame is drawn. */
    public AnimPreviewPanel setAfterFrame(@Nullable Runnable afterFrame) {
        if (adapter != null) {
            adapter.setAfterFrame(afterFrame);
        }
        return this;
    }
}
