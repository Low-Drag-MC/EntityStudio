package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantEffectQueue;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffects;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.KindExpansion;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.NoopNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * The instant effect channel, reached from a graph: {@code Queue Instant Movement Effect} and its two
 * scheduling kin: one node, the kind searched on it, the kind's settings its pins ({@link KindExpansion}).
 *
 * <p>{@code InstantEffectGameTest} proves what each effect does to a body from Java; these prove the author surface:
 * that every shipped kind can be picked and configured, that a pin left alone hands over the kind's own default, and
 * that a graph an author could draw reaches the mover.
 */
@GameTestHolder(EntityStudio.MODID)
public final class InstantEffectNodesGameTest {

    private InstantEffectNodesGameTest() {}

    /** The node's effect — the parameter, the kind's option, and what its pins' ids begin with. */
    private static final String EFFECT = "instantMovementEffect";

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static String pin(String setting) {
        return PinExpansions.pinId(EFFECT, setting);
    }

    /** {@code function} of the mover, with {@code kind} picked — the kind first: its pins do not exist until then. */
    private static NodeModel effectNode(CustomGraphModelImpl model, String function, String kind, Vector2f at) {
        NodeModel node = GraphAuthoring.addFunction(model, MovementComponent.class, function, at);
        GraphAuthoring.setOption(node, EFFECT, kind);
        return node;
    }

    /** {@code Begin Play -> function(kind)}, what it answered kept in {@code queued}. */
    private static CompoundTag script(String function, String kind, Consumer<NodeModel> fill) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel node = effectNode(model, function, kind, new Vector2f(300, 0));
        fill.accept(node);
        GraphAuthoring.wire(model, begin, "next", node, MemberNodes.TRIGGER);
        GraphAuthoring.wire(
                model,
                node,
                MemberNodes.NEXT,
                ESGameTestHelpers.setFrom(model, "queued", node, MemberNodes.RESULT, 600, 0),
                MemberNodes.TRIGGER);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A run of the script on the body's own tree, the way a Begin Play would arrive. */
    private static EsScriptRunner run(StudioEntity entity, CompoundTag script) {
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(entity.movement().owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        return runner;
    }

    /**
     * The three are in the menu a script graph offers, and the kinds' settings are not: the effect is made by the node
     * that takes it, so a Get or Set of a teleport's target would be a node with nothing to read it off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEffectFunctionsCanBePlacedAndTheKindsSettingsAreNotNodes(GameTestHelper helper) {
        List<Member> offered = new ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(offered::addAll);
        for (String name : List.of(
                "queueInstantMovementEffect",
                "scheduleInstantMovementEffect",
                "scheduleInstantMovementEffectAsAuthority")) {
            MemberFunction function = ScriptMembers.of(MovementComponent.class).function(name);
            assertTrue(helper, name + " is offered", function != null && offered.contains(function));
        }
        List<Member> leaked = offered.stream()
                .filter(member -> InstantMoveEffect.class.isAssignableFrom(member.owner()))
                .toList();
        assertTrue(helper, "none of an effect's own: " + leaked, leaked.isEmpty());
        helper.succeed();
    }

    /**
     * Every shipped kind can be picked and has something to set, each pin the kind's own property: a mode is a mode
     * pin, searched as the mode list is, not a text box.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pickingAKindGrowsItsOwnPins(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel node = effectNode(model, "queueInstantMovementEffect", KindExpansion.NONE, new Vector2f());
        assertTrue(
                helper,
                "with no kind picked there is nothing to fill in, got "
                        + node.getInputsById().keySet(),
                node.getInputsById().keySet().stream().noneMatch(id -> id.startsWith(EFFECT + "/")));

        GraphAuthoring.setOption(node, EFFECT, TeleportEffect.TYPE.id());
        assertTrue(
                helper,
                "a teleport offers where, and which way to face, got "
                        + node.getInputsById().keySet(),
                node.getInputsById()
                        .keySet()
                        .containsAll(List.of(pin("targetLocation"), pin("useActorRotation"), pin("targetYaw"))));
        GraphAuthoring.setOption(node, EFFECT, JumpImpulseEffect.TYPE.id());
        assertTrue(
                helper,
                "changing the kind changes the pins with it, got "
                        + node.getInputsById().keySet(),
                node.getInputsById().containsKey(pin("upwardsSpeed"))
                        && !node.getInputsById().containsKey(pin("targetLocation")));
        var airMode = node.getInputsById().get(pin("airMode"));
        assertTrue(
                helper,
                "a mode is picked from the modes, got " + (airMode == null ? "-" : airMode.getDataTypeHandle()),
                airMode != null && EsMovementTypeHandles.MOVEMENT_MODE.equals(airMode.getDataTypeHandle()));

        PinExpansion<?> expansion = PinExpansions.of(InstantMoveEffect.class);
        for (String kind : InstantMoveEffects.bootstrapped()) {
            var pins = expansion.pins(kind);
            assertTrue(helper, kind + " has settings to fill in, got " + pins, pins != null && !pins.isEmpty());
        }
        assertTrue(
                helper,
                "a kind nothing here registered keeps the pins it was saved with",
                expansion.pins("nosuchmod:whatever") == null);
        helper.succeed();
    }

    /**
     * A drawn teleport moves the body and turns it: the pins to the effect to the body, with Use Actor Rotation
     * switched off and a yaw given.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDrawnTeleportMovesAndTurnsTheBody(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);
        double wasX = entity.getX();
        Vector3f to = new Vector3f((float) (wasX + 6), (float) entity.getY(), (float) entity.getZ());
        EsScriptRunner runner = run(entity, script("queueInstantMovementEffect", TeleportEffect.TYPE.id(), node -> {
            GraphAuthoring.setInputConstant(node, pin("targetLocation"), to);
            GraphAuthoring.setInputConstant(node, pin("useActorRotation"), false);
            GraphAuthoring.setInputConstant(node, pin("targetYaw"), 90f);
        }));
        assertEq(helper, "it was queued", true, runner.variable("queued"));
        ESGameTestHelpers.tick(entity);
        // To where the pin said, which is a float: a GameTest stands ten million blocks out, where floats are a block
        // apart. The graph's own precision, as it was for the function this node replaced.
        assertTrue(
                helper,
                "the body went where the pin said, got " + entity.getX() + " for " + to.x,
                Math.abs(entity.getX() - to.x) < 0.5 && entity.getX() - wasX > 4);
        assertTrue(
                helper,
                "and faces where it was told, got " + mover.state().yaw,
                Math.abs(mover.state().yaw - 90f) < 1f);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());

        // and a pin left alone reaches the effect as the kind's own default: Use Actor Rotation's true keeps the
        // facing; read as its type's false, the body would be turned to a Target Yaw of 0
        Vector3f back = new Vector3f((float) wasX, to.y, to.z);
        run(
                entity,
                script(
                        "queueInstantMovementEffect",
                        TeleportEffect.TYPE.id(),
                        node -> GraphAuthoring.setInputConstant(node, pin("targetLocation"), back)));
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "sent back, it went", Math.abs(entity.getX() - back.x) < 0.5);
        assertTrue(
                helper, "still facing where it was, got " + mover.state().yaw, Math.abs(mover.state().yaw - 90f) < 1f);
        helper.succeed();
    }

    /**
     * An untouched pin sends the kind's own default, not zero: a teleport left alone keeps the facing the body has, as
     * the effect starts out doing; a box reading false would turn every body it moved to face north. And Apply
     * Velocity's mode, named, makes a launch a launch.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anUntouchedPinCarriesTheKindsOwnDefault(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel node = effectNode(model, "queueInstantMovementEffect", TeleportEffect.TYPE.id(), new Vector2f());
        var constant = node.getInputConstantsById().get(pin("useActorRotation"));
        Object keep = constant == null ? null : constant.getValue();
        assertEq(helper, "Use Actor Rotation opens on the effect's own true", true, keep);
        NodeModel jump = effectNode(model, "queueInstantMovementEffect", JumpImpulseEffect.TYPE.id(), new Vector2f());
        var speed = jump.getInputConstantsById().get(pin("upwardsSpeed"));
        assertEq(
                helper,
                "Jump Impulse's speed opens on a vanilla jump, not a jump that does nothing",
                8.4f,
                speed == null ? null : speed.getValue());

        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        ESGameTestHelpers.tick(entity);
        double height = entity.getY();
        EsScriptRunner runner = run(entity, script("queueInstantMovementEffect", ApplyVelocityEffect.TYPE.id(), n -> {
            GraphAuthoring.setInputConstant(n, pin("velocityToApply"), new Vector3f(0f, 10f, 0f));
            GraphAuthoring.setInputConstant(n, pin("forceMovementMode"), MovementModes.FALLING);
        }));
        assertEq(helper, "it was queued", true, runner.variable("queued"));
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "launched, not eaten by the ground, got " + (entity.getY() - height),
                entity.getY() - height > 0.3);
        assertEq(helper, "in the mode it named", MovementModes.FALLING, mover.modeId());
        helper.succeed();
    }

    /**
     * Scheduled, it lands a few frames later rather than on the next: Event Scheduling Min Delay ahead, so two
     * ends that schedule it run it on the same frame. On the server's own clock: a body nobody drives counts its frames
     * in game ticks, which a hand-ticked test does not advance.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScheduledEffectLandsLaterThanTheNextTick(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        double wasX = entity.getX();
        Vector3f to = new Vector3f((float) (wasX + 4), (float) entity.getY(), (float) entity.getZ());
        EsScriptRunner runner = run(
                entity,
                script(
                        "scheduleInstantMovementEffect",
                        TeleportEffect.TYPE.id(),
                        node -> GraphAuthoring.setInputConstant(node, pin("targetLocation"), to)));
        assertEq(helper, "it was scheduled", true, runner.variable("queued"));
        helper.runAfterDelay(
                1,
                () -> assertTrue(
                        helper,
                        "not on the next tick, got " + (entity.getX() - wasX),
                        Math.abs(entity.getX() - wasX) < 0.5));
        helper.succeedWhen(() -> assertTrue(
                helper, "but a few frames on, got " + (entity.getX() - wasX), Math.abs(entity.getX() - to.x) < 0.5));
    }

    /** No kind picked, nothing queued, said once, rather than a node that silently does nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void noKindPickedQueuesNothingAndSaysSo(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        EsScriptRunner runner = run(entity, script("queueInstantMovementEffect", KindExpansion.NONE, node -> {}));
        assertEq(helper, "it answered no", false, runner.variable("queued"));
        assertTrue(helper, "and said why", WarnOnce.said("instant-effect-kind:Queue Instant Movement Effect"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    // ---- what it costs ----

    /** Warmed well past the JIT's last tier: the kind's write path is new code nothing else has run yet. */
    private static final int WARMUP = 40000;

    /**
     * The node allocates the effect and nothing else, what queueing the same effect from Java allocates: the kind's
     * pins are read off the graph's lanes unboxed and its vectors copied into its own (doc 47 §13.3). Each run against
     * one {@code Noop}, its queue emptied after it so every effect is really kept, as in play, rather than turned away
     * by a full queue, which would let the JIT drop the effect and flatter whichever path it could see through. Time
     * is logged, never asserted; it was measured against the per-kind functions this node replaced
     * ({@code teleportBody}: 92 ns against 108; {@code jumpImpulse}: 62 against 95, the node reading one more pin).
     */
    @GameTest(template = "empty", batch = "instant_effect_nodes_bench", timeoutTicks = 2000)
    @PrefixGameTestTemplate(false)
    public static void queueingFromAGraphAllocatesWhatJavaDoes(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        float[] y = {0f};
        Vector3f to = new Vector3f(1f, 2f, 3f);
        once(model, "noop", y, GraphAuthoring.addNode(model, NoopNode.class, new Vector2f()), "in");
        NodeModel teleport = effectNode(model, "queueInstantMovementEffect", TeleportEffect.TYPE.id(), new Vector2f());
        GraphAuthoring.setInputConstant(teleport, pin("targetLocation"), to);
        GraphAuthoring.setInputConstant(teleport, pin("useActorRotation"), false);
        GraphAuthoring.setInputConstant(teleport, pin("targetYaw"), 90f);
        once(model, "teleport", y, teleport, MemberNodes.TRIGGER);
        NodeModel jump = effectNode(model, "queueInstantMovementEffect", JumpImpulseEffect.TYPE.id(), new Vector2f());
        GraphAuthoring.setInputConstant(jump, pin("upwardsSpeed"), 8f);
        once(model, "jump", y, jump, MemberNodes.TRIGGER);

        EsScriptRunner runner = EsScriptRunner.of(model.serializeNBT(Platform.getFrozenRegistry()));
        ScriptContext context = ScriptContext.of(mover.owner(), null, 0.05f, null);
        InstantEffectQueue pending = pendingOf(mover);
        List<NodeModel> noop = entryNamed(runner, "noop");
        List<NodeModel> teleportEntry = entryNamed(runner, "teleport");
        List<NodeModel> jumpEntry = entryNamed(runner, "jump");
        String[] labels = {"noop", "javaTeleport", "graphTeleport", "javaJump", "graphJump"};
        Runnable[] bodies = {
            () -> {
                runner.execute(context, noop);
                pending.clear();
            },
            () -> {
                runner.execute(context, noop);
                mover.queueInstantEffect(TeleportEffect.to(to.x, to.y, to.z).facing(90f));
                pending.clear();
            },
            () -> {
                runner.execute(context, teleportEntry);
                pending.clear();
            },
            () -> {
                runner.execute(context, noop);
                mover.queueInstantEffect(JumpImpulseEffect.of(8f));
                pending.clear();
            },
            () -> {
                runner.execute(context, jumpEntry);
                pending.clear();
            }
        };
        ScriptMembersBenchGameTest.Result[] results =
                ScriptMembersBenchGameTest.inTurns(labels, bodies, WARMUP, 4000, 500);
        EntityStudio.LOGGER.info("[es bench] ===== queueing an instant effect, one Noop's cost taken off =====");
        for (int i = 1; i < results.length; i++) {
            EntityStudio.LOGGER.info(
                    "[es bench] {}",
                    String.format(
                            "%-14s %7.1f ns/call  %7.1f B/call",
                            results[i].label(),
                            results[i].nsPerRun() - results[0].nsPerRun(),
                            results[i].bytesPerRun() - results[0].bytesPerRun()));
        }
        assertTrue(helper, "the JVM counts what a thread allocates", results[0].bytesPerRun() >= 0);
        assertTrue(
                helper,
                "a teleport queued from a graph allocates what one queued from Java does: " + results[2].bytesPerRun()
                        + " B against " + results[1].bytesPerRun(),
                results[2].bytesPerRun() - results[1].bytesPerRun() <= 0.5);
        assertTrue(
                helper,
                "and a jump: " + results[4].bytesPerRun() + " B against " + results[3].bytesPerRun(),
                results[4].bytesPerRun() - results[3].bytesPerRun() <= 0.5);
        helper.succeed();
    }

    /** The queue a body nobody drives keeps its effects in until its next tick. */
    private static InstantEffectQueue pendingOf(MovementComponent mover) {
        try {
            var field = MovementComponent.class.getDeclaredField("pendingInstantEffects");
            field.setAccessible(true);
            return (InstantEffectQueue) field.get(mover);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<NodeModel> entryNamed(EsScriptRunner runner, String name) {
        for (NodeModel node : runner.graph().entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event
                    && name.equals(event.eventName())) {
                return List.of(node);
            }
        }
        throw new IllegalStateException("no event " + name);
    }

    private static void once(CustomGraphModelImpl model, String name, float[] y, NodeModel node, String in) {
        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, y[0]));
        GraphAuthoring.setOption(event, "name", name);
        y[0] += 400f;
        GraphAuthoring.wire(model, event, "next", node, in);
    }
}
