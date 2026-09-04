package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The montage editor's viewport (doc 24 §4.7, §4.9.4): the preview rig with an animation blueprint
 * component whose graph is built here — {@code Slot(previewSlot) → Output}, Persona's preview
 * instance with its {@code SetMontagePreviewSlot} — and the document played on it as a montage,
 * through the same {@link MontagePlayer} a character in the world uses.
 *
 * <p>The transport is the player's: play is {@code Montage_Play}, the playhead is the instance's
 * position, a scrub is {@code SetPosition}, and the preview <b>follows the section links</b>
 * (a chain that returns to itself loops; one that does not blends out at its end), exactly as
 * {@code MontagePreview_PreviewNormal} does. An edit while playing restarts the instance from the
 * same position — Persona's {@code RestartPreview} — because the instance holds the asset it was
 * played from and the document has since become another one.
 *
 * <p>Root motion is discarded in the preview (the built graph's mode is Ignore), so a lunge plays
 * on the spot; Persona has the same default.
 */
public class MontagePreviewPanel extends UIElement implements TimelineHost.Preview {

    /** No source ref can equal this, so the first tick always builds — including for {@code ""}. */
    private static final String NEVER_BUILT = "\u0000";

    private final MontageEditorState state;
    @Nullable
    private final SceneEditor sceneEditor;
    @Nullable
    private final PrefabSceneAdapter adapter;

    @Nullable
    private ESObject previewRoot;
    @Nullable
    private PrefabInstance previewTree;
    @Nullable
    private AnimationBlueprintComponent driver;
    private String builtFrom = NEVER_BUILT;

    /** The graph the driver runs, rebuilt when the preview slot changes; identity is what the driver watches. */
    @Nullable
    private CompoundTag ir;
    private String irSlot = "";
    /** The asset the live instance was played from — a different one means the document was edited. */
    @Nullable
    private Montage playingAsset;
    @Nullable
    private AnimGraphInstance listeningTo;

    private int framesPending;
    private int lastObjectCount = -1;

    public MontagePreviewPanel(MontageEditorState state) {
        this.state = state;
        addClass("es-clip-preview");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100)
                .flexDirection(FlexDirection.COLUMN));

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
        sceneEditor.scene.createScene(new TrackedDummyWorld()).setTickWorld(true).useCacheBuffer();
        // ⚠️ BEFORE, never after: Scene.createScene has claimed the after-slot for the pass that
        // draws and advances every scene object — see ClipPreviewPanel for what taking it costs
        sceneEditor.scene.setBeforeWorldRender(scene -> drawGrid());
        // one invisible block so the world pass runs at all; see ClipPreviewPanel
        sceneEditor.scene.setRenderedCore(java.util.List.of(new net.minecraft.core.BlockPos(0, -1, 0)));
        adapter = new PrefabSceneAdapter(sceneEditor);
        addChild(sceneEditor);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    private void drawGrid() {
        if (sceneEditor == null) {
            return;
        }
        com.mojang.blaze3d.vertex.PoseStack poseStack = new com.mojang.blaze3d.vertex.PoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        com.lowdragmc.entitystudio.gui.editor.view.PreviewGrid.draw(poseStack, buffers,
                sceneEditor.scene.getCenter(), sceneEditor.scene.getZoom());
    }

    // ------------------------------------------------------------------ per-tick

    private void tick() {
        state.decayFiredNotifies();
        String rig = state.previewMeshRef() + "\n" + state.previewSkeletonRef();
        if (!rig.equals(builtFrom)) {
            builtFrom = rig;
            rebuild(state.previewMeshRef(), state.previewSkeletonRef());
        }
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            AnimGraphInstance instance = current.instance();
            if (instance != null && instance != listeningTo) {
                // a rebuilt graph is a new instance; the old one's listeners went with it
                instance.addNotifyListener(this::onNotifyFired);
                listeningTo = instance;
            }
            followTransport(current.montages());
        }
        if (adapter != null) {
            adapter.syncStructure();
        }
        frameCameraWhenReady();
    }

    /**
     * Keeps the transport and the instance in step: the playhead follows a playing instance; a
     * paused instance follows a scrubbed playhead; an edited document restarts the instance.
     */
    private void followTransport(MontagePlayer montages) {
        Montage asset = state.document.toAsset();
        if (playingAsset != null && playingAsset != asset) {
            restartWith(montages, asset);
        }
        MontageInstance instance = montages.instances().isEmpty() ? null : montages.instances().get(0);
        if (state.isPlaying()) {
            if (instance == null) {
                // ⚠️ Only when something WAS playing. A rebuilt preview (the author picked another
                // mesh) has no instance either, and treating that as "the chain ended" threw the
                // playhead to the end of the montage from wherever the author was looking.
                if (playingAsset != null) {
                    // blended out at the end of a chain that leads nowhere — Persona stops there too
                    state.setPlayhead(state.document.duration());
                }
                state.setPlaying(false);
                playingAsset = null;
                return;
            }
            state.setPlayhead(instance.position());
        } else if (instance != null) {
            if (Math.abs(instance.position() - state.playhead()) > MontageDocument.TIME_EPSILON) {
                montages.setPosition(state.playhead(), null);
            }
        } else if (asset.length() > 0f && asset.hasValidSlotSetup()) {
            // ⚠️ Paused and nothing to pose: a preview that has never been played, or one whose
            // chain ran out. Persona keeps a preview instance alive the whole time the editor is
            // open, so that a scrub always has something to move — without this, dragging the
            // playhead before the first press of Play changed the number and nothing else, and the
            // author had to play and pause once to make the timeline "work".
            restartWith(montages, asset);
        }
    }

    /** Persona's {@code RestartPreview}: the new asset, at the position the old one had reached. */
    private void restartWith(MontagePlayer montages, Montage asset) {
        MontageInstance old = montages.instances().isEmpty() ? null : montages.instances().get(0);
        float position = old == null ? state.playhead() : old.position();
        boolean paused = !state.isPlaying();
        montages.terminateAll();
        state.clearFiredNotifies();
        if (asset.length() > 0f && asset.hasValidSlotSetup()) {
            montages.play(asset, 1f, Math.min(position, asset.length()), true);
            montages.setPaused(paused, null);
            if (paused && !montages.instances().isEmpty()) {
                // ⚠️ A paused instance never blends in — its weight only climbs as it advances —
                // so a preview scrubbed before Play showed the number moving and the rig standing
                // in the source pose, exactly the symptom this instance exists to cure. Persona
                // shows the scrubbed frame at full weight; so does this.
                montages.instances().get(0).blend().setAlpha(1f);
            }
            playingAsset = asset;
        } else {
            playingAsset = null;
            state.setPlaying(false);
        }
    }

    /** A delivery the preview just made, back to the document object the timeline drew. */
    private void onNotifyFired(NotifyFire fire) {
        var event = fire.event();
        for (ClipDocument.Notify notify : state.document.notifies()) {
            if (notify.name().equals(event.name()) && notify.track() == event.track()
                    && Math.abs(notify.time() - event.time()) <= MontageDocument.TIME_EPSILON
                    && Math.abs(notify.duration() - event.duration()) <= MontageDocument.TIME_EPSILON) {
                state.notifyFired(notify, fire.phase());
            }
        }
    }

    // ------------------------------------------------------------------ transport

    @Override
    public void play() {
        AnimationBlueprintComponent current = driver;
        if (current == null) {
            return;
        }
        MontagePlayer montages = current.montages();
        Montage asset = state.document.toAsset();
        if (asset.length() <= 0f || !asset.hasValidSlotSetup()) {
            return;   // nothing on any slot: there is nothing to play, and Montage_Play says so too
        }
        if (playingAsset == null || montages.instances().isEmpty()) {
            float from = state.playhead();
            if (from >= state.document.duration() - MontageDocument.TIME_EPSILON) {
                from = 0f;
                state.setPlayhead(0f);
            }
            montages.terminateAll();
            state.clearFiredNotifies();
            montages.play(asset, 1f, from, true);
            playingAsset = asset;
        } else {
            montages.setPaused(false, null);
        }
        state.setPlaying(true);
    }

    @Override
    public void pause() {
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            current.montages().setPaused(true, null);
        }
        state.setPlaying(false);
    }

    @Override
    public void stop() {
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            current.montages().terminateAll();
        }
        playingAsset = null;
        state.clearFiredNotifies();
        state.setPlaying(false);
        state.setPlayhead(0f);
    }

    /** The document changed — the tick notices the new asset and restarts; nothing to do sooner. */
    @Override
    public void refresh() {
    }

    // ------------------------------------------------------------------ the private preview world

    private void rebuild(String meshRef, String skeletonRef) {
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        previewRoot = null;
        driver = null;
        listeningTo = null;
        playingAsset = null;
        if (adapter != null) {
            adapter.show(null);
        }
        if (meshRef.isEmpty() && skeletonRef.isEmpty()) {
            return;
        }
        ESObject root = new ESObject("Preview");
        PrefabInstance tree = PrefabInstance.forEditor(state::isPlaying).adopt(root);
        ESObject modelRoot = PrefabBuilder.instantiate(root, meshRef, skeletonRef);
        if (modelRoot == null) {
            EntityStudio.LOGGER.warn("montage preview: neither mesh '{}' nor skeleton '{}' resolves, so"
                    + " there is nothing to show. Pick them in Basic Settings.", meshRef, skeletonRef);
            return;
        }
        // the import leaves a single-clip component driving the rig; the montage's graph takes its
        // place and its rig with it — the same swap the blueprint preview makes
        AnimationComponent clip = modelRoot.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef(clip == null ? skeletonRef : clip.skeletonRef());
        if (clip != null) {
            component.copyRigFrom(clip);
            modelRoot.removeComponent(clip);
        }
        modelRoot.addComponent(component);
        component.setUpdateRateOptimization(false);
        component.setLiveIr(this::currentIr);
        component.resolveNow();
        previewTree = tree;
        previewRoot = root;
        driver = component;
        framesPending = 3;
        lastObjectCount = -1;
        if (adapter != null) {
            adapter.show(tree);
        }
    }

    /** The preview graph for the current preview slot; the same tag until the slot changes. */
    private CompoundTag currentIr() {
        String slot = state.document.previewSlot();
        if (ir == null || !slot.equals(irSlot)) {
            irSlot = slot;
            ir = buildIr(slot);
        }
        return ir;
    }

    /** {@code Slot(slot) → Output}, root motion ignored: the whole of Persona's montage preview graph. */
    static CompoundTag buildIr(String slot) {
        IRNode output = new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of());
        IRNode slotNode = new IRNode(UUID.randomUUID(), NodeTypeIds.SLOT, Map.of("slotName", slot));
        IRGraph graph = new IRGraph(IRGraph.CURRENT_VERSION, IRGraph.ANIMGRAPH, List.of(output, slotNode),
                List.of(new IRWire(slotNode.id(), "pose", output.id(), "result")), List.of(), Map.of(),
                RootMotionMode.IGNORE_ROOT_MOTION, List.of());
        return AnimGraphIRCodec.write(graph);
    }

    /** Lets the preview go — the tab is closing. */
    public void detach() {
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            current.montages().terminateAll();
            current.setLiveIr(null);
        }
        if (previewTree != null) {
            previewTree.destroy();
            previewTree = null;
        }
        driver = null;
        previewRoot = null;
    }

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
        if (sceneEditor == null) {
            return;
        }
        float[] bounds = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        boolean[] seen = {false};
        root.forEachInSubtree(object -> {
            Vector3f p = object.transform().worldPosition();
            bounds[0] = Math.min(bounds[0], p.x);
            bounds[1] = Math.min(bounds[1], p.y);
            bounds[2] = Math.min(bounds[2], p.z);
            bounds[3] = Math.max(bounds[3], p.x);
            bounds[4] = Math.max(bounds[4], p.y);
            bounds[5] = Math.max(bounds[5], p.z);
            seen[0] = true;
        });
        if (!seen[0]) {
            return;
        }
        sceneEditor.scene.setCenter(new Vector3f((bounds[0] + bounds[3]) / 2f,
                (bounds[1] + bounds[4]) / 2f, (bounds[2] + bounds[5]) / 2f));
        float extent = Math.max(bounds[4] - bounds[1], Math.max(bounds[3] - bounds[0], bounds[5] - bounds[2]));
        sceneEditor.scene.setZoom(Math.max(1.5f, extent * 1.9f));
    }

    // ------------------------------------------------------------------ accessors

    /** The blueprint component posing the preview, or null while no source model resolves. */
    @Nullable
    public AnimationBlueprintComponent driver() {
        return driver;
    }

    /** The montages of the preview's driver — what a test plays and asks. */
    @Nullable
    public MontagePlayer montages() {
        AnimationBlueprintComponent current = driver;
        return current == null ? null : current.montages();
    }

    @Nullable
    public Skeleton previewedSkeleton() {
        AnimationBlueprintComponent current = driver;
        return current == null ? null : current.poseSkeleton();
    }

    @Nullable
    public ESObject previewRoot() {
        return previewRoot;
    }

    @Nullable
    public SceneEditor sceneEditor() {
        return sceneEditor;
    }
}
