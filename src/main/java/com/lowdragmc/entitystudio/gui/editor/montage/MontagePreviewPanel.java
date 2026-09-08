package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewCamera;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.entitystudio.client.notify.PreviewEffects;
import com.lowdragmc.entitystudio.client.notify.PreviewFxTimeline;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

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
    private PreviewEffects effects;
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
        // Photon's particle manager on the level BEFORE createScene copies it into the renderer;
        // an effect notify the montage crosses plays into it (PreviewEffects)
        TrackedDummyWorld level = new TrackedDummyWorld();
        effects = PreviewEffects.attach(level);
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
        sceneEditor.topBar.addChild(com.lowdragmc.entitystudio.gui.editor.view.PreviewToggles.toggle(
                "es_montage_fx_scrub", "es.montage.fx_scrub", state::scrubFx, state::setScrubFx));
        sceneEditor.topBar.addChild(com.lowdragmc.entitystudio.gui.editor.view.PreviewToggles.toggle(
                "es_montage_fx_clear_on_loop", "es.montage.fx_clear_on_loop",
                state::clearFxOnLoop, state::setClearFxOnLoop));
        sceneEditor.topBar.addChild(com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.toggle(
                "es_montage_show_skeleton", state::showSkeleton, state::setShowSkeleton));
        com.lowdragmc.entitystudio.gui.editor.view.ViewAxes.attachTo(sceneEditor.scene);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    /**
     * The previewed rig drawn through the body, the focused bone white — only while the Skeleton
     * pane is on a bone and the top bar's Bones switch is on. Bone objects by joint index out of the
     * driver's baked {@code bones[]}, as the skeleton editor reads them.
     */
    private void drawSkeleton(com.mojang.blaze3d.vertex.PoseStack poseStack,
                              net.minecraft.client.renderer.MultiBufferSource buffers) {
        String focused = state.focusedBone();
        Skeleton rig = previewedSkeleton();
        AnimationBlueprintComponent current = driver;
        ESObject root = previewRoot;
        if (!state.showSkeleton() || focused == null || rig == null || current == null || root == null) {
            return;
        }
        var bones = current.bones();
        com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.draw(poseStack, buffers, rig,
                joint -> joint < bones.length && bones[joint] != null ? bones[joint].resolve(root) : null,
                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.focusing(focused));
    }

    /** Persona's Process Root Motion radio group, as the selector the clip editor already has. */
    private UIElement rootMotionProcessSelector() {
        return new com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<RootMotionPreview.Process>()
                .setCandidates(List.of(RootMotionPreview.Process.values()))
                .setValue(state.rootMotionProcess(), false)
                .setOnValueChanged(state::setRootMotionProcess)
                .setCandidateUIProvider(candidate -> new com.lowdragmc.lowdraglib2.gui.ui.elements.Label()
                        .textStyle(style -> style
                                .textAlignHorizontal(com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER))
                        .setText(candidate == null ? "---" : candidate.translationKey()))
                .setId("es_montage_root_motion_process")
                .layout(l -> l.width(62).height(14))
                .style(style -> style.tooltips(net.minecraft.network.chat.Component.translatable("es.clip.root_motion.process.tips")))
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
        AnimationBlueprintComponent current = driver;
        if (current != null) {
            followTransport(current.montages());
        }
        // ⚠️ After the transport, and after the tree's own frame — which is where the notify
        // dispatch spawned whatever the new playhead opened, with no age at all. The replay below
        // clears that along with everything else and puts back what the time actually calls for.
        followFxToPlayhead();
    }

    /**
     * <b>Makes the effects stand for the playhead rather than for wall-clock time</b>, while the
     * viewport's FX Scrub switch is on.
     *
     * <p>An effect notify fires and lets go, so a dragged playhead re-poses the body exactly and
     * leaves the particles showing whatever they had reached. Photon's own timeline answers this by
     * re-simulating ({@code SceneView.simulateTo}), and this is that for a montage: while paused the
     * particle scene is paused too and every move of the playhead replays the effects that should be
     * alive, each started at its own notify and ticked from there ({@link PreviewFxTimeline}).
     *
     * <p>While <b>playing</b> the scene runs on its own, which is already right — the playhead and
     * the particles advance together — so this only takes the wheel when the transport is not.
     */
    private void followFxToPlayhead() {
        PreviewEffects fx = effects;
        if (fx == null) {
            return;
        }
        if (!state.scrubFx()) {
            if (fxPaused) {
                fx.particles().play();
                fxPaused = false;
            }
            fxSimTime = state.playhead();
            return;
        }
        if (state.isPlaying()) {
            if (fxPaused) {
                fx.particles().play();
                fxPaused = false;
            }
            fxSimTime = state.playhead();
            return;
        }
        if (!fxPaused) {
            // ⚠️ Paused, or the scene would go on ageing the particles while the playhead stands
            // still: the whole point is that their age is a function of the playhead and nothing else
            fx.particles().pause();
            fxPaused = true;
        }
        float target = state.playhead();
        if (Math.abs(target - fxSimTime) <= MontageDocument.TIME_EPSILON) {
            return;
        }
        fxSimTime = target;
        // Always a replay, never "tick the difference forward": dragging forward past a notify has
        // to start it, and the difference alone would not. The replay begins at the earliest effect
        // that is still alive rather than at zero, so one effect costs the ticks since its own notify.
        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(state.document.notifies(), target), target, fxSim(fx));
    }

    /** What the scene does for a replay: drop everything, tick, start one effect. */
    private PreviewFxTimeline.Sim fxSim(PreviewEffects fx) {
        return new PreviewFxTimeline.Sim() {
            @Override
            public void clear() {
                fx.particles().clear();
            }

            @Override
            public void tick(int ticks) {
                try {
                    for (int i = 0; i < ticks; i++) {
                        // Photon's own seek: the intermediate ticks skip the per-tick visual
                        // recomputes, the last two run in full so the frame that is drawn is honest
                        com.lowdragmc.photon.client.PhotonParticleManager.setFastSimulation(i < ticks - 2);
                        fx.particles().tickInternal();
                    }
                } finally {
                    com.lowdragmc.photon.client.PhotonParticleManager.setFastSimulation(false);
                }
            }

            @Override
            public void spawn(PreviewFxTimeline.Spawn spawn) {
                var effect = spawn.effect();
                var bones = bones();
                if (bones == null) {
                    return;
                }
                com.lowdragmc.entitystudio.client.fx.FxSpawns.spawn(fx.level(), effect.effect(),
                        new com.lowdragmc.entitystudio.client.fx.BoneAnchor(bones, effect.bone(), null, previewRoot),
                        effect.attached(), effect.locationOffset(), effect.rotationOffset(), effect.scale(),
                        new com.lowdragmc.entitystudio.client.fx.EffectSource.Script(FX_SCRUB_TAG),
                        previewTree, PreviewFxTimeline.seedOf(spawn));
            }
        };
    }

    /**
     * The montage came round again. With the viewport's switch on, the effects the last round left
     * in the air go with it — an effect that outlives its own montage is otherwise still there on
     * top of the new round's, and three loops of a two-second montage show three of everything.
     */
    private void onLooped() {
        PreviewEffects fx = effects;
        if (fx != null && state.clearFxOnLoop()) {
            fx.particles().clear();
            fxSimTime = 0f;
        }
    }

    /**
     * The tag the scrub replay's effects are registered under, so a script asking for a tagged
     * effect never picks one of these up.
     *
     * <p>⚠️ No dots: {@code LangCoverageTest} reads a dotted string literal as a translation key an
     * author would be shown, and this one is a registry tag. It caught this exact line.
     */
    private static final String FX_SCRUB_TAG = "preview-scrub";

    /** The playhead the particle scene currently stands for, and whether this panel paused it. */
    private float fxSimTime;
    private boolean fxPaused;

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
                    if (state.loopPlayback()) {
                        // Persona's transport loop: a chain that leads nowhere starts over
                        onLooped();
                        restartAt(montages, asset, 0f, false);
                        return;
                    }
                    // blended out at the end of a chain that leads nowhere — Persona stops there too
                    state.setPlayhead(state.document.duration());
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
                onLooped();
            }
            lastInstancePosition = instance.position();
            lastPlacedPosition = instance.position();   // the driver carried the body here itself
            state.setPlayhead(instance.position());
        } else if (instance != null) {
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

    /**
     * Stands the body where root motion would have carried it by {@code position}: Ignore keeps it
     * home; Loop and Reset re-derives the travel from the start, as Persona does; Loop carries the
     * difference from wherever the body already stands, so it keeps what it walked.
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
            Vector3f step = new Vector3f(travel[0], 0f, travel[2]).rotate(new Quaternionf(hostHomeRotation));
            current.transform().localPosition(new Vector3f(hostHomePosition).add(step));
            current.transform().localRotation(new Quaternionf(hostHomeRotation).rotateY(travel[3]));
        } else {
            float[] travel = travelBetween(asset, lastPlacedPosition, position);
            Quaternionf rotation = new Quaternionf(current.transform().localRotation());
            Vector3f step = new Vector3f(travel[0], 0f, travel[2]).rotate(rotation);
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
        List<com.lowdragmc.entitystudio.core.montage.MontageSegment> segments = asset.slotTrack(0).segments();
        MontageRootMotion.accumulate(asset, i -> resolveClip(segments.get(i).clipName()),
                backwards ? to : from, backwards ? from : to, out, new Vector3f());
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
        return tree == null ? null : tree.assets().clip(ref);
    }

    /** Persona's {@code RestartPreview}: the new asset, at the position the old one had reached. */
    private void restartWith(MontagePlayer montages, Montage asset) {
        MontageInstance old = montages.instances().isEmpty() ? null : montages.instances().get(0);
        float position = old == null ? state.playhead() : old.position();
        restartAt(montages, asset, position, !state.isPlaying());
    }

    /** The asset from {@code position}, paused or not; the body stands where that position has it. */
    private void restartAt(MontagePlayer montages, Montage asset, float position, boolean paused) {
        montages.terminateAll();
        state.clearFiredNotifies();
        if (state.rootMotionProcess() != RootMotionPreview.Process.LOOP) {
            placeHostAt(position);   // a restart is a fresh run; only Loop keeps what it walked
        } else {
            lastPlacedPosition = position;
        }
        lastInstancePosition = position;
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
            return;   // nothing on any slot: there is nothing to play, and Montage_Play says so too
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
    public void refresh() {
    }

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
                EntityStudio.LOGGER.warn("montage preview: {} with skeleton '{}' resolves to nothing to show."
                        + " Pick a model in Basic Settings.", subject, skeletonRef);
            }
            return;
        }
        // the montage's graph takes the subject's own pose source's place, and its rig with it —
        // the same swap the blueprint preview makes, with the by-name rebind when the skeleton is
        // not the subject's own
        AnimationBlueprintComponent component = PreviewRig.takeOver(built, new AnimationBlueprintComponent());
        component.putNotifyService(PreviewEffects.class, effects);
        if (effects != null) {
            com.lowdragmc.entitystudio.client.fx.LiveEffects.of(built.tree()).bindLevel(effects.level());
        }
        // the body root motion moves, and where it stands now — Loop and Reset brings it back here
        host = built.driverHost();
        hostHomePosition.set(host.transform().localPosition());
        hostHomeRotation.set(host.transform().localRotation());
        appliedProcess = state.rootMotionProcess();
        component.setPreviewInPlace(appliedProcess == RootMotionPreview.Process.IGNORE);   // before the first compile: the mode is baked in
        component.setUpdateRateOptimization(false);
        component.setLiveIr(this::currentIr);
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
     * The preview graph for the current preview slot; the same tag until the slot changes.
     * {@code Slot(slot) → Output}, root motion from montages — see {@link MontagePreviewGraph}.
     */
    private CompoundTag currentIr() {
        String slot = state.document.previewSlot();
        if (ir == null || !slot.equals(irSlot)) {
            irSlot = slot;
            ir = MontagePreviewGraph.buildIr(slot);
        }
        return ir;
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
        if (sceneEditor != null) {
            PreviewCamera.frame(sceneEditor.scene, root);
        }
    }

    // ------------------------------------------------------------------ accessors

    /** The particle scene effect notifies play into here, for a test that counts what is in the air. */
    @Nullable
    public PreviewEffects previewEffects() {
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

    @Override
    @Nullable
    public ESObject body() {
        return previewRoot;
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
    public void focusTransform(@Nullable com.lowdragmc.lowdraglib2.math.ITransform target,
                               @Nullable TimelineHost.GizmoDrag drag) {
        if (sceneEditor == null) {
            return;
        }
        gizmoTarget = target;
        if (gizmoBracket != null) {
            gizmoBracket.listen(target == null ? null : drag);
        }
        if (target != null) {
            sceneEditor.enableTransformGizmo();
            sceneEditor.setTransformGizmoTarget(target);
        } else {
            sceneEditor.setTransformGizmoTarget((com.lowdragmc.lowdraglib2.math.ITransform) null);
            sceneEditor.disableTransformGizmo();
        }
    }

    /** What the gizmo was last put on, or null — a test hook. */
    @Nullable
    public com.lowdragmc.lowdraglib2.math.ITransform gizmoTarget() {
        return gizmoTarget;
    }

    @Nullable
    public SceneEditor sceneEditor() {
        return sceneEditor;
    }
}
