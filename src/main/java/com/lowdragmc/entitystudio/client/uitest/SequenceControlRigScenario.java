package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.RigArmExample;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceRigExamples;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceScenePanel;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Control Rig tracks, played in a client's world and keyed in the sequence editor</b> (doc 70 §13.13). The two
 * examples are built and spawned, each playing its sequence on itself, then the arm's sequence is opened and a control
 * dragged in the scene.
 *
 * <p>What the GameTests cannot reach, being a server's: the track is a client's (a server runs no rig), so whether it
 * starts at all, keys the component's rig before it solves, lays the FK rigs over a blueprint's pose and gives the
 * keyed controls back is only seen here. The editor half: a Control Rig row has a row for each control of the rig its
 * object's prefab runs, the shape of a control is clicked to put the handles on it, and a drag of it is held while it
 * goes and keyed where it is let go of, one step of History.
 */
@LDLRegisterClient(
        name = "es_sequence_control_rig",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequenceControlRigScenario implements UIScenario {

    /** Not the examples' own names: the library's copies of them are left as they are. */
    private static final String ARM = "SequenceRigArmTest";

    private static final String WAVE = "SequenceWaveTest";
    private static final String EDITED = "SequenceRigArmEdited";
    private static final String BUILT_ARM = "es.seq_rig.arm";
    private static final String BUILT_WAVE = "es.seq_rig.wave";
    private static final String GOLD_FROM = "es.seq_rig.gold_from";
    private static final String REACH_SEEN = "es.seq_rig.reach_seen";
    private static final String RAISED = "es.seq_rig.raised";
    private static final String PATH = "es.seq_rig.path";
    private static final String KEYS_WAS = "es.seq_rig.keys_was";
    private static final String DRAGGED = "es.seq_rig.dragged";
    private static final String HELD_SINCE = "es.seq_rig.held_since";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "editor", "sequence", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("take the scenario's sequences, scripts and prefabs back out", ctx -> {
            for (String name : List.of(ARM, WAVE)) {
                remove(SequenceResource.INSTANCE, name);
                remove(ScriptResource.INSTANCE, name + "Script");
                SequenceRigExamples.Built built = ctx.get(name.equals(ARM) ? BUILT_ARM : BUILT_WAVE);
                if (built != null) {
                    PrefabLoader.fileFor(built.prefabRef()).delete();
                    PrefabLoader.fileFor(built.standInRef()).delete();
                }
            }
        });
        s.teardown("stop whatever plays", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> {
                    server.getPlayerList().getPlayers().forEach(SequencePreviews::close);
                    server.getAllLevels().forEach(Sequences::stopAll);
                });
            }
        });
        EsUiTest.openEditorWithProject(s);
        s.step("build the two examples", ctx -> {
            ctx.put(BUILT_ARM, SequenceRigExamples.installArm(ARM));
            ctx.put(BUILT_WAVE, SequenceRigExamples.installWave(WAVE));
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 240, z = player.getZ() + 240;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });

        arm(s);
        wave(s);
        editor(s);
    }

    // ------------------------------------------------------------------------------------------- the arm

    private static void arm(ScenarioBuilder s) {
        s.group("the arm's sequence keys its Control Rig component's rig, on this client", g -> {
            EsUiTest.clearSubjects(g);
            spawn(g, BUILT_ARM);
            g.timeoutMs(20_000).waitUntil("the arm reaches the client and runs its rig", ctx -> {
                ControlRigComponent rig = armRig(ctx);
                // the one run that timed out here showed the arm posed in its picture: say what is missing next time
                ctx.log(EsUiTest.studioEntities(ctx).size() + " studio entities; component " + rig + ", rig "
                        + (rig == null ? null : rig.currentRig()) + ", solved " + (rig != null && rig.hasSolved()));
                return rig != null && rig.currentRig() != null && rig.hasSolved();
            });
            g.server("step back to look at it", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY() + 1.2, player.getZ() - 5, 0f, 10f);
            });
            g.timeoutMs(20_000).waitUntil("⭐ its track plays here, on the component's own rig", ctx -> {
                ControlRigTrack.Playing playing = onlyPlaying(ctx);
                ControlRigComponent rig = armRig(ctx);
                return playing != null && rig != null && playing.rig() == rig.currentRig();
            });
            g.step("note where the gold block is", ctx -> ctx.put(GOLD_FROM, inTree(object(ctx, "Target"))));
            g.timeoutMs(20_000).waitUntil("⭐ Reach is the track's, frame by frame, out and back", ctx -> {
                SequencePlayer player = player(ctx);
                ControlRigTrack.Playing playing = onlyPlaying(ctx);
                if (player == null || playing == null) {
                    return false;
                }
                float keyed = keyed(playing.track(), RigArmExample.REACH, 0, player.time());
                float reach = armRig(ctx).getControlFloat(RigArmExample.REACH);
                ctx.require(
                        "Reach " + reach + " is what the track keys at " + player.time() + ", " + keyed,
                        Math.abs(reach - keyed) < 0.08f);
                float[] seen = ctx.get(REACH_SEEN, new float[] {2f, -1f});
                seen[0] = Math.min(seen[0], reach);
                seen[1] = Math.max(seen[1], reach);
                ctx.put(REACH_SEEN, seen);
                return seen[0] < 0.35f && seen[1] > 0.9f;
            });
            g.check("⭐ the gold block is flown round by the keys, put where the rig's Target is", ctx -> {
                ControlRig rig = armRig(ctx).currentRig();
                Trs target = rig.hierarchy()
                        .getGlobalTransform(rig.hierarchy().findControl(RigArmExample.TARGET), new Trs());
                Vector3f gold = inTree(object(ctx, "Target"));
                Vector3f inRig = new Matrix4f(
                                object(ctx, "Target").root().transform().localToWorld())
                        .invert()
                        .transformPosition(new Vector3f(gold));
                float moved = gold.distance(ctx.<Vector3f>get(GOLD_FROM));
                ctx.log("gold " + inRig + ", Target " + target.translation + ", moved " + moved);
                return inRig.distance(target.translation) < 0.05f && moved > 0.5f;
            });
            g.timeoutMs(30_000).waitUntil("with Reach out, the hand is at the gold block", ctx -> {
                if (armRig(ctx).getControlFloat(RigArmExample.REACH) < 0.97f) {
                    return false;
                }
                return inTree(object(ctx, "Hand")).distance(inTree(object(ctx, "Target"))) < 0.25f;
            });
            g.settleMs(300).screenshot("es_sequence_control_rig_arm");
        });
    }

    // ------------------------------------------------------------------------------------------- the wave

    private static void wave(ScenarioBuilder s) {
        s.group("the wave's two rigs are laid over the character's idle, on this client", g -> {
            EsUiTest.clearSubjects(g);
            spawn(g, BUILT_WAVE);
            g.timeoutMs(20_000).waitUntil("the character reaches the client and poses", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                return blueprint != null && blueprint.modelPose() != null;
            });
            g.server("step back to look at it", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY() + 0.5, player.getZ() - 4, 0f, 5f);
            });
            g.timeoutMs(20_000).waitUntil("⭐ both its tracks play here, laid over the blueprint's pose", ctx -> {
                SequencePlayer player = player(ctx);
                return player != null
                        && ControlRigTrack.playing(player, SequenceBinding.idOf(SequenceRigExamples.ROLE))
                                        .size()
                                == 2
                        && blueprint(ctx).hasRigLayers();
            });
            g.timeoutMs(20_000).waitUntil("⭐ the right hand goes up over the head: the arm's keys take it", ctx -> {
                Skeleton skeleton = blueprint(ctx).poseSkeleton();
                float hand = blueprint(ctx)
                        .modelPose()
                        .matrix(skeleton.indexOf("Hand_R"))
                        .m31();
                float head = blueprint(ctx)
                        .modelPose()
                        .matrix(skeleton.indexOf(SequenceRigExamples.HEAD))
                        .m31();
                float other = blueprint(ctx)
                        .modelPose()
                        .matrix(skeleton.indexOf("Hand_L"))
                        .m31();
                ctx.log("right hand at " + hand + ", head at " + head + ", left hand at " + other);
                if (hand > head) {
                    // the idle sways it by some 0.06
                    ctx.require("the other hand stays down: only the keyed bone is the rig's", other < head - 0.2f);
                    ctx.put(RAISED, true);
                }
                return hand > head;
            });
            g.settleMs(300).screenshot("es_sequence_control_rig_wave");
        });
    }

    // ------------------------------------------------------------------------------------------- the editor

    private static void editor(ScenarioBuilder s) {
        s.group("in the editor, a control is picked in the scene, dragged and keyed", g -> {
            EsUiTest.clearSubjects(g);
            EsUiTest.openEditorWithProject(g);
            g.teardown("take the edited sequence back out", ctx -> {
                var sequences = EsUiTest.fileProvider(SequenceResource.INSTANCE);
                IResourcePath path = ctx.get(PATH);
                if (sequences != null && path != null && sequences.hasResource(path)) {
                    sequences.removeResource(path);
                }
            });
            g.settleMs(300).step("open a copy of the arm's sequence", ctx -> {
                SequenceRigExamples.Built built = ctx.get(BUILT_ARM);
                ctx.put(
                        PATH,
                        EsUiTest.addAndOpen(
                                ctx,
                                SequenceResource.INSTANCE,
                                EDITED,
                                SequenceRigExamples.armSequence(
                                        built.standInRef().toString())));
            });
            g.waitUntil("its tab", ctx -> ctx.exists("#es_sequence_view")).settleMs(500);
            g.check("⭐ its Control Rig row has a row for each control of the component's rig, and no weight", ctx -> {
                SequenceDocument.Row rig = rigRow(ctx);
                List<String> names = rig.children.stream().map(row -> row.label).toList();
                ctx.log("rows under it: " + names);
                return rig.children.size() == 2
                        && rig.children.stream().noneMatch(row -> row.type == SequenceRowTypes.RIG_WEIGHT)
                        && names.contains(RigArmExample.REACH)
                        && names.contains(RigArmExample.TARGET);
            });
            g.step("preview at two seconds", ctx -> {
                view(ctx).state().setPlayhead(2f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("shown, held at two seconds", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null
                        && Math.abs(shown.time() - 2f) < 1e-3f
                        && shown.entity(SequenceRigExamples.ROLE) != null;
            });
            // a stand-in with the example's script once played the sequence on itself here: held, it moved
            g.timeoutMs(15_000).waitUntil("⭐ held, the arm stays still: nothing but the preview plays on it", ctx -> {
                SequencePlayer shown = shown(ctx);
                ControlRig rig = shownRig(ctx);
                if (shown == null || rig == null) {
                    return false;
                }
                Entity body = shown.entity(SequenceRigExamples.ROLE);
                long others = Sequences.playing(ctx.mc().level).stream()
                        .filter(each ->
                                each != shown && !each.isFinished() && each.entity(SequenceRigExamples.ROLE) == body)
                        .count();
                float reach = rig.hierarchy()
                        .getControlValue(
                                rig.hierarchy().findControl(RigArmExample.REACH),
                                RigControlValueType.CURRENT,
                                new RigControlValue())
                        .values[0];
                float keyed = keyed(
                        ControlRigTrack.playing(shown, SequenceBinding.idOf(SequenceRigExamples.ROLE))
                                .getFirst()
                                .track(),
                        RigArmExample.REACH,
                        0,
                        2f);
                ctx.require(
                        others + " other playbacks on it, Reach " + reach + " where the key at 2 s is " + keyed,
                        others == 0 && Math.abs(reach - keyed) < 0.02f);
                long since = ctx.get(HELD_SINCE, System.currentTimeMillis());
                ctx.put(HELD_SINCE, since);
                return System.currentTimeMillis() - since > 4000;
            });
            g.step("into free view, looking at the arm", ctx -> {
                view(ctx).preview().setFreeView(true);
                var origin = shown(ctx).origin();
                Vec3 from = origin.toLevel(0f, 2.2f, -5f);
                FreeCamera.put(from, 0f, 10f);
            });
            g.step(
                    "the Move tool out",
                    ctx -> EsUiTest.editor(ctx).gizmoTools().setMode(TransformGizmo.Mode.TRANSLATE));
            g.step("pick the arm", ctx -> view(ctx)
                    .timeline()
                    .selectSlot(view(ctx).state().document.slot(SequenceRigExamples.ROLE)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "its Target control's shape is drawn in the picture",
                            ctx -> scene(ctx).controlForTests(RigArmExample.TARGET) != null);
            EsUiTest.clickPoint(g, "click the gold diamond", ctx -> scene(ctx).controlForTests(RigArmExample.TARGET));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the handles are on the control",
                            ctx -> RigArmExample.TARGET.equals(scene(ctx).handledControlForTests())
                                    && scene(ctx).arrowForTests(0, 0.7) != null
                                    && scene(ctx).arrowForTests(0, 0.9) != null);
            g.settleMs(300).screenshot("es_sequence_control_rig_picked");
            float[] at = new float[4];
            g.step("press its arrow", ctx -> {
                float[] near = scene(ctx).arrowForTests(0, 0.7);
                float[] far = scene(ctx).arrowForTests(0, 0.9);
                float length = (float) Math.hypot(far[0] - near[0], far[1] - near[1]);
                at[0] = near[0];
                at[1] = near[1];
                at[2] = (far[0] - near[0]) / length;
                at[3] = (far[1] - near[1]) / length;
                ctx.put(KEYS_WAS, targetRow(ctx).points.size());
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(at[0] + at[2], at[1] + at[3], Keys.MOUSE_LEFT));
            g.step("forty pixels along it", ctx -> ctx.input()
                    .dragTo(at[0] + at[2] * 40, at[1] + at[3] * 40, Keys.MOUSE_LEFT));
            g.timeoutMs(5_000).waitUntil("⭐ held where it is dragged, before any key", ctx -> {
                ControlRig rig = shownRig(ctx);
                if (rig == null) {
                    return false;
                }
                float x = rig.hierarchy()
                        .getControlValue(
                                rig.hierarchy().findControl(RigArmExample.TARGET),
                                RigControlValueType.CURRENT,
                                new RigControlValue())
                        .values[0];
                ctx.log("Target x while held: " + x);
                return targetRow(ctx).points.size() == ctx.<Integer>get(KEYS_WAS) && Math.abs(x - keyedX(ctx)) > 0.1f;
            });
            g.step("let go", ctx -> ctx.input().mouseUp(at[0] + at[2] * 40, at[1] + at[3] * 40, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000).waitUntil("⭐ a key of the control at the playhead, of where it was let go", ctx -> {
                SequenceDocument.Point key = keyAt(ctx, 2f);
                if (key == null) {
                    return false;
                }
                ctx.log("Target keyed at x " + key.number(SequenceRowTypes.rigChannel(0)));
                ctx.put(DRAGGED, key.number(SequenceRowTypes.rigChannel(0)));
                return targetRow(ctx).points.size() == ctx.<Integer>get(KEYS_WAS)
                        && Math.abs(key.number(SequenceRowTypes.rigChannel(0)) - 0.2f) > 0.1f;
            });
            g.timeoutMs(20_000).waitUntil("⭐ and the arm shown plays it: its Target is the key", ctx -> {
                ControlRig rig = shownRig(ctx);
                if (rig == null) {
                    return false;
                }
                float x = rig.hierarchy()
                        .getControlValue(
                                rig.hierarchy().findControl(RigArmExample.TARGET),
                                RigControlValueType.CURRENT,
                                new RigControlValue())
                        .values[0];
                return Math.abs(x - ctx.<Float>get(DRAGGED)) < 0.02f;
            });
            g.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(10_000).waitUntil("⭐ one step of History takes the drag back", ctx -> {
                SequenceDocument.Point key = keyAt(ctx, 2f);
                return key != null && Math.abs(key.number(SequenceRowTypes.rigChannel(0)) - 0.2f) < 1e-3f;
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the control picked again after the undo",
                            ctx -> RigArmExample.TARGET.equals(scene(ctx).handledControlForTests())
                                    && scene(ctx).controlForTests(RigArmExample.TARGET) != null);
            // up and to the left of the diamond: sky, with nothing there to pick
            EsUiTest.clickPoint(g, "click the sky", ctx -> {
                float[] diamond = scene(ctx).controlForTests(RigArmExample.TARGET);
                return new float[] {diamond[0] - 150, diamond[1] - 60};
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the control is let go of, the arm's own handles back",
                            ctx -> scene(ctx).handledControlForTests() == null
                                    && scene(ctx).handledForTests() != null
                                    && scene(ctx).handledForTests().name.equals(SequenceRigExamples.ROLE));
            g.step("close the editor", ctx -> ctx.mc().setScreen(null));
        });
    }

    // ------------------------------------------------------------------------------------------- helpers

    private static <T> void remove(Resource<T> resource, String name) {
        IResourceProvider<T> provider = EsUiTest.fileProvider(resource);
        IResourcePath path = provider == null ? null : provider.createSubPath(name);
        if (path != null && provider.hasResource(path)) {
            provider.removeResource(path);
        }
    }

    private static void spawn(ScenarioBuilder g, String built) {
        g.setGameMode(GameType.SPECTATOR).server("spawn it", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es spawn " + sc.<SequenceRigExamples.Built>get(built).prefabRef()));
    }

    @Nullable
    private static SequencePlayer player(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (SequencePlayer each : Sequences.playing(ctx.mc().level)) {
            if (!each.isFinished()
                    && !ControlRigTrack.playing(each, SequenceBinding.idOf(SequenceRigExamples.ROLE))
                            .isEmpty()) {
                return each;
            }
        }
        return null;
    }

    @Nullable
    private static ControlRigTrack.Playing onlyPlaying(TestContext ctx) {
        SequencePlayer player = player(ctx);
        List<ControlRigTrack.Playing> playing = player == null
                ? List.of()
                : ControlRigTrack.playing(player, SequenceBinding.idOf(SequenceRigExamples.ROLE));
        return playing.size() == 1 ? playing.getFirst() : null;
    }

    /** What the track keys a control's channel at {@code time}. */
    private static float keyed(ControlRigTrack track, String control, int channel, float time) {
        for (ControlRigTrack.Control each : track.controls()) {
            if (each.name().equals(control)) {
                return each.channels().get(channel).eval(time);
            }
        }
        throw new IllegalStateException("the track keys no " + control);
    }

    @Nullable
    private static ControlRigComponent armRig(TestContext ctx) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        return tree == null ? null : tree.root().getComponent(ControlRigComponent.class);
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        return tree == null ? null : tree.root().getComponentInChildren(AnimationBlueprintComponent.class);
    }

    private static ESObject object(TestContext ctx, String name) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        ESObject found = tree == null ? null : tree.root().findByPath(name);
        if (found == null) {
            throw new IllegalStateException("no object " + name);
        }
        return found;
    }

    private static Vector3f inTree(ESObject object) {
        return object.transform().localToWorld().getTranslation(new Vector3f());
    }

    private static SequenceEditorView view(TestContext ctx) {
        return ctx.el("#es_sequence_view").as(SequenceEditorView.class);
    }

    private static SequenceScenePanel scene(TestContext ctx) {
        return ctx.el("#" + SequenceScenePanel.ID).as(SequenceScenePanel.class);
    }

    @Nullable
    private static SequencePlayer shown(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        SequencePlayer shown = Sequences.byId(ctx.mc().level, SequencePreviews.showing());
        return shown == null || shown.isFinished() ? null : shown;
    }

    /** The rig the preview's arm runs. */
    @Nullable
    private static ControlRig shownRig(TestContext ctx) {
        SequencePlayer shown = shown(ctx);
        List<ControlRigTrack.Playing> playing = shown == null
                ? List.of()
                : ControlRigTrack.playing(shown, SequenceBinding.idOf(SequenceRigExamples.ROLE));
        return playing.isEmpty() ? null : playing.getFirst().rig();
    }

    private static SequenceDocument.Row rigRow(TestContext ctx) {
        for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceRigExamples.ROLE).rows) {
            if (row.type == SequenceRowTypes.CONTROL_RIG) {
                return row;
            }
        }
        throw new IllegalStateException("no Control Rig row");
    }

    private static SequenceDocument.Row targetRow(TestContext ctx) {
        for (SequenceDocument.Row row : rigRow(ctx).children) {
            if (row.label.equals(RigArmExample.TARGET)) {
                return row;
            }
        }
        throw new IllegalStateException("no Target row");
    }

    @Nullable
    private static SequenceDocument.Point keyAt(TestContext ctx, float time) {
        for (SequenceDocument.Point point : targetRow(ctx).points) {
            if (Math.abs(point.time - time) < 1e-3f) {
                return point;
            }
        }
        return null;
    }

    /** The Target's x as its keys have it at the playhead. */
    private static float keyedX(TestContext ctx) {
        SequenceDocument.Point key = keyAt(ctx, 2f);
        return key == null ? Float.NaN : key.number(SequenceRowTypes.rigChannel(0));
    }
}
