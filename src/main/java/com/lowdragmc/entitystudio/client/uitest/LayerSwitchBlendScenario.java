package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.nodes.DeadBlendingNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationNode;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.InertialBlendEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBlueprintAsset;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Putting an overlay on the built-in player and taking it off, as the game draws the body frame by frame (design doc
 * 92). An overlay whose Idle sets fade times: the body goes over to its pose across those 0.2 s, never in one frame; a
 * second one worn on the same mount, which replaces the first, fades over too; taking it off fades back. One that sets
 * no time is there the next frame, as before. And a body whose blueprint has Dead Blending where the player's has
 * Inertialization fades the same overlay at that node.
 *
 * <p>Measured on the bone that moves furthest between the two poses: how far it goes in all, and the most it goes in one
 * frame, against how far a cut goes in one frame. Standing still, so the idles' own motion is the only other movement.
 */
@LDLRegisterClient(
        name = "es_layer_switch_blend",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LayerSwitchBlendScenario implements UIScenario {

    private static final String MOUNT = "es_uitest_stance";
    private static final float FADE = 0.2f;
    private static final String SNEAK = "EsUitestFadeSneak";
    private static final String AIM = "EsUitestFadeAim";
    private static final String CUT = "EsUitestCutSneak";
    private static final String DEAD_BLENDING_BODY = "EsUitestDeadBlendingPlayer";
    private static final List<String> NAMES = List.of(SNEAK, AIM, CUT, DEAD_BLENDING_BODY);

    private static final String PREFABS = "es.lsb_prefabs";
    private static final String BODY_BLUEPRINT = "es.lsb_body_blueprint";
    private static final String WATCH = "es.lsb_watch";

    /** How long after the switch is watched: the fade and some of what follows it. */
    private static final long WATCHED_NANOS = 600_000_000L;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "player")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.step("write three stances and a player body with Dead Blending", ctx -> {
            Map<String, ResourceLocation> prefabs = new HashMap<>();
            IRLayerBlend fade = IRLayerBlend.NONE.withBlendIn(FADE, "").withBlendOut(FADE, "");
            prefabs.put(SNEAK, stance(SNEAK, "sneak_idle", fade));
            prefabs.put(AIM, stance(AIM, "trident_aim_right", fade));
            prefabs.put(CUT, stance(CUT, "sneak_idle", IRLayerBlend.NONE));
            String blueprint = deadBlendingBlueprint();
            ctx.put(BODY_BLUEPRINT, blueprint);
            prefabs.put(DEAD_BLENDING_BODY, deadBlendingBody(blueprint));
            ctx.put(PREFABS, prefabs);
            ctx.log("written " + prefabs);
        });
        s.server("stand level, wear the built-in player", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
        });
        // a body nobody draws is not posed, and first person draws no body here
        s.step("look at it from the front", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        s.timeoutMs(15_000)
                .waitUntil(
                        "the body is posed, by the player's blueprint with its one Inertialization",
                        ctx -> pose(ctx) != null
                                && body(ctx)
                                                .instance()
                                                .nodesOf(InertializationNode.class)
                                                .size()
                                        == 1);
        s.settleMs(500);

        switchOver(s, "wear the stance that fades", sc -> wear(sc, SNEAK));
        s.check("⭐ it fades in over its time", ctx -> faded(ctx, "in"));
        s.screenshot("layer_switch_sneak");
        switchOver(s, "wear the other one that fades, on the same mount", sc -> wear(sc, AIM));
        s.check("⭐ the one it replaces fades over to it", ctx -> faded(ctx, "over"));
        switchOver(s, "take it off", LayerSwitchBlendScenario::takeOff);
        s.check("⭐ it fades out", ctx -> faded(ctx, "out"));

        switchOver(s, "wear the stance that sets no time", sc -> wear(sc, CUT));
        s.check("⭐ it is there the next frame", ctx -> cut(ctx, "in"));
        switchOver(s, "take it off", LayerSwitchBlendScenario::takeOff);
        s.check("⭐ and gone the next frame", ctx -> cut(ctx, "out"));

        s.server(
                "wear the body whose blueprint has Dead Blending",
                sc -> command(sc, "es mount @s " + ESMount.BODY + " " + prefab(sc, DEAD_BLENDING_BODY)));
        s.timeoutMs(15_000).waitUntil("it is posed, by that blueprint", ctx -> {
            AnimationBlueprintComponent body = body(ctx);
            AnimGraphInstance instance = body == null ? null : body.instance();
            return instance != null
                    && ctx.<String>get(BODY_BLUEPRINT).equals(body.blueprintRef())
                    && instance.nodesOf(DeadBlendingNode.class).size() == 1
                    && instance.nodesOf(InertializationNode.class).isEmpty()
                    && pose(ctx) != null;
        });
        s.settleMs(500);
        switchOver(s, "wear the stance that fades", sc -> wear(sc, SNEAK));
        s.check("⭐ Dead Blending fades it in", ctx -> faded(ctx, "in, by Dead Blending"));
        switchOver(s, "take it off", LayerSwitchBlendScenario::takeOff);
        s.check("⭐ and out", ctx -> faded(ctx, "out, by Dead Blending"));

        s.teardownServer("take the stance and the body off", sc -> {
            command(sc, "es unmount @s " + MOUNT);
            command(sc, "es unmount @s " + ESMount.BODY);
        });
        s.teardown("take the stances and the body out of the library", ctx -> {
            for (String name : NAMES) {
                EsFixtures.deletePrefabNamed(ctx, name);
                EsFixtures.removeAsset(ctx, AnimationBlueprintResource.INSTANCE, name);
            }
        });
    }

    /** Starts watching the body, does {@code action} on the server, and watches until a while after the switch. */
    private static void switchOver(ScenarioBuilder s, String what, Consumer<ServerContext> action) {
        s.step("watch the body", ctx -> ctx.put(WATCH, new Watch(ctx)));
        s.server(what, action);
        s.timeoutMs(10_000)
                .waitUntil(
                        "frame by frame, until " + WATCHED_NANOS / 1_000_000 + " ms after the switch",
                        ctx -> ctx.<Watch>get(WATCH).sample(ctx));
    }

    private static void wear(ServerContext sc, String name) {
        command(sc, "es mount @s " + MOUNT + " " + prefab(sc, name));
    }

    private static void takeOff(ServerContext sc) {
        command(sc, "es unmount @s " + MOUNT);
    }

    private static ResourceLocation prefab(ServerContext sc, String name) {
        return sc.<Map<String, ResourceLocation>>get(PREFABS).get(name);
    }

    /**
     * Over its time: the most the bone goes in a frame is well short of the whole, it is drawn part of the way in several
     * frames, and it is there well within a second.
     *
     * <p>Not "it took 0.2 s by the clock": the frame the switch lands in is a long one here (the server's step), and its
     * time counts towards the fade as any frame's does, so the first frame goes a fifth of the way or more at once.
     */
    private static boolean faded(TestContext ctx, String what) {
        Measured m = ctx.<Watch>get(WATCH).measure(ctx);
        ctx.log(what + ": " + m);
        return m.travel > 10f
                && m.biggestStep < 0.5f * m.travel
                && m.between >= 5
                && m.seconds < 2.5f * FADE
                && m.node.endsWith(String.format(Locale.ROOT, "of %.3f s", FADE));
    }

    /** In one frame: nearly all of the way at once, and never drawn part of the way. */
    private static boolean cut(TestContext ctx, String what) {
        Measured m = ctx.<Watch>get(WATCH).measure(ctx);
        ctx.log(what + ": " + m);
        return m.travel > 10f && m.biggestStep > 0.8f * m.travel && m.between == 0 && m.node.equals("no blend");
    }

    /**
     * @param joint       the bone that went furthest from where the watch started to where it ended
     * @param travel      how far it went, degrees
     * @param biggestStep the most it went from one drawn frame to the next, degrees
     * @param between     how many frames drew it more than a tenth of the way and less than nine tenths
     * @param seconds     from the first frame it was a tenth of the way to the first it was within a tenth of the end
     * @param node        what the body's transition node was doing at the first frame after the switch
     */
    private record Measured(
            String joint, float travel, float biggestStep, int between, float seconds, int frames, String node) {
        @Override
        public String toString() {
            return String.format(
                    Locale.ROOT,
                    "%s went %.1f°, at most %.1f° in one frame, %d frames part of the way, over %.3f s (%d frames"
                            + " watched); %s",
                    joint,
                    travel,
                    biggestStep,
                    between,
                    seconds,
                    frames,
                    node);
        }
    }

    /** The body's pose each frame it changed, from just before the switch to a while after it. */
    private static final class Watch {
        private final List<float[]> frames = new ArrayList<>();
        private final List<Long> nanos = new ArrayList<>();

        @Nullable
        private final AnimGraphInstance before;

        private long switchedAt = -1;

        Watch(TestContext ctx) {
            before = linked(ctx);
            LocalPose pose = pose(ctx);
            if (pose != null) {
                record(pose);
            }
        }

        /** The transition node's time into its blend and the blend's length, at the first frame it was blending. */
        @Nullable
        private String node;

        boolean sample(TestContext ctx) {
            LocalPose pose = pose(ctx);
            if (pose != null) {
                record(pose);
            }
            if (node == null) {
                node = blending(ctx);
            }
            long now = System.nanoTime();
            if (switchedAt < 0 && linked(ctx) != before) {
                switchedAt = now;
            }
            return switchedAt >= 0 && now - switchedAt > WATCHED_NANOS;
        }

        private void record(LocalPose pose) {
            float[] rotations = new float[pose.size() * 4];
            for (int i = 0; i < pose.size(); i++) {
                rotations[i * 4] = pose.rx(i);
                rotations[i * 4 + 1] = pose.ry(i);
                rotations[i * 4 + 2] = pose.rz(i);
                rotations[i * 4 + 3] = pose.rw(i);
            }
            // a frame that drew the pose the last one did was not posed again
            if (!frames.isEmpty() && Arrays.equals(frames.getLast(), rotations)) {
                return;
            }
            frames.add(rotations);
            nanos.add(System.nanoTime());
        }

        Measured measure(TestContext ctx) {
            float[] first = frames.getFirst();
            float[] last = frames.getLast();
            int joints = first.length / 4;
            int joint = 0;
            float travel = 0f;
            for (int j = 0; j < joints; j++) {
                float angle = angle(first, last, j);
                if (angle > travel) {
                    travel = angle;
                    joint = j;
                }
            }
            float biggest = 0f;
            for (int i = 1; i < frames.size(); i++) {
                biggest = Math.max(biggest, angle(frames.get(i - 1), frames.get(i), joint));
            }
            long left = -1;
            long arrived = -1;
            int between = 0;
            for (int i = 0; i < frames.size(); i++) {
                float gone = angle(first, frames.get(i), joint);
                float toGo = angle(frames.get(i), last, joint);
                if (gone > 0.1f * travel && toGo > 0.1f * travel) {
                    between++;
                }
                if (left < 0 && gone > 0.1f * travel) {
                    left = nanos.get(i);
                }
                if (left >= 0 && arrived < 0 && toGo < 0.1f * travel) {
                    arrived = nanos.get(i);
                }
            }
            Skeleton skeleton = body(ctx) == null ? null : body(ctx).poseSkeleton();
            String name =
                    skeleton == null ? "joint " + joint : skeleton.joint(joint).name();
            float seconds = left < 0 || arrived < 0 ? Float.NaN : (arrived - left) / 1e9f;
            return new Measured(
                    name, travel, biggest, between, seconds, frames.size(), node == null ? "no blend" : node);
        }

        private static float angle(float[] a, float[] b, int joint) {
            int at = joint * 4;
            float dot = a[at] * b[at] + a[at + 1] * b[at + 1] + a[at + 2] * b[at + 2] + a[at + 3] * b[at + 3];
            return (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(dot))));
        }
    }

    @Nullable
    private static AnimationBlueprintComponent body(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    @Nullable
    private static LocalPose pose(TestContext ctx) {
        AnimationBlueprintComponent body = body(ctx);
        return body == null ? null : body.animationPose();
    }

    /** How far into its blend the body's transition node is, or null while it is not blending. */
    @Nullable
    private static String blending(TestContext ctx) {
        AnimationBlueprintComponent body = body(ctx);
        AnimGraphInstance instance = body == null ? null : body.instance();
        if (instance == null) {
            return null;
        }
        for (InertializationNode node : instance.nodesOf(InertializationNode.class)) {
            if (node.isBlending(instance)) {
                return String.format(
                        Locale.ROOT,
                        "Inertialization at %.3f s of %.3f s",
                        node.elapsed(instance),
                        node.duration(instance));
            }
        }
        for (DeadBlendingNode node : instance.nodesOf(DeadBlendingNode.class)) {
            if (node.isBlending(instance)) {
                return String.format(
                        Locale.ROOT, "Dead Blending at %.3f s of %.3f s", node.time(instance), node.duration(instance));
            }
        }
        return null;
    }

    /** What runs the body's Idle: an overlay's instance, or nothing when the body's own does. */
    @Nullable
    private static AnimGraphInstance linked(TestContext ctx) {
        AnimationBlueprintComponent body = body(ctx);
        AnimGraphInstance instance = body == null ? null : body.instance();
        return instance == null ? null : instance.linkedImplementation(PlayerAnimLayers.IDLE);
    }

    /** A prefab worn beside the body whose overlay's Idle plays {@code clip}, fading as {@code blend} says. */
    private static ResourceLocation stance(String name, String clip, IRLayerBlend blend) {
        AnimationBlueprint blueprint = new AnimationBlueprint();
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        blueprint.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        AbpLayer idle = blueprint.layer(PlayerAnimLayers.IDLE);
        var model = idle.graph().graphModel;
        var player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-300f, 0f));
        setOption(player, "clip", PlayerModelAssets.clipRef(clip));
        setOption(player, "loop", SequencePlayerEditorNode.LOOP_FORCED);
        wire(model, player, "pose", require(model, OutputPoseEditorNode.class), "result");
        blueprint.setLayerBlend(idle, blend);
        String ref = writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
        ESObject root = new ESObject(name);
        root.addComponent(new AnimLayerOverlayComponent()).setBlueprintRef(ref);
        return EsFixtures.writePrefab(name, root);
    }

    /** The built-in player's blueprint with a Dead Blending where its Inertialization is, written to the library. */
    private static String deadBlendingBlueprint() {
        AnimationBlueprint blueprint = PlayerBlueprintAsset.build();
        var model = blueprint.mainGraph().graphModel;
        var inertialization = require(model, InertialBlendEditorNodes.Inertialization.class);
        PortModel from =
                port(inertialization, "source", true).getConnectedPorts().getFirst();
        PortModel to = port(inertialization, "pose", false).getConnectedPorts().getFirst();
        Vector2f at = inertialization.getPosition();
        model.deleteNode(inertialization, true, false);
        var deadBlending = addNode(model, InertialBlendEditorNodes.DeadBlending.class, at);
        model.createWire(port(deadBlending, "source", true), from);
        model.createWire(to, port(deadBlending, "pose", false));
        return writeAsset(
                AnimationBlueprintResource.INSTANCE,
                DEAD_BLENDING_BODY,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
    }

    /** The built-in player's prefab running that blueprint. */
    private static ResourceLocation deadBlendingBody(String blueprint) {
        ESObject root = PlayerPrefab.build();
        AnimationBlueprintComponent animation = root.getComponentInChildren(AnimationBlueprintComponent.class);
        animation.setBlueprintRef(blueprint);
        return EsFixtures.writePrefab(DEAD_BLENDING_BODY, root);
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
