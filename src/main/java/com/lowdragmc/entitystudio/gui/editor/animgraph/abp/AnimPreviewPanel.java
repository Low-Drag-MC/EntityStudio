package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewGrid;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import net.minecraft.client.renderer.LightTexture;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;


/**
 * The blueprint's own preview viewport — Unreal Persona's Preview Scene, one per open document.
 *
 * <p>It owns everything: its own {@link ESObject} tree (instantiated from the blueprint's
 * {@code previewSource} Source Model via {@link PrefabBuilder}), its own
 * {@link AnimationBlueprintComponent} driving that tree from the <b>live, unsaved</b> document,
 * and its own transport. It reads nothing from the currently open prefab.
 *
 * <p>That independence is the point. The previous version borrowed a prefab object that happened
 * to reference this asset, which meant the answer to "what model and skeleton does the preview
 * use?" was "whatever the open prefab decided" — and no prefab meant no preview at all. Now the
 * blueprint answers it, and the preview is live regardless of the Scene's own play state.
 */
public class AnimPreviewPanel extends UIElement {

    private final AnimationBlueprint blueprint;
    @Nullable
    private final Scene scene;
    /** Root of the preview's private object tree; null until a preview source resolves. */
    @Nullable
    private PrefabInstance previewTree;
    @Nullable
    private AnimationBlueprintComponent driver;
    /**
     * No source ref can equal this, so the first tick always builds — including for {@code ""}.
     *
     * <p>⚠️ Written as an escape, not as the character. A raw NUL byte compiles and runs correctly
     * and makes the whole source file <b>binary</b> to git, grep and every diff viewer, so a
     * reviewer sees "Binary files differ" instead of the change — the clip preview documents the
     * same trap. This used to be a single space, which is a value a resource path could hold.
     */
    private static final String NEVER_BUILT = "\u0000";
    /**
     * The subject the current tree was built from, so we rebuild only when it changes.
     *
     * <p>Both halves, joined: the model AND the rig override. Keying on the model alone meant
     * pointing a blueprint at a copied skeleton did nothing until the model was also changed.
     */
    private String builtFrom = NEVER_BUILT;
    /** Counts down to the frame the camera is framed on (bone poses must exist first). */
    private int framesPending;
    /** Object count the framing last saw, so a tree that is still assembling re-arms it. */
    private int lastObjectCount = -1;
    /** Play the graph on the spot instead of letting root motion carry the preview object away. */
    private boolean previewInPlace = true;

    public AnimPreviewPanel(AnimationBlueprint blueprint) {
        this(blueprint, true);
    }

    /**
     * @param withTransport false for a viewport whose subject does not play — the blend profile
     *                      editor judges a mask against the reference pose, and Play / Stop / In
     *                      Place there are three buttons that can only do nothing.
     */
    public AnimPreviewPanel(AnimationBlueprint blueprint, boolean withTransport) {
        this.blueprint = blueprint;
        addClass("es-abp-preview");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100)
                .flexDirection(FlexDirection.COLUMN));

        // headless guard (GameTest server constructs views without a client)
        if (Minecraft.getInstance() == null) {
            scene = null;
            return;
        }

        if (withTransport) {
            addChild(createTransportRow());
        }

        scene = new Scene();
        scene.setRenderFacing(false);
        scene.setRenderSelect(false);
        scene.createScene(new TrackedDummyWorld());
        scene.setCameraYawAndPitch(35f, 15f);
        Style.defaultPipeline(scene.getLayout(), l -> l.widthPercent(100).flex(1));
        var renderer = scene.getRenderer();
        if (renderer != null) {
            // registered on the renderer directly — Scene.setAfterWorldRender only fires with
            // core blocks present, and this preview renders none (ShaderPreviewTool pattern)
            renderer.setAfterWorldRender(r -> drawPreview());
        }
        addChild(scene);

        addEventListener(UIEvents.TICK, e -> tick());
    }

    private UIElement createTransportRow() {
        UIElement row = new UIElement();
        row.layout(l -> {
            l.widthPercent(100);
            l.height(14);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        Button play = new Button();
        play.setText("es.abp.preview.play")
                .setOnClick(e -> {
                    AnimationBlueprintComponent current = driver;
                    if (current != null) {
                        if (current.isPlaying()) {
                            current.pause();
                        } else {
                            current.play();
                        }
                    }
                })
                .layout(l -> {
                    l.width(36);
                    l.height(12);
                });
        Button stop = new Button();
        stop.setText("es.abp.preview.stop")
                .setOnClick(e -> {
                    AnimationBlueprintComponent current = driver;
                    if (current != null) {
                        current.stop();
                    }
                })
                .layout(l -> {
                    l.width(36);
                    l.height(12);
                });
        // Persona's "Process Root Motion", inverted: on = the character walks on the spot. Default
        // on, because authoring a locomotion graph means watching the cycle, not chasing it — and
        // with no montages the document's default mode leaves the travel in the pose.
        Button inPlace = new Button();
        inPlace.setText("es.abp.preview.in_place")
                .setOnClick(e -> {
                    previewInPlace = !previewInPlace;
                    AnimationBlueprintComponent current = driver;
                    if (current != null) {
                        current.setPreviewInPlace(previewInPlace);
                    }
                })
                .layout(l -> {
                    l.width(52);
                    l.height(12);
                });
        inPlace.style(style -> style.overlayTexture(DynamicTexture.of(() ->
                previewInPlace ? ColorPattern.T_GREEN.rectTexture() : IGuiTexture.EMPTY)));

        Label subject = new Label();
        subject.bindDataSource(SupplierDataSource.of(() -> Component.literal(
                previewTree == null ? "-" : AssetLookup.displayName(blueprint.previewSource()))));
        subject.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        subject.layout(l -> l.flex(1));
        row.addChildren(play, stop, inPlace, subject);
        return row;
    }

    // ---- the private preview world

    private void tick() {
        String subject = blueprint.previewSource() + '\n' + blueprint.targetSkeleton();
        if (!subject.equals(builtFrom)) {
            builtFrom = subject;
            rebuildPreview(blueprint.previewSource());
        }
        ESObject root = previewTree == null ? null : previewTree.root();
        if (root != null) {
            // NOTE: the tree is advanced per FRAME, in drawPreview — not here. This callback is the
            // UI tick (20 Hz), and evaluating the pose at 20 Hz while the viewport redraws at the
            // monitor's rate is visibly stepped: the animation stutters even though the frame rate
            // is fine. The real Scene never had this because LDLib drives its objects from the
            // render pass; this panel owns its own tree and has to do the same.
            // Re-arm whenever the tree grows. The bone objects the framing measures are mirrored
            // from the pose (doc 17 §5) and only appear once the graph has resolved, which is a
            // retry cooldown away — a fixed countdown framed on an empty tree and zoomed to 1.5.
            int[] count = {0};
            root.forEachInSubtree(object -> count[0]++);
            int objects = count[0];
            if (objects != lastObjectCount) {
                lastObjectCount = objects;
                framesPending = 3;
            }
            if (framesPending > 0 && --framesPending == 0) {
                frameCamera(root);
            }
        }
    }

    /**
     * Points the camera at the model instead of at a guessed fixed spot. Bone world positions only
     * mean anything after the tree has been updated at least once, hence the deferral — framing on
     * the build frame left the subject off to one side with its feet cut off.
     */
    private void frameCamera(ESObject root) {
        if (scene == null) {
            return;
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        boolean any = false;
        float[] bounds = {minX, minY, minZ, maxX, maxY, maxZ};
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
        minX = bounds[0];
        minY = bounds[1];
        minZ = bounds[2];
        maxX = bounds[3];
        maxY = bounds[4];
        maxZ = bounds[5];
        any = seen[0];
        if (!any) {
            return;
        }
        scene.setCenter(new Vector3f((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f));
        float extent = Math.max(maxY - minY, Math.max(maxX - minX, maxZ - minZ));
        // headroom so the silhouette is not flush against the pane edges
        scene.setZoom(Math.max(1.5f, extent * 1.9f));
    }

    @Nullable
    private java.util.function.Consumer<AnimationBlueprintComponent> onDriverBuilt;

    private void rebuildPreview(String sourceRef) {
        // ⚠️ Told, not dropped. This used to assign null over the old tree, which frees nothing a
        // component can notice: no onDisable, no onDestroy, and a PoseSourceComponent that never
        // hands its bones back — so every time the preview source was changed, the previous rig was
        // left frozen on a pose nothing would ever evaluate again. It is the same failure a
        // despawning entity had before PrefabInstance.destroy() existed, in the one place that was
        // still doing it by hand.
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        driver = null;
        if (sourceRef.isEmpty()) {
            return;
        }
        SourceModel source = AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
        if (source == null) {
            return;
        }
        ESObject root = new ESObject("Preview");
        // its own owner: this viewport has its own transport, so it must not follow the Scene's
        // play state, and it wants the editor's bone objects for camera framing and selection.
        // Adopted BEFORE the model is built into it — a child inherits the tree from its parent, so
        // objects added to an unowned root would resolve nothing until something re-adopted them
        PrefabInstance tree = PrefabInstance.forEditor(() -> true).adopt(root);
        // the same instantiation the Hierarchy uses when you drag a Source Model in: one object per
        // cached mesh, one per joint, and the components already wired to each other
        ESObject modelRoot = PrefabBuilder.instantiate(root, source);
        if (modelRoot == null) {
            return;
        }
        // An import brings its own single-clip Animation component so that a freshly imported model
        // already moves. In THIS viewport that component is a rival: the blueprint is the subject,
        // and one object may carry only one pose source (ESObject.addComponent enforces it), so the
        // driver below would simply be refused. Before the driver moved onto modelRoot the failure
        // was quieter and worse — the clip component sat nearer the meshes than the driver did, so
        // renderers resolved to it and the preview played the source's first clip forever, whatever
        // the graph did.
        // The import leaves a single-clip component driving this rig. The blueprint under edit is
        // the subject here, so it takes that component's place — and its rig with it, rather than
        // going looking for one.
        AnimationComponent clip = modelRoot.getComponent(AnimationComponent.class);
        // The blueprint's Target Skeleton wins when it names one — that is what the field is for.
        // Blank falls back to the model's own imported rig, which is what every blueprint did before
        // the field existed and what almost every one still wants.
        String override = blueprint.targetSkeleton();
        String skeletonRef = override.isEmpty() ? (clip == null ? "" : clip.skeletonRef()) : override;
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef(skeletonRef);
        if (clip != null) {
            component.copyRigFrom(clip);
            modelRoot.removeComponent(clip);
        }
        modelRoot.addComponent(component);
        if (!override.isEmpty() && clip != null && !override.equals(clip.skeletonRef())) {
            // ⚠️ The array copyRigFrom just took is indexed by the MODEL's joints. An override that
            // names a different rig — a different joint order, or a different character entirely —
            // would drive every bone from the wrong index and produce a silently scrambled preview.
            // Re-derived by name, which is the only thing the two rigs share.
            component.rebindByName(AssetLookup.findByRef(
                    com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource.INSTANCE,
                    override));
        }
        component.setPreviewInPlace(previewInPlace);   // before the first compile: the mode is baked in
        component.setLiveIr(this::translateLive);
        // the Event Graph is not in the IR — without this the preview would follow pose-graph
        // edits instantly and Event Graph edits never
        component.setLiveEventGraph(this::serializeLiveEventGraph);
        previewTree = tree;
        driver = component;
        framesPending = 3;
        lastObjectCount = -1;
        if (onDriverBuilt != null) {
            // before the first frame resolves the graph: anything the owner has to teach the
            // component (extra asset resolvers, for one) has to be in place by then, or the first
            // compile silently binds without it
            onDriverBuilt.accept(component);
        }
    }

    /**
     * The IR the open (unsaved) document currently translates to, or null when it does not
     * translate — a half-built graph is normal while editing, and the component keeps its last good
     * instance rather than blanking the preview.
     */
    @Nullable
    private net.minecraft.nbt.CompoundTag translateLive() {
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
    private net.minecraft.nbt.CompoundTag serializeLiveEventGraph() {
        try {
            return blueprint.eventGraph().graphModel.serializeNBT(
                    com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Called with each freshly built driver, before it compiles. The blend space editor uses this to
     * attach its live asset resolver.
     */
    public AnimPreviewPanel setOnDriverBuilt(
            @Nullable java.util.function.Consumer<AnimationBlueprintComponent> callback) {
        this.onDriverBuilt = callback;
        if (callback != null && driver != null) {
            callback.accept(driver);   // a driver built before the callback was set still needs it
        }
        return this;
    }

    /**
     * Gives this viewport's private tree back, for a document that is closing.
     *
     * <p>⚠️ <b>Told, not dropped</b> — the same rule {@link #rebuildPreview} already follows when it
     * swaps models, and the reason is the same: letting the tree become garbage frees nothing a
     * component can notice. No {@code onDisable}, no {@code onDestroy}, and a
     * {@code PoseSourceComponent} that never hands its bones back. Closing an editor tab was the one
     * path where that still happened, in all three viewports that use this panel — the swap path was
     * fixed and the close path was never wired up, because nothing about it looks wrong.
     *
     * <p>Idempotent, and it leaves the panel able to rebuild: a caller that disposes a panel still on
     * screen gets its preview back on the next tick rather than an empty viewport.
     */
    public void dispose() {
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        driver = null;
        builtFrom = NEVER_BUILT;
    }

    /** The live evaluation instance behind the preview — what the Preview Values panel writes to. */
    @Nullable
    public AnimationBlueprintComponent driver() {
        return driver;
    }

    /** Root of this viewport's private tree, or null while no preview source resolves. */
    @Nullable
    public ESObject previewRoot() {
        return previewTree == null ? null : previewTree.root();
    }

    @Nullable
    private java.util.function.BiConsumer<PoseStack, net.minecraft.client.renderer.MultiBufferSource> overlay;

    /**
     * Something extra to draw over the model, inside the scene's own render pass.
     *
     * <p>Called after the tree has been advanced and drawn, with the camera matrices active and
     * before the batch is ended — so a caller can write into the shared buffer source and have it
     * flushed with everything else. The blend profile editor draws its bone-weight skeleton here.
     *
     * <p>⚠️ A hook rather than a subclass on purpose: the panel owns the order of advance-then-draw
     * and the single {@code endBatch}, and both have already been the cause of a silent blank
     * viewport in this project. An overlay that could reorder them would be able to do it again.
     */
    public AnimPreviewPanel setOverlayRenderer(
            @Nullable java.util.function.BiConsumer<PoseStack, net.minecraft.client.renderer.MultiBufferSource> overlay) {
        this.overlay = overlay;
        return this;
    }

    // ---- drawing (inside the scene's render pass; camera matrices are active)

    private void drawPreview() {
        Minecraft mc = Minecraft.getInstance();
        var buffers = mc.renderBuffers().bufferSource();
        PoseStack poseStack = new PoseStack();
        if (scene != null) {
            // ground reference first, so the model's own translucent passes sort over it
            PreviewGrid.draw(poseStack, buffers, scene.getCenter(), scene.getZoom());
        }
        ESObject root = previewTree == null ? null : previewTree.root();
        if (root == null) {
            if (overlay != null) {
                overlay.accept(poseStack, buffers);   // it may have something to say about "nothing"
            }
            buffers.endBatch();
            return;
        }
        // advance, then draw — the reason the preview is as smooth as the viewport rather than as
        // coarse as the tick. Its own driver, because a preview tree is on no entity and in no level:
        // the frame driver walks ESLevelRuntime, and this is not in it. Vanilla's own clamp for a
        // stalled frame comes along with getRealtimeDeltaTicks — see ESFrameDriver.
        float deltaSeconds = com.lowdragmc.entitystudio.client.runtime.ESFrameDriver
                .frameSeconds();
        previewTree.updateFrame(deltaSeconds, true);
        previewTree.afterFrame(deltaSeconds);   // inline worker halves: the frame ends here too
        PrefabRenderWalk.render(root, new PrefabRenderContext(poseStack, buffers,
                LightTexture.FULL_BRIGHT, false,
                EditorVisibility::isHidden));
        if (overlay != null) {
            overlay.accept(poseStack, buffers);
        }
        buffers.endBatch();
    }
}
