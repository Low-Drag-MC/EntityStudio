package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.notify.PreviewFxScrub;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
 * <p>Root motion is <b>processed by default</b> — Persona's "Process Root Motion", Loop and Reset:
 * the body follows the montage's travel and comes home when the montage loops or restarts. The
 * same three modes as the clip editor's, on the viewport's header; Ignore pins the body and Loop
 * lets it walk away. The graph extracts root motion from montages (the game's default mode) and
 * the driver's {@code setPreviewInPlace} decides whether the body consumes it.
 */
public class MontagePreviewPanel extends UIElement implements TimelineHost.Preview {

    /** No source ref can equal this, so the first tick always builds — including for {@code ""}. */
    private static final String NEVER_BUILT = "\u0000";

    private final MontageEditorState state;
    private final com.lowdragmc.entitystudio.gui.editor.view.BoneObjects boneObjects =
            new com.lowdragmc.entitystudio.gui.editor.view.BoneObjects();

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
    /** The preview's particle scene, for effect notifies; null on a headless server. */
    @Nullable
    private PreviewPhotonFx effects;

    private String builtFrom = NEVER_BUILT;

    /**
     * The preview slot the driver's blueprint was built for; a different one means rebuild it.
     *
     * <p>⚠️ Starts at {@link #NEVER_BUILT}, not {@code ""}. The preview slot <i>is</i> {@code ""}
     * until a montage names one, so an empty initial value makes "the slot has not changed" true on
     * the first frame and no blueprint is ever installed — a viewport with no driver, which looks
     * exactly like a montage that will not play. The IR supplier this replaced was guarded by a
     * separate {@code ir == null}; folding the two into one field lost that until the montage
     * editor's UI test said so.
     */
    private String irSlot = NEVER_BUILT;
    /** The asset the live instance was played from — a different one means the document was edited. */
    @Nullable
    private Montage playingAsset;

    @Nullable
    private AnimGraphInstance listeningTo;

    private int framesPending;
    private int lastObjectCount = -1;

    /** What a timeline row last put the gizmo on, or null — a montage's gizmo exists only for that. */
    @Nullable
    private com.lowdragmc.lowdraglib2.math.ITransform gizmoTarget;

    @Nullable
    private com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket gizmoBracket;

    /** The object the driver moves with root motion, and where it was put down — so Loop and Reset, a stop and a change of mode can put it back. */
    @Nullable
    private ESObject host;

    private final Vector3f hostHomePosition = new Vector3f();
    private final Quaternionf hostHomeRotation = new Quaternionf();
    /** The Process Root Motion mode the driver was last told; a change re-arms it and goes home. */
    @Nullable
    private RootMotionPreview.Process appliedProcess;
    /** The instance position last seen while playing — a jump backwards is the montage looping. */
    private float lastInstancePosition;

    public MontagePreviewPanel(MontageEditorState state) {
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
        // Photon's particle manager on the level BEFORE createScene copies it into the renderer;
        // an effect notify the montage crosses plays into it (PreviewPhotonFx)
        TrackedDummyWorld level = new TrackedDummyWorld();
        effects = PreviewPhotonFx.attach(level);
        sceneEditor.scene.createScene(level).setTickWorld(true).useCacheBuffer();
        // ⚠️ BEFORE, never after: Scene.createScene has claimed the after-slot for the pass that
        // draws and advances every scene object — see ClipPreviewPanel for what taking it costs
        sceneEditor.scene.setBeforeWorldRender(scene -> drawGrid());
        // one invisible block so the world pass runs at all; see ClipPreviewPanel
        sceneEditor.scene.setRenderedCore(List.of(new net.minecraft.core.BlockPos(0, -1, 0)));
        adapter = new PrefabSceneAdapter(sceneEditor);
        adapter.setAfterFrame(this::onFrame);
        // the rig's bones through the body while the Skeleton pane is on one of them
        adapter.setOverlay(this::drawSkeleton);
        // a montage is played, not posed: no transform gizmo, no gizmo bar (the clip editor keeps
        // its own, for keying bones) — until a timeline row borrows it for a notify, see focusTransform
        sceneEditor.disableTransformGizmo();
        gizmoBracket = new com.lowdragmc.entitystudio.gui.editor.view.GizmoDragBracket(sceneEditor);
        addChild(sceneEditor);
        // in the scene editor's own header, beside the projection selector, as the clip editor does
        sceneEditor.topBar.addChild(rootMotionProcessSelector());
        // ⚠️ One button, not three switches: their labels overlapped into a smear on a header that
        // already holds the projection and root-motion selectors — see PreviewOptionsMenu
        sceneEditor.topBar.addChild(com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.button(
                "es_montage_view_options",
                "es.preview.options",
                java.util.List.of(
                        new com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.Option(
                                "es.preview.skeleton", state::showSkeleton, state::setShowSkeleton),
                        new com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.Option(
                                "es.preview.fx_scrub", state::scrubFx, state::setScrubFx),
                        new com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu.Option(
                                "es.preview.fx_clear_on_loop", state::clearFxOnLoop, state::setClearFxOnLoop),
                        com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay.option())));
        com.lowdragmc.entitystudio.gui.editor.view.ViewAxes.attachTo(sceneEditor.scene);
        com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay.attachTo(
                sceneEditor,
                com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay.of(
                        adapter, this::previewRoot, this::previewedSkeleton, this::previewPhotonFx),
                com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay::isShown);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    /**
     * The previewed rig drawn through the body, the focused bone white — only while the Skeleton
     * pane is on a bone and the top bar's Bones switch is on. Bone objects by joint index out of the
     * driver's baked {@code bones[]}, as the skeleton editor reads them.
     */
    private void drawSkeleton(
            com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffers) {
        // ⚠️ Before the Bones switch is consulted: the selected Attack Window's volume and the warp
        // windows' paths are not part of the skeleton drawing and must not be hidden with it
        com.lowdragmc.entitystudio.gui.editor.view.PreviewAttackVolume.draw(poseStack, buffers, gizmoTarget);
        com.lowdragmc.entitystudio.gui.editor.view.PreviewWarpPaths.draw(
                poseStack, buffers, state.document.toAsset(), this::resolveClip, state.playhead(), host);
        String focused = state.focusedBone();
        Skeleton rig = previewedSkeleton();
        AnimationBlueprintComponent current = driver;
        ESObject root = previewRoot;
        if (!state.showSkeleton() || focused == null || rig == null || current == null || root == null) {
            return;
        }
        var bones = current.bones();
        com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.draw(
                poseStack,
                buffers,
                rig,
                joint -> boneObjects.get(bones, joint, root),
                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.focusing(focused),
                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.emphasising(focused));
    }

    /** Persona's Process Root Motion radio group, as the selector the clip editor already has. */
    private UIElement rootMotionProcessSelector() {
        return new com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<RootMotionPreview.Process>()
                .setCandidates(List.of(RootMotionPreview.Process.values()))
                .setValue(state.rootMotionProcess(), false)
                .setOnValueChanged(state::setRootMotionProcess)
                .setCandidateUIProvider(candidate -> new com.lowdragmc.lowdraglib2.gui.ui.elements.Label()
                        .textStyle(style -> style.textAlignHorizontal(
                                        com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER))
                        .setText(candidate == null ? "---" : candidate.translationKey()))
                .setId("es_montage_root_motion_process")
                .layout(l -> l.width(62).height(14))
                .style(style -> style.tooltips(
                        net.minecraft.network.chat.Component.translatable("es.clip.root_motion.process.tips")))
                .moveInlineAsDefault();
    }

    /** Puts the body back where it was put down. */
    private void resetHost() {
        ESObject current = host;
        if (current != null) {
            current.transform().localPosition(new Vector3f(hostHomePosition));
            current.transform().localRotation(new Quaternionf(hostHomeRotation));
        }
    }

    /** Tells the driver the current mode, and goes home when it changed — Persona resets the root transform on a mode change too. */
    private void applyRootMotionProcess(AnimationBlueprintComponent current) {
        RootMotionPreview.Process process = state.rootMotionProcess();
        if (process == appliedProcess) {
            return;
        }
        appliedProcess = process;
        current.setPreviewInPlace(process == RootMotionPreview.Process.IGNORE);
        // a change of mode starts the body over at the playhead: home for Ignore and Loop, the
        // travel-from-start for Loop and Reset
        resetHost();
        lastPlacedPosition = state.playhead();
        if (process == RootMotionPreview.Process.LOOP_AND_RESET) {
            placeHostAt(state.playhead());
        }
    }

    // ---- the transport's loop

    @Override
    public boolean canLoop() {
        return true;
    }

    @Override
    public boolean isLooping() {
        return state.loopPlayback();
    }

    @Override
    public void setLooping(boolean looping) {
        state.setLoopPlayback(looping);
    }

    private void drawGrid() {
        if (sceneEditor == null) {
            return;
        }
        com.mojang.blaze3d.vertex.PoseStack poseStack = new com.mojang.blaze3d.vertex.PoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        com.lowdragmc.entitystudio.gui.editor.view.PreviewGrid.draw(poseStack, buffers, sceneEditor.scene);
    }

    // ------------------------------------------------------------------ per-tick

    private void tick() {
        state.decayFiredNotifies();
        String rig = state.previewSubject() + "\n" + state.previewSkeletonRef();
        if (!rig.equals(builtFrom)) {
            builtFrom = rig;
            rebuild(state.previewSubject(), state.previewSkeletonRef());
        }
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            applyRootMotionProcess(current);
            applyPreviewSlot(current);
            AnimGraphInstance instance = current.instance();
            if (instance != null && instance != listeningTo) {
                // a rebuilt graph is a new instance; the old one's listeners went with it
                instance.addNotifyListener(this::onNotifyFired);
                listeningTo = instance;
            }
        }
        if (adapter != null) {
            adapter.syncStructure();
        }
        frameCameraWhenReady();
    }

    /**
     * Once per drawn frame, right after the adapter advanced the tree — not on the UI tick: a
     * playhead moved at 20 Hz over a viewport redrawing at the monitor's rate stepped seven frames
     * at a time.
     */
    private void onFrame() {
        reconcileGizmo();
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            followTransport(current.montages());
        }
        // ⚠️ After the transport, and after the tree's own frame — which is where the notify
        // dispatch spawned whatever the new playhead opened, with no age at all. The replay below
        // clears that along with everything else and puts back what the time actually calls for.
        fxScrub.follow(
                state.scrubFx(),
                state.isPlaying(),
                state.playhead(),
                state.document.version(),
                state.document.notifies());
    }

    /** Holds the effects to the playhead while the viewport's FX Scrub option is on. */
    private final PreviewFxScrub fxScrub = new PreviewFxScrub(new PreviewFxScrub.Scene() {
        @Override
        public PreviewPhotonFx effects() {
            return effects;
        }

        @Override
        public com.lowdragmc.entitystudio.core.notify.BoneLocator bones() {
            return MontagePreviewPanel.this.bones();
        }

        @Override
        public com.lowdragmc.entitystudio.core.notify.BoneLocator bonesAt(float seconds) {
            return MontagePreviewPanel.this.bonesAt(seconds);
        }

        @Override
        public ESObject body() {
            return MontagePreviewPanel.this.body();
        }

        @Override
        public PrefabInstance tree() {
            return previewTree;
        }
    });

    /**
     * Keeps the transport and the instance in step: the playhead follows a playing instance; a
     * paused instance follows a scrubbed playhead; an edited document restarts the instance.
     */
    private void followTransport(MontagePlayer montages) {
        Montage asset = state.document.toAsset();
        if (playingAsset != null && playingAsset != asset) {
            restartWith(montages, asset);
        }
        MontageInstance instance =
                montages.instances().isEmpty() ? null : montages.instances().get(0);
        if (state.isPlaying()) {
            if (instance == null) {
                // ⚠️ Only when something WAS playing. A rebuilt preview (the author picked another
                // mesh) has no instance either, and treating that as "the chain ended" threw the
                // playhead to the end of the montage from wherever the author was looking.
                if (playingAsset != null) {
                    if (state.loopPlayback()) {
                        // ⚠️⚠️ Back to where this run STARTED, not to zero. A montage is a set of
                        // sections an author previews one at a time, and starting over at the top
                        // meant that previewing the second or third stage of a chain was
                        // impossible: it played once and then looped the first stage for ever.
                        // ⚠️⚠️ The start of the section the run ENDED in — for a chain of sections
                        // that link to nothing that is the section being previewed, which is what an
                        // author means by "loop". Zero was wrong because it looped the first stage
                        // whichever stage you played; a remembered "where this run began" was wrong
                        // too, more subtly — an asset rebuild and a scrub both restart the instance,
                        // and both overwrote it with wherever the playhead happened to be.
                        fxScrub.looped(state.clearFxOnLoop());
                        restartAt(montages, asset, startOfRun(asset), false);
                        return;
                    }
                    // ⚠️⚠️⚠️ The end of the SECTION that ran out, which is where the runtime parks
                    // it — MontageInstance.advance, "ran off the end with nowhere to go: park just
                    // inside the last section". The montage's whole duration is a different place
                    // whenever the chain ended anywhere but the last section, and showing the
                    // author a pose the game will never hold is the worst thing a preview can do.
                    state.setPlayhead(endOfRun(asset));
                }
                state.setPlaying(false);
                playingAsset = null;
                return;
            }
            // Loop and Reset: the montage came back round (a section link led backwards) — the
            // body stands where playing to the new position from the start would have put it,
            // as Persona re-derives it from the section start on every loop
            boolean cameRound = instance.position() + MontageDocument.TIME_EPSILON < lastInstancePosition;
            if (state.rootMotionProcess() == RootMotionPreview.Process.LOOP_AND_RESET && cameRound) {
                placeHostAt(instance.position());
            }
            if (cameRound) {
                // a section link led backwards — the same round again, as far as the effects care
                fxScrub.looped(state.clearFxOnLoop());
            }
            lastInstancePosition = instance.position();
            lastInstanceSection = instance.currentSectionIndex();
            lastPlacedPosition = instance.position(); // the driver carried the body here itself
            state.setPlayhead(instance.position());
        } else if (instance != null) {
            // ⚠️⚠️⚠️ A montage that has begun blending out is not something to scrub — it is on its
            // way to contributing nothing, and its weight is what decides whether the body is posed
            // at all. Dragging the playhead across the end of a chain leaves exactly that: an
            // instance still valid enough for setPosition to move, with a weight already on its way
            // to zero, so the number and the effects follow the drag (both are driven by the
            // playhead) and the POSE stops answering. Reported as the pose freezing under a dragged playhead while the
            // effects kept up.
            //
            // ⚠️ And it does not recover on its own: the blend finishes on elapsed time, a paused
            // preview hands it none, so the instance never terminates and the branch below that
            // would have rebuilt it is never reached. Rebuilding here is what a scrub means — show
            // me the pose at this time.
            if (instance.isStopped()) {
                restartAt(montages, asset, state.playhead(), true);
                return;
            }
            if (Math.abs(instance.position() - state.playhead()) > MontageDocument.TIME_EPSILON) {
                montages.setPosition(state.playhead(), null);
            }
            // ⚠️ A scrub is a move, not a jump. The driver only delivers root motion while it
            // advances, so a playhead dragged from 1 s to 3 s used to leave the body standing where
            // 1 s had put it and go on from there — Persona applies the travel between the two
            // times when not playing, and so does this.
            if (Math.abs(state.playhead() - lastPlacedPosition) > MontageDocument.TIME_EPSILON) {
                placeHostAt(state.playhead());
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

    /** The montage position the body currently stands for; what a scrub moves it from. */
    private float lastPlacedPosition;

    /** The section the instance was last seen in, so its bounds are known once the instance is gone. */
    private int lastInstanceSection = -1;

    /** Where a run that ran out of links began: the start of the section it was in. */
    private float startOfRun(Montage asset) {
        return MontageTransportBounds.startOfSection(asset, lastInstanceSection);
    }

    /**
     * Where a run that ran out of links leaves the playhead: <b>just inside</b> the end of the
     * section it was in.
     *
     * <p>⚠️⚠️⚠️ Just inside, not on it. A section's end is the next section's start — the two share
     * the number — so parking exactly there is parking in the <i>next</i> section, on a frame this
     * run never played. Worse, it is a position that ends the moment it is played from, so pressing
     * Play again finished instantly and put the playhead straight back: the preview sat frozen on
     * the boundary and looked like looping had stopped working altogether. The runtime has always
     * known this and backs off by {@code KINDA_SMALL} for the same reason
     * ({@code MontageInstance.advance}: "park just inside the last section").
     */
    private float endOfRun(Montage asset) {
        return MontageTransportBounds.endOfSection(asset, lastInstanceSection, state.document.duration());
    }

    /**
     * Stands the body where root motion would have carried it by {@code position}: Ignore keeps it
     * home; Loop and Reset re-derives the travel from the start, as Persona does; Loop carries the
     * difference from wherever the body already stands, so it keeps what it walked.
     *
     * <p>⚠️ The whole of the travel, height included, as playing applies it
     * ({@code AnimationBlueprintComponent.applyRootMotion}). A clip whose source lifts it keeps its
     * height nowhere but here; built from the horizontal part alone, a scrub stood a flying montage on
     * the floor that played in the air.
     */
    private void placeHostAt(float position) {
        ESObject current = host;
        if (current == null) {
            lastPlacedPosition = position;
            return;
        }
        RootMotionPreview.Process process = state.rootMotionProcess();
        Montage asset = state.document.toAsset();
        if (process == RootMotionPreview.Process.IGNORE) {
            resetHost();
        } else if (process == RootMotionPreview.Process.LOOP_AND_RESET) {
            float[] travel = travelBetween(asset, 0f, position);
            Vector3f step = new Vector3f(travel[0], travel[1], travel[2]).rotate(new Quaternionf(hostHomeRotation));
            current.transform().localPosition(new Vector3f(hostHomePosition).add(step));
            current.transform().localRotation(new Quaternionf(hostHomeRotation).rotateY(travel[3]));
        } else {
            float[] travel = travelBetween(asset, lastPlacedPosition, position);
            Quaternionf rotation = new Quaternionf(current.transform().localRotation());
            Vector3f step = new Vector3f(travel[0], travel[1], travel[2]).rotate(rotation);
            current.transform().localPosition(new Vector3f(current.transform().localPosition()).add(step));
            current.transform().localRotation(rotation.rotateY(travel[3]));
        }
        lastPlacedPosition = position;
    }

    /**
     * {@code [dx, dy, dz, dyaw]} of the montage's root motion between two track positions — the same
     * arithmetic the player accumulates while advancing ({@link MontageRootMotion#accumulate}), so a
     * scrub lands the body exactly where playing there would have. Backwards is the travel back.
     */
    private float[] travelBetween(Montage asset, float from, float to) {
        float[] out = new float[4];
        if (asset.slotTrackCount() == 0) {
            return out;
        }
        boolean backwards = to < from;
        float low = backwards ? to : from;
        float high = backwards ? from : to;
        List<com.lowdragmc.entitystudio.core.montage.MontageSegment> segments =
                asset.slotTrack(0).segments();
        MontageRootMotion.SegmentClips clips =
                i -> i >= 0 && i < segments.size() ? resolveClip(segments.get(i).clipName()) : null;

        // ⚠️ The Root Motion Scale windows are applied, so the preview covers the ground the world
        // would — see MotionWarping.travelScaled for why a Skew Warp cannot be, and why this is the
        // one modifier a preview can honour.
        MotionWarping.travelScaled(asset, clips, low, high, MotionWarping.scan(asset, clips), out, new Vector3f());
        if (backwards) {
            for (int i = 0; i < 4; i++) {
                out[i] = -out[i];
            }
        }
        return out;
    }

    /** The segment clips as the driver's own tree resolves them — the same library the pose comes from. */
    @Nullable
    private com.lowdragmc.entitystudio.core.clip.Clip resolveClip(String ref) {
        PrefabInstance tree = previewTree;
        return tree == null ? null : tree.assets().get(ESAssetKinds.CLIP, ref);
    }

    /** Persona's {@code RestartPreview}: the new asset, at the position the old one had reached. */
    private void restartWith(MontagePlayer montages, Montage asset) {
        MontageInstance old =
                montages.instances().isEmpty() ? null : montages.instances().get(0);
        float position = old == null ? state.playhead() : old.position();
        restartAt(montages, asset, position, !state.isPlaying());
    }

    /** The asset from {@code position}, paused or not; the body stands where that position has it. */
    private void restartAt(MontagePlayer montages, Montage asset, float position, boolean paused) {
        montages.terminateAll();
        state.clearFiredNotifies();
        if (state.rootMotionProcess() != RootMotionPreview.Process.LOOP) {
            placeHostAt(position); // a restart is a fresh run; only Loop keeps what it walked
        } else {
            lastPlacedPosition = position;
        }
        lastInstancePosition = position;
        // ⚠️ Which section this run is in, so that when it runs out of links the transport knows
        // where that section starts and ends — see startOfRun / endOfRun.
        lastInstanceSection = asset.sectionIndexFromPosition(position);
        state.setPlayhead(position);
        if (asset.length() > 0f && asset.hasValidSlotSetup()) {
            followPreviewSlot(asset);
            montages.play(asset, 1f, Math.min(position, asset.length()), true);
            montages.setPaused(paused, null);
            scrubInstance = paused && !montages.instances().isEmpty();
            if (scrubInstance) {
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
        // by id, and only for a montage's own track: a segment clip's notify carries the clip's
        // ids, which are another document's, and an id that happens to match would be the wrong row
        if (!(fire.ref().source() instanceof Montage)) {
            return;
        }
        ClipDocument.NotifyItem notify = state.document.notifyById(fire.event().id());
        if (notify != null) {
            state.notifyFired(notify, fire.phase());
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
            return; // nothing on any slot: there is nothing to play, and Montage_Play says so too
        }
        followPreviewSlot(asset);
        // ⚠️ A scrub instance is replaced, not resumed: it was pinned to full weight so the
        // scrubbed frame would show, and resuming it would play the montage with no Blend In —
        // the author raises Blend In and sees nothing change
        if (playingAsset == null || montages.instances().isEmpty() || scrubInstance) {
            float from = state.playhead();
            if (from >= state.document.duration() - MontageDocument.TIME_EPSILON) {
                from = 0f;
                state.setPlayhead(0f);
            }
            montages.terminateAll();
            state.clearFiredNotifies();
            if (state.rootMotionProcess() != RootMotionPreview.Process.LOOP) {
                placeHostAt(from);
            } else {
                lastPlacedPosition = from;
            }
            lastInstancePosition = from;
            montages.play(asset, 1f, from, true);
            playingAsset = asset;
            scrubInstance = false;
        } else {
            montages.setPaused(false, null);
        }
        state.setPlaying(true);
    }

    /** Whether the instance on the player is the scrub stand-in at full weight, not a real play. */
    private boolean scrubInstance;

    /**
     * The preview listens on one slot. When that slot has nothing and another has segments —
     * the author added a second slot and put the content there — the preview follows the content
     * rather than playing a montage that poses nothing and saying nothing about why.
     */
    private void followPreviewSlot(Montage asset) {
        String slot = state.document.previewSlot();
        if (asset.isValidSlot(slot)) {
            return;
        }
        for (int i = 0; i < asset.slotTrackCount(); i++) {
            String candidate = asset.slotTrack(i).slot();
            if (asset.isValidSlot(candidate)) {
                state.setPreviewSlot(candidate);
                return;
            }
        }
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
            // terminateAll closes the branching-point windows; the queued ones — a Timed Effect on
            // a montage track — would otherwise stay open until the next dispatch, which a stopped
            // preview never makes
            if (current.instance() != null) {
                current.instance().endNotifyStates();
            }
        }
        if (state.rootMotionProcess() != RootMotionPreview.Process.LOOP) {
            placeHostAt(0f);
        } else {
            lastPlacedPosition = 0f;
        }
        playingAsset = null;
        state.clearFiredNotifies();
        state.setPlaying(false);
        state.setPlayhead(0f);
    }

    /** The document changed — the tick notices the new asset and restarts; nothing to do sooner. */
    @Override
    public void refresh() {}

    /** Persona's playback speed: the adapter scales every frame it feeds the tree, montage included. */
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
        if (previewTree != null) {
            previewTree.destroy();
        }
        previewTree = null;
        previewRoot = null;
        driver = null;
        host = null;
        appliedProcess = null;
        listeningTo = null;
        playingAsset = null;
        if (adapter != null) {
            adapter.show(null);
        }
        // the subject whole, with its own rig — one builder for every animation editor, see PreviewRig
        PreviewRig.Built built = PreviewRig.build(subject, skeletonRef, state::isPlaying);
        if (built == null) {
            if (!subject.isEmpty() || !skeletonRef.isEmpty()) {
                EntityStudio.LOGGER.warn(
                        "montage preview: {} with skeleton '{}' resolves to nothing to show."
                                + " Pick a model in Basic Settings.",
                        subject,
                        skeletonRef);
            }
            return;
        }
        // the montage's graph takes the subject's own pose source's place, and its rig with it —
        // the same swap the blueprint preview makes, with the by-name rebind when the skeleton is
        // not the subject's own
        AnimationBlueprintComponent component = PreviewRig.takeOver(built, new AnimationBlueprintComponent());
        component.putNotifyService(PreviewPhotonFx.class, effects);
        if (effects != null) {
            LivePhotonFx.of(built.tree()).bindLevel(effects.level());
        }
        // the body root motion moves, and where it stands now — Loop and Reset brings it back here
        host = built.driverHost();
        hostHomePosition.set(host.transform().localPosition());
        hostHomeRotation.set(host.transform().localRotation());
        appliedProcess = state.rootMotionProcess();
        component.setPreviewInPlace(
                appliedProcess == RootMotionPreview.Process.IGNORE); // before the first compile: the mode is baked in
        component.setUpdateRateOptimization(false);
        // ⚠️ Back to NEVER_BUILT so applyPreviewSlot installs one — a rebuilt driver is a fresh
        // component with no source, and remembering the slot from the previous one would leave it
        // with none at all
        irSlot = NEVER_BUILT;
        applyPreviewSlot(component);
        component.resolveNow();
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
     * Points the driver at {@code Slot(previewSlot) → Output}, rebuilding only when the slot moves.
     *
     * <p>⚠️ <b>Pushed, where the IR it replaced was pulled.</b> A live-IR supplier is polled by the
     * component, so changing the slot used to be noticed for us; a blueprint source is an object
     * the host hands over once, so noticing is now this panel's job. Missing it would leave the
     * preview playing into the previous slot — a montage that plays and is not seen, which looks
     * exactly like a montage that did not play.
     */
    private void applyPreviewSlot(AnimationBlueprintComponent component) {
        String slot = state.document.previewSlot();
        if (slot.equals(irSlot)) {
            return;
        }
        irSlot = slot;
        component.setBlueprintSource(MontagePreviewGraph.source(slot));
    }

    /** Lets the preview go — the tab is closing. */
    public void detach() {
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            current.montages().terminateAll();
            current.setBlueprintSource(null);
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
        if (sceneEditor != null) {
            PreviewCamera.frame(sceneEditor.scene, root);
        }
    }

    // ------------------------------------------------------------------ accessors

    /** The particle scene effect notifies play into here, for a test that counts what is in the air. */
    @Nullable
    public PreviewPhotonFx previewPhotonFx() {
        return effects;
    }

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

    // ---- TimelineHost.Preview: what a timeline row places against, and the gizmo it may borrow

    @Override
    @Nullable
    public com.lowdragmc.entitystudio.core.notify.BoneLocator bones() {
        AnimationBlueprintComponent current = driver;
        return current == null ? null : current.boneLocator();
    }

    /**
     * The pose the montage being previewed held at {@code seconds}, without moving anything.
     *
     * <p>⚠️ Sampled off the live instance's <b>asset and clip bindings</b> at another position —
     * {@link MontagePoseAt} — rather than by driving the instance there and back. Driving it would
     * fire notifies, accumulate root motion and disturb the blend, once per replayed effect per
     * frame of a drag.
     */
    @Nullable
    private com.lowdragmc.entitystudio.core.notify.BoneLocator bonesAt(float seconds) {
        AnimationBlueprintComponent current = driver;
        if (current == null) {
            return null;
        }
        List<MontageInstance> live = current.montages().instances();
        if (live.isEmpty()) {
            return null;
        }
        return com.lowdragmc.entitystudio.client.notify.MontagePoseAt.of(
                live.get(0), seconds, current.poseSkeleton(), current.poseRoot(), poseAtCache);
    }

    /** The clip bindings and cursors {@link #bonesAt} samples through, kept across frames. */
    private final com.lowdragmc.entitystudio.core.montage.MontagePose.Cache poseAtCache =
            new com.lowdragmc.entitystudio.core.montage.MontagePose.Cache();

    /**
     * <b>The body an FX or a gizmo hangs off</b> — the object the driver sits on, which is the one
     * root motion carries ({@link #host}), not the tree's root.
     *
     * <p>⚠️ It used to be {@code previewRoot}, and that was a real bug an author saw: root motion
     * moves {@link #host} (the pose source's object, {@code PreviewRig.Built.driverHost}) while
     * {@code previewRoot} is the {@code "Preview"} object the rig was built under and never moves.
     * The <b>live</b> dispatch anchors an FX to {@code ctx.host()}, which the driver sets to its own
     * owner ({@code AnimationBlueprintComponent.setHost(owner())}) — so a played FX travelled with
     * the body while the same FX replayed by a timeline drag ({@code PreviewFxScrub}, which asks
     * this) appeared back at the origin. The clip editor never had it: there, root motion moves
     * {@code previewRoot} itself, so both answers were the same object's ancestor chain.
     */
    @Override
    @Nullable
    public ESObject body() {
        return host != null ? host : previewRoot;
    }

    @Override
    @Nullable
    public Skeleton skeleton() {
        return previewedSkeleton();
    }

    /**
     * The gizmo exists in this viewport only while a timeline row has something to place — a
     * montage is played, not posed — so borrowing it switches it on and handing it back switches
     * it off, bar and all.
     */
    @Override
    public void focusTransform(
            @Nullable com.lowdragmc.lowdraglib2.math.ITransform target, @Nullable TimelineHost.GizmoDrag drag) {
        if (sceneEditor == null) {
            return;
        }
        gizmoTarget = target;
        if (gizmoBracket != null) {
            gizmoBracket.listen(target == null ? null : drag);
        }
        installGizmo(target);
    }

    /** What is on the scene editor right now — see {@link #reconcileGizmo}. */
    @Nullable
    private com.lowdragmc.lowdraglib2.math.ITransform installedGizmo;

    private void installGizmo(@Nullable com.lowdragmc.lowdraglib2.math.ITransform target) {
        if (sceneEditor == null) {
            return;
        }
        installedGizmo = target;
        if (target != null) {
            sceneEditor.enableTransformGizmo();
            sceneEditor.setTransformGizmoTarget(target);
        } else {
            sceneEditor.setTransformGizmoTarget((com.lowdragmc.lowdraglib2.math.ITransform) null);
            sceneEditor.disableTransformGizmo();
        }
    }

    /**
     * <b>The gizmo follows what the notify currently is, not what it was when it was clicked.</b>
     *
     * <p>An attack window's placement comes and goes with its {@code Attack Volume} mode, and that is a
     * row in the Inspector rather than a re-selection — so the decision has to be reconciled per frame.
     * Same reasoning and same helper as the clip editor's viewport; see
     * {@code PreviewAttackVolume.placementIsLive}.
     *
     * <p>⚠️ Only on a change, or the gizmo would be reset in the middle of a drag every frame.
     */
    private void reconcileGizmo() {
        var wanted = com.lowdragmc.entitystudio.gui.editor.view.PreviewAttackVolume.placementIsLive(gizmoTarget)
                ? gizmoTarget
                : null;
        if (wanted != installedGizmo) {
            installGizmo(wanted);
        }
    }

    /**
     * What the gizmo is <b>on</b>, or null — a test hook.
     *
     * <p>⚠️ Not what was last handed over: a placement that has stopped being one is taken off the
     * gizmo per frame ({@link #reconcileGizmo}) while the handle is still remembered.
     */
    @Nullable
    public com.lowdragmc.lowdraglib2.math.ITransform gizmoTarget() {
        return installedGizmo;
    }

    @Nullable
    public SceneEditor sceneEditor() {
        return sceneEditor;
    }
}
