package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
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
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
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
public class ClipPreviewPanel extends UIElement {

    private static final int PLATFORM_RANGE = 3;
    /** A row of buttons: `Button` is 14 tall by default, and a bar has to leave room for one. */
    static final float BAR_HEIGHT = 18f;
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
    /** The tree's owner — held so it can be freed; see {@link #rebuild}. */
    @Nullable
    private PrefabInstance previewTree;
    @Nullable
    private AnimationComponent driver;
    private String builtFrom = NEVER_BUILT;

    /** What {@link #focusJoint} last put the gizmo on; see {@link #gizmoTarget()}. */
    @Nullable
    private com.lowdragmc.lowdraglib2.math.ITransform gizmoTarget;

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
        TrackedDummyWorld level = new TrackedDummyWorld();
        sceneEditor.scene.createScene(level).setTickWorld(true).useCacheBuffer();
        buildPlatform(level);
        adapter = new PrefabSceneAdapter(sceneEditor);
        addChild(buildGizmoBar());
        addChild(sceneEditor);

        addEventListener(UIEvents.TICK, e -> tick());
    }

    /**
     * <b>Key</b> and <b>Reset</b>, and a count of what is waiting for them.
     *
     * <p>⚠️ <b>No Move / Rotate / Scale toggles.</b> There were three here, drawn as the letters
     * M/R/S, under a comment claiming LDLib2 has no gizmo glyphs. It has them —
     * {@code Icons.TRANSFORM_TRANSLATE/ROTATE/SCALE} — and {@code SceneEditor.initGizmos()} already
     * builds that exclusive toggle group, with a local/global space toggle beside it, in the
     * viewport's own gizmo bar. So these were a second, uglier set of controls for a setting the
     * scene editor already owns, kept in sync by polling it every tick.
     */
    private UIElement buildGizmoBar() {
        UIElement bar = new UIElement();
        bar.setId("es_clip_gizmo_bar");
        bar.addClass("es-clip-gizmo-bar");
        bar.layout(l -> {
            l.widthPercent(100);
            l.height(BAR_HEIGHT);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });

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
        // ⚠️ The tick listener is on the BAR, not on the label. A hidden element stops receiving
        // ticks, so a label that hides itself can never decide to come back — it went dark on the
        // first frame (nothing posed yet) and stayed dark forever, which reads as "I moved nothing".
        bar.addEventListener(UIEvents.TICK, e -> posed.setDisplay(posedCount() > 0));

    // ⚠️ Buttons here take NO layout override. `Button`'s own constructor already sets height 14,
    // padding 2, justify CENTER and `adaptiveWidth` on its text — so a bare Button is exactly
    // "14 tall, as wide as its label". Every width/height this file used to pass was fighting that
    // default, which is why the text sat cramped against the edges.
        Button key = new Button();
        key.setText("es.clip.key.button").setOnClick(e -> onKey.run()).setId("es_clip_key");
        key.style(style -> style.tooltips(Component.translatable("es.clip.key.tips")));

        Button reset = new Button();
        reset.setText("es.clip.key.reset.button").setOnClick(e -> onReset.run())
                .setId("es_clip_key_reset");
        reset.style(style -> style.tooltips(Component.translatable("es.clip.key.reset.tips")));

        bar.addChildren(spacer, posed, key, reset);
        return bar;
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
    private Runnable onKey = () -> {
    };
    private Runnable onReset = () -> {
    };

    public void setPoseActions(Runnable onKey, Runnable onReset) {
        this.onKey = onKey;
        this.onReset = onReset;
    }

    /** Checker platform at y=-1, the same one the main viewport uses, so a model rests on it. */
    private void buildPlatform(TrackedDummyWorld level) {
        int i = 0;
        for (int x = -PLATFORM_RANGE + 1; x < PLATFORM_RANGE; x++) {
            for (int z = -PLATFORM_RANGE + 1; z < PLATFORM_RANGE; z++) {
                var block = i++ % 2 == 0 ? Blocks.GRAY_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE;
                level.setBlockAndUpdate(new BlockPos(x, -1, z), block.defaultBlockState());
            }
        }
        if (sceneEditor != null) {
            sceneEditor.scene.setRenderedCore(
                    level.getFilledBlocks().longStream().mapToObj(BlockPos::of).toList());
        }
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
        String rig = state.previewMeshRef() + "\n" + state.previewSkeletonRef();
        if (!rig.equals(builtFrom)) {
            builtFrom = rig;
            rebuild(state.previewMeshRef(), state.previewSkeletonRef());
        }
        AnimationComponent current = driver;
        if (current != null) {
            if (state.isPlaying()) {
                // PrefabSceneAdapter's per-frame walk advances it — an editor document is on
                // neither ESLevelRuntime nor ESFrameDriver, so the adapter is what pumps it, and
                // AnimationComponent.updateFrame is where the time lands. The playhead follows the
                // component rather than the other way round, or the two would fight over one number.
                // NORMALISED, because a looping clip's playhead is raw monotonic time and keeps
                // counting past the duration — the ruler would show it stuck at the end forever.
                state.setPlayhead(state.document.toAsset().normalizeTime(current.getTime()));
                if (!current.isPlaying()) {
                    state.setPlaying(false);   // a non-looping clip ran out and stopped itself
                }
            } else {
                current.setTime(state.playhead());
            }
        }
        if (adapter != null) {
            // structure changes register scene objects into the very map the scene iterates while
            // rendering, so the mirror is reconciled on the UI tick and never mid-frame
            adapter.syncStructure();
        }
        frameCameraWhenReady();
    }

    /**
     * A notify the preview just fired, back to the document object the timeline drew.
     *
     * <p>Matched on id <b>and</b> time rather than by index: {@code toAsset} happens to build the
     * event array in notify order today, and a highlight that lights the wrong marker the day it
     * stops doing so would be a very quiet lie. Two notifies that genuinely agree on both light
     * together, which is the honest answer — they are indistinguishable to everything downstream too.
     */
    private void onNotifyFired(com.lowdragmc.entitystudio.core.clip.ClipEvent event) {
        for (ClipDocument.Notify notify : state.document.notifies()) {
            if (notify.id().equals(event.id())
                    && Math.abs(notify.time() - event.time()) <= ClipDocument.TIME_EPSILON) {
                state.notifyFired(notify);
            }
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
            current.setTime(0f);
        }
    }

    // ------------------------------------------------------------------ the private preview world

    private void rebuild(String meshRef, String skeletonRef) {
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
        if (meshRef.isEmpty()) {
            return;
        }
        ESObject root = new ESObject("Preview");
        // its own owner with its own play gate: this viewport has its own transport and must not
        // follow the Scene view's. Adopted BEFORE the model is built into it — a child inherits the
        // tree from its parent, so objects added to an unowned root resolve nothing.
        PrefabInstance tree = PrefabInstance.forEditor(state::isPlaying).adopt(root);
        ESObject modelRoot = PrefabBuilder.instantiate(root, meshRef, skeletonRef);
        if (modelRoot == null) {
            // the mesh reference does not resolve. An empty viewport with no explanation is the
            // worst answer, so say which of the two settings could not be met.
            EntityStudio.LOGGER.warn("clip preview: mesh '{}' does not resolve, so there is nothing"
                    + " to draw. Pick one in Basic Settings.", meshRef);
            return;
        }
        // PrefabBuilder leaves exactly the component this editor wants: a clip player already wired
        // to the bones it just made. It is taken over rather than replaced — that bones[] array was
        // written while both halves were in hand, and rebuilding it by name here would be the
        // guessing this project keeps deleting.
        AnimationComponent component = modelRoot.getComponent(AnimationComponent.class);
        if (component == null) {
            return;
        }
        component.setLiveClip(state.document::toAsset);
        component.setEventListener(this::onNotifyFired);
        previewTree = tree;
        previewRoot = root;
        driver = component;
        framesPending = 3;
        lastObjectCount = -1;
        if (adapter != null) {
            adapter.show(tree);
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
        float extent = Math.max(bounds[4] - bounds[1],
                Math.max(bounds[3] - bounds[0], bounds[5] - bounds[2]));
        sceneEditor.scene.setZoom(Math.max(1.5f, extent * 1.9f));   // headroom, not flush to the edge
    }

    // ------------------------------------------------------------------ accessors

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
        var bones = current.bones();
        if (jointIndex >= bones.length || bones[jointIndex] == null) {
            return null;
        }
        return bones[jointIndex].resolve(root);
    }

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
            var renderer = object.getComponent(
                    com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase.class);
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
        sceneEditor.setTransformGizmoTarget(target);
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
        return gizmoTarget;
    }
}
