package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeMoveToTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeObjectConditions;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Unreal's built-in nodes that need a world, run on a body</b> (doc 52 §3.4; research {@code ue-builtin-nodes.md}): Delay,
 * Debug Text and the rules {@code DrawDebugString} keeps its strings by, Move To, and the object conditions on the tree's
 * owner.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StateTreeNodesGameTest {

    private static final String REF = "estest:state_tree_nodes";
    private static final GameplayTag GO = GameplayTag.of("Test.StateTree.Nodes.Go");
    private static final GameplayTag AGAIN = GameplayTag.of("Test.StateTree.Nodes.Again");
    /** The deck's blocks, for the bodies that walk; one stands at {@code DECK + 1}. */
    private static final int DECK = 8;

    private StateTreeNodesGameTest() {}

    /**
     * A global task whose Goal output moves from one place to another after a while — what a Destination is bound to; with
     * {@code toOwner}, to wherever the tree's owner is from then on.
     */
    public static class MovingGoal extends StateTreeTaskBase {
        public static class Data {
            public Vec3 goal = Vec3.ZERO;

            @Persisted
            public Vec3 first = Vec3.ZERO;

            @Persisted
            public Vec3 second = Vec3.ZERO;

            @Persisted
            public boolean toOwner;

            public int ticks;

            @Persisted
            public int switchAt = 40;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            Data data = context.getInstanceData(this, Data.class);
            data.goal = data.first;
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            Data data = context.getInstanceData(this, Data.class);
            if (++data.ticks >= data.switchAt) {
                data.goal = data.toOwner && context.getOwner() instanceof Entity owner ? owner.position() : data.second;
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    private static void registerNodes() {
        StateTreeNodeTypes.register("estest:moving_goal", MovingGoal.class, MovingGoal::new);
    }

    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        return data;
    }

    /** The binding source that is the tree's owner. */
    private static PropertyBindingPath owner(StateTreeEditorData data) {
        UUID id = data.schema.contextData().get(0).id();
        return PropertyBindingPath.empty(id);
    }

    /** A state that waits for ever and lets the tree sleep. */
    private static void waitForever(StateTreeEditorState state) {
        StateTreeEditorNode<StateTreeDelayTask> forever = state.addTask(new StateTreeDelayTask());
        forever.<StateTreeDelayTask.Data>getInstanceData().runForever = true;
    }

    /** A body running {@code data}; a {@code walker} has an AI controller and what it moves with, and waits for Start Logic. */
    private static StateTreeComponent body(
            GameTestHelper helper, int x, int y, int z, StateTreeEditorData data, boolean walker) {
        CompoundTag asset = StateTreeCodec.write(data);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .build();
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, y, z));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Thinker");
            if (walker) {
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
                root.addComponent(new NavMoverComponent());
            }
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            component.setStartLogicAutomatically(!walker);
            root.addComponent(component);
            return root;
        });
        helper.assertTrue(tree != null, "the body's tree built");
        StateTreeComponent component = tree.root().getComponent(StateTreeComponent.class);
        helper.assertTrue(component != null, "the component is on it");
        StateTreeLogWatch.watch(helper, entity);
        return component;
    }

    // ---- Delay ----

    /**
     * A one-second Delay on a body: the component ticks once a second — not every tick — and the state completes as the
     * second ends; then, waiting for ever, the tree sleeps.
     */
    @GameTest(template = "empty", batch = "state_tree_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aDelayWakesItsTreeOnlyWhenItsTimeIsUp(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new StateTreeDelayTask());
        a.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, b);
        waitForever(b);
        StateTreeComponent component = body(helper, 2, 2, 2, data, false);
        long[] started = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "A")),
                        "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    started[0] = helper.getLevel().getGameTime();
                    helper.assertTrue(
                            component.isTickEnabled() && component.tickInterval() == 20,
                            "ticked once, at the second's end: interval " + component.tickInterval());
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "B")),
                        "in B: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    long waited = helper.getLevel().getGameTime() - started[0];
                    helper.assertTrue(waited >= 18 && waited <= 21, "a second's ticks: " + waited);
                    helper.assertFalse(component.isTickEnabled(), "waiting for ever: asleep");
                })
                .thenSucceed();
    }

    // ---- Debug Text ----

    /** Root → Shown —on Go→ Gone, waiting for ever; Shown returned, for its Debug Texts. */
    private static StateTreeEditorState shownThenGone(StateTreeEditorData data) {
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState shown = root.addChildState("Shown");
        StateTreeEditorState gone = root.addChildState("Gone");
        shown.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, gone);
        waitForever(gone);
        return shown;
    }

    /** A Debug Text of {@code text} in {@code state}; its Reference Actor the owner when {@code ofOwner}. */
    private static StateTreeEditorNode<StateTreeDebugTextTask> debugText(
            StateTreeEditorData data, StateTreeEditorState state, String text, boolean ofOwner) {
        StateTreeDebugTextTask task = new StateTreeDebugTextTask();
        task.text = text;
        StateTreeEditorNode<StateTreeDebugTextTask> node = state.addTask(task);
        if (ofOwner) {
            data.addPropertyBinding(owner(data), PropertyBindingPath.parse(node.id, "referenceActor"));
        }
        return node;
    }

    @Nullable
    private static DebugDraw.Text drawn(GameTestHelper helper, String text) {
        return DebugDraw.texts(helper.getLevel()).stream()
                .filter(t -> t.text().equals(text))
                .findFirst()
                .orElse(null);
    }

    private static Vec3 where(DebugDraw.Text text) {
        return new Vec3(text.x(), text.y(), text.z());
    }

    /**
     * Debug Text, three bodies: A's green and half as large again, two blocks above it, with Bindable Text bound from a
     * parameter beside it, and a second Debug Text switched off; B's colour left transparent; C's with no Reference Actor,
     * at its Offset in the world. Each drawn where its actor stood as the state was entered — not following it after —
     * and leaving the state takes away its actor's strings only: A's leave B's and the world's; C's, with no actor, take
     * every string drawn at a place in the world — one the test drew too — and leave B's.
     */
    @GameTest(template = "empty", batch = "state_tree_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void debugTextIsDrawnWhileItsStateIsActive(GameTestHelper helper) {
        Vec3 inWorld = at(helper, 10.5, 5, 2.5);
        StateTreeEditorData a = tree();
        a.rootParameters.add("Label", String.class);
        a.rootParameters.set("Label", "estest A bound");
        StateTreeEditorState shownA = shownThenGone(a);
        StateTreeEditorNode<StateTreeDebugTextTask> green = debugText(a, shownA, "estest A", true);
        green.getNode().textColor = 0xFF00FF00;
        green.getNode().fontScale = 1.5f;
        green.getNode().offset = new Vec3(0, 2, 0);
        a.addPropertyBinding(
                PropertyBindingPath.parse(a.rootParametersId, "Label"),
                PropertyBindingPath.parse(green.id, "bindableText"));
        debugText(a, shownA, "estest A off", true).<StateTreeDebugTextTask.Data>getInstanceData().enabled = false;
        StateTreeEditorData b = tree();
        debugText(b, shownThenGone(b), "estest B", true).getNode().textColor = 0;
        StateTreeEditorData c = tree();
        debugText(c, shownThenGone(c), "estest C world", false).getNode().offset = inWorld;
        StateTreeComponent bodyA = body(helper, 2, 2, 2, a, false);
        StateTreeComponent bodyB = body(helper, 5, 2, 2, b, false);
        StateTreeComponent bodyC = body(helper, 5, 2, 5, c, false);
        Vec3[] stood = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        bodyA.isRunning() && bodyB.isRunning() && bodyC.isRunning(), "all three running"))
                .thenExecute(() -> {
                    DebugDraw.Text shown = drawn(helper, "estest A");
                    helper.assertTrue(shown != null, "A's drawn: " + DebugDraw.texts(helper.getLevel()));
                    stood[0] = bodyA.hostEntity().position();
                    helper.assertTrue(
                            where(shown).distanceTo(stood[0].add(0, 2, 0)) < 1.0e-6,
                            "two blocks above A: " + shown + " vs " + stood[0]);
                    helper.assertTrue(
                            shown.argb() == 0xFF00FF00 && shown.scale() == 1.5f && shown.shadow(),
                            "green, half as large again, with a shadow: " + shown);
                    DebugDraw.Text bound = drawn(helper, "estest A bound");
                    helper.assertTrue(
                            bound != null && where(bound).equals(where(shown)) && bound.argb() == 0xFF00FF00,
                            "the Bindable Text bound from the parameter, drawn the same: " + bound);
                    helper.assertTrue(drawn(helper, "estest A off") == null, "one switched off draws nothing");
                    DebugDraw.Text white = drawn(helper, "estest B");
                    helper.assertTrue(
                            white != null && white.argb() == 0xFFFFFFFF, "a transparent colour, white: " + white);
                    DebugDraw.Text world = drawn(helper, "estest C world");
                    helper.assertTrue(
                            world != null && where(world).distanceTo(inWorld) < 1.0e-6,
                            "with no actor, at its Offset in the world: " + world);
                    DebugDraw.string(
                            helper.getLevel(),
                            inWorld.add(0, 1, 0),
                            "estest drawn by the test",
                            null,
                            0xFFFFFFFF,
                            -1f,
                            true,
                            1f);
                    Vec3 moved = stood[0].add(0, 0, 3);
                    bodyA.hostEntity().teleportTo(moved.x, moved.y, moved.z);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(
                            bodyA.hostEntity().position().distanceTo(stood[0]) > 2.0,
                            "A moved: " + bodyA.hostEntity().position());
                    DebugDraw.Text shown = drawn(helper, "estest A");
                    helper.assertTrue(
                            shown != null && where(shown).distanceTo(stood[0].add(0, 2, 0)) < 1.0e-6,
                            "its text stays where A stood: " + shown);
                    bodyA.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        bodyA.getActiveStateNames().equals(List.of("Root", "Gone")),
                        "A gone on: " + bodyA.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            drawn(helper, "estest A") == null && drawn(helper, "estest A bound") == null,
                            "A's strings taken away: " + DebugDraw.texts(helper.getLevel()));
                    helper.assertTrue(
                            drawn(helper, "estest B") != null
                                    && drawn(helper, "estest C world") != null
                                    && drawn(helper, "estest drawn by the test") != null,
                            "B's and the world's left: " + DebugDraw.texts(helper.getLevel()));
                    bodyC.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        bodyC.getActiveStateNames().equals(List.of("Root", "Gone")),
                        "C gone on: " + bodyC.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            drawn(helper, "estest C world") == null
                                    && drawn(helper, "estest drawn by the test") == null,
                            "every string at a place in the world taken away: " + DebugDraw.texts(helper.getLevel()));
                    helper.assertTrue(
                            drawn(helper, "estest B") != null, "B's left: " + DebugDraw.texts(helper.getLevel()));
                })
                .thenSucceed();
    }

    /**
     * {@link DebugDraw}'s strings, kept as Unreal's {@code DrawDebugString} keeps them: 128 at most for one actor — later
     * ones not added — while another actor's and the world's still are; one of no duration drawn once, one of half a
     * second gone after it, one of −1 kept; one whose actor is removed taken away; an empty string from an actor taking
     * its strings away; Flush Debug Strings taking every one. Its own batch: it flushes the level.
     */
    @GameTest(template = "empty", batch = "debug_draw_strings", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void debugStringsAreKeptAsUnrealKeepsThem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        DebugDraw.flushDebugStrings(level);
        Pig a = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        Pig b = helper.spawn(EntityType.PIG, new BlockPos(5, 2, 2));
        a.setNoAi(true);
        b.setNoAi(true);
        Vec3 inWorld = at(helper, 8.5, 4, 2.5);
        for (int i = 0; i < DebugDraw.MAX_STRINGS_PER_ACTOR + 2; i++) {
            DebugDraw.string(level, Vec3.ZERO, "estest a" + i, a, 0, -1f, true, 1f);
        }
        DebugDraw.string(level, Vec3.ZERO, "estest b", b, 0, -1f, true, 1f);
        DebugDraw.string(level, inWorld, "estest world", null, 0, -1f, true, 1f);
        DebugDraw.string(level, inWorld, "estest once", null, 0, 0f, true, 1f);
        DebugDraw.string(level, inWorld, "estest half", null, 0, 0.5f, true, 1f);
        long ofA = DebugDraw.texts(level).stream()
                .filter(t -> t.text().startsWith("estest a"))
                .count();
        helper.assertTrue(ofA == DebugDraw.MAX_STRINGS_PER_ACTOR, "128 for one actor: " + ofA);
        helper.assertTrue(
                drawn(helper, "estest a127") != null && drawn(helper, "estest a128") == null,
                "the later ones not added");
        helper.assertTrue(
                drawn(helper, "estest b") != null && drawn(helper, "estest world") != null,
                "another actor's and the world's still added");
        helper.assertTrue(where(drawn(helper, "estest b")).distanceTo(b.position()) < 1.0e-6, "from where b stands");
        helper.assertTrue(
                drawn(helper, "estest once") != null && drawn(helper, "estest half") != null, "the timed ones");
        helper.startSequence()
                .thenIdle(1)
                .thenExecute(() -> {
                    helper.assertTrue(drawn(helper, "estest once") == null, "no duration: drawn once");
                    helper.assertTrue(drawn(helper, "estest half") != null, "half a second: still there");
                })
                .thenIdle(14)
                .thenExecute(() -> {
                    helper.assertTrue(drawn(helper, "estest half") == null, "half a second: gone");
                    helper.assertTrue(
                            drawn(helper, "estest world") != null && drawn(helper, "estest a0") != null, "−1: kept");
                    b.discard();
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    helper.assertTrue(drawn(helper, "estest b") == null, "its actor removed: taken away");
                    helper.assertTrue(drawn(helper, "estest a0") != null, "another actor's kept");
                    DebugDraw.string(level, Vec3.ZERO, "", a, 0, -1f, true, 1f);
                    helper.assertTrue(
                            DebugDraw.texts(level).stream()
                                    .noneMatch(t -> t.text().startsWith("estest a")),
                            "an empty string from a: a's taken away");
                    helper.assertTrue(drawn(helper, "estest world") != null, "the world's kept");
                    DebugDraw.flushDebugStrings(level);
                    helper.assertTrue(DebugDraw.texts(level).isEmpty(), "flushed: " + DebugDraw.texts(level));
                })
                .thenSucceed();
    }

    // ---- object conditions ----

    /** A state entered only if the owner is there, is itself, and is a living body; one asking for a zombie is not. */
    @GameTest(template = "empty", batch = "state_tree_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theObjectConditionsSeeTheOwner(GameTestHelper helper) {
        StateTreeComponent living = body(helper, 2, 2, 2, objectTree(LivingEntity.class), false);
        StateTreeComponent zombie = body(helper, 5, 2, 2, objectTree(Zombie.class), false);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(living.isRunning() && zombie.isRunning(), "both running"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            living.getActiveStateNames().equals(List.of("Root", "Owned")),
                            "valid, itself, living: " + living.getActiveStateNames());
                    helper.assertTrue(
                            zombie.getActiveStateNames().equals(List.of("Root", "Else")),
                            "a studio body is no zombie: " + zombie.getActiveStateNames());
                })
                .thenSucceed();
    }

    /** Object Is Valid: a body in the world is; one removed is not — Unreal's garbage — nor nothing. */
    @GameTest(template = "empty", batch = "state_tree_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRemovedBodyIsNotValid(GameTestHelper helper) {
        LivingEntity pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        helper.assertTrue(StateTreeObjectConditions.isValid(pig), "a body in the world is valid");
        pig.discard();
        helper.assertFalse(StateTreeObjectConditions.isValid(pig), "a removed one is not");
        helper.assertFalse(StateTreeObjectConditions.isValid(null), "nothing is not");
        helper.succeed();
    }

    /** Root → Owned ⟨Object Is Valid, Object Equals (owner, owner), Object Class Is {@code type}⟩, Else. */
    private static StateTreeEditorData objectTree(Class<?> type) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState owned = root.addChildState("Owned");
        waitForever(owned);
        var valid = owned.addEnterCondition(new StateTreeObjectConditions.IsValid());
        data.addPropertyBinding(owner(data), PropertyBindingPath.parse(valid.id, "object"));
        var equals = owned.addEnterCondition(new StateTreeObjectConditions.Equals());
        data.addPropertyBinding(owner(data), PropertyBindingPath.parse(equals.id, "left"));
        data.addPropertyBinding(owner(data), PropertyBindingPath.parse(equals.id, "right"));
        var classIs = owned.addEnterCondition(new StateTreeObjectConditions.ClassIs());
        classIs.<StateTreeObjectConditions.ClassIs.Data>getInstanceData().type = type;
        data.addPropertyBinding(owner(data), PropertyBindingPath.parse(classIs.id, "object"));
        waitForever(root.addChildState("Else"));
        return data;
    }

    // ---- Move To ----

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    private static void deck(GameTestHelper helper) {
        for (int x = 2; x <= 24; x++) {
            for (int z = 2; z <= 10; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
    }

    /** Navigation built round the body and the body standing: the tree may start. */
    private static void ready(GameTestHelper helper, StateTreeComponent component) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        LivingEntity body = (LivingEntity) component.hostEntity();
        helper.assertTrue(body.onGround(), "not standing yet");
        helper.assertTrue(system.isSettled(), "still building: " + system.stats());
        BlockPos pos = body.blockPosition();
        helper.assertTrue(
                system.section(NavSection.key(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4)) != null,
                "its own section not built");
    }

    /** Root → Going ⟨Move To⟩ —succeeded→ There, —failed→ Failed, —on Go→ Stopped. */
    private static StateTreeEditorData moveTree(
            StateTreeEditorData data, StateTreeEditorState root, StateTreeEditorNode<StateTreeMoveToTask>[] moveTo) {
        StateTreeEditorState going = root.addChildState("Going");
        moveTo[0] = going.addTask(new StateTreeMoveToTask());
        StateTreeEditorState there = root.addChildState("There");
        StateTreeEditorState failed = root.addChildState("Failed");
        StateTreeEditorState stopped = root.addChildState("Stopped");
        waitForever(there);
        waitForever(failed);
        waitForever(stopped);
        going.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, there);
        going.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, failed);
        going.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, stopped);
        return data;
    }

    /**
     * A move another asks for in Move To's place: one nobody forced is not Move To's end — it waits on, as Unreal's
     * {@code UAITask_MoveTo} does, even once that other move has ended; one a script forced ends it, failed — a script's
     * move to where the body already stands too, as Unreal's {@code MoveToLocation} aborts the move under way
     * {@code ForcedScript | NewRequest} before it finds the body there.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void aMoveAskedForInMoveTosPlaceEndsItOnlyWhenForced(GameTestHelper helper) {
        deck(helper);
        int[] lanes = {4, 7, 10};
        StateTreeComponent[] bodies = new StateTreeComponent[3];
        for (int i = 0; i < 3; i++) {
            StateTreeEditorData data = tree();
            StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
            moveTree(data, data.addSubTree("Root"), moveTo);
            moveTo[0].<StateTreeMoveToTask.Data>getInstanceData().destination =
                    at(helper, 22.5, DECK + 1, lanes[i] + 0.5);
            bodies[i] = body(helper, 4, DECK + 1, lanes[i], data, true);
        }
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (StateTreeComponent body : bodies) {
                        ready(helper, body);
                    }
                })
                .thenExecute(() -> {
                    for (StateTreeComponent body : bodies) {
                        body.startLogic();
                    }
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    AIControllerComponent plain = bodies[0].owner().getComponent(AIControllerComponent.class);
                    AIControllerComponent forced = bodies[1].owner().getComponent(AIControllerComponent.class);
                    AIControllerComponent forcedHere = bodies[2].owner().getComponent(AIControllerComponent.class);
                    // somewhere else, so each is a move made, not one already there
                    plain.moveTo(com.lowdragmc.entitystudio.runtime.navigation.MoveRequest.toLocation(
                            at(helper, 3.5, DECK + 1, 4.5)));
                    forced.moveToLocation(at(helper, 3.5, DECK + 1, 7.5));
                    helper.assertTrue(
                            following(bodies[2]).status() == PathFollowingStatus.MOVING, "the third on its way");
                    forcedHere.moveToLocation(bodies[2].hostEntity().position());
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        bodies[1].getActiveStateNames().equals(List.of("Root", "Failed")),
                        "a forced move ends Move To, failed: " + bodies[1].getActiveStateNames()))
                .thenWaitUntil(() -> helper.assertTrue(
                        in(bodies[2], "Root", "Failed"),
                        "and a forced one to where the body stands: " + bodies[2].getActiveStateNames()))
                .thenWaitUntil(() -> helper.assertTrue(
                        bodies[0]
                                        .owner()
                                        .getComponent(PathFollowingComponent.class)
                                        .status()
                                == PathFollowingStatus.IDLE,
                        "the move that took Move To's place ended"))
                .thenIdle(2)
                .thenExecute(() -> helper.assertTrue(
                        bodies[0].getActiveStateNames().equals(List.of("Root", "Going")),
                        "one nobody forced does not, nor its end: " + bodies[0].getActiveStateNames()))
                .thenSucceed();
    }

    /**
     * A tree woken during a Delay — by an event nothing waits for — counts the time since it started: the Delay still ends
     * a second after it began, not a second after the wake.
     */
    @GameTest(template = "empty", batch = "state_tree_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTreeWokenDuringADelayCountsTheTimeSinceItStarted(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new StateTreeDelayTask());
        a.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, b);
        waitForever(b);
        StateTreeComponent component = body(helper, 2, 2, 2, data, false);
        long started = helper.getLevel().getGameTime();
        helper.startSequence()
                .thenExecute(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "A")),
                        "started in A as the body was given its tree: " + component.getActiveStateNames()))
                .thenIdle(10)
                .thenExecute(() -> component.sendStateTreeEvent(GameplayTag.of("Test.StateTree.Nodes.Nothing")))
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "B")),
                        "in B: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    long waited = helper.getLevel().getGameTime() - started;
                    helper.assertTrue(waited >= 19 && waited <= 22, "a second from the start, wake or not: " + waited);
                })
                .thenSucceed();
    }

    /** A walker running {@link #moveTree} to {@code destination}, standing at {@code (4, lane)} on the deck. */
    @SuppressWarnings("unchecked")
    private static StateTreeComponent walker(GameTestHelper helper, int lane, Vec3 destination) {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
        moveTree(data, data.addSubTree("Root"), moveTo);
        moveTo[0].<StateTreeMoveToTask.Data>getInstanceData().destination = destination;
        return body(helper, 4, DECK + 1, lane, data, true);
    }

    private static PathFollowingComponent following(StateTreeComponent component) {
        return component.owner().getComponent(PathFollowingComponent.class);
    }

    private static boolean in(StateTreeComponent component, String... states) {
        return component.getActiveStateNames().equals(List.of(states));
    }

    /**
     * Move To a place: the body walks there and the state succeeds. A Destination that cannot move is not ticked for —
     * the tree sleeps while the body goes, woken by the move's end.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void moveToTakesTheBodyThere(GameTestHelper helper) {
        deck(helper);
        Vec3 goal = at(helper, 18.5, DECK + 1, 5.5);
        StateTreeComponent component = walker(helper, 5, goal);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, component))
                .thenExecute(component::startLogic)
                .thenExecute(() ->
                        helper.assertTrue(in(component, "Root", "Going"), "going: " + component.getActiveStateNames()))
                .thenWaitUntil(() -> helper.assertTrue(
                        following(component).status() == PathFollowingStatus.MOVING,
                        "moving: " + following(component).status()))
                .thenIdle(3)
                .thenExecute(() ->
                        helper.assertFalse(component.isTickEnabled(), "nothing to tick while it goes: the tree asleep"))
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "There"),
                        "there: " + component.getActiveStateNames() + " at "
                                + component.hostEntity().position()))
                .thenExecute(() -> helper.assertTrue(
                        component.hostEntity().position().distanceTo(goal) < 1.5,
                        "and it is there: " + component.hostEntity().position()))
                .thenSucceed();
    }

    /**
     * Mid-way, leaving Move To's state — by an event — or stopping the tree stops the body: its move is cancelled, and the
     * body stays short of the goal, not walking on.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void leavingMoveToOrStoppingTheTreeStopsTheBody(GameTestHelper helper) {
        deck(helper);
        Vec3 goalLeft = at(helper, 22.5, DECK + 1, 3.5);
        Vec3 goalStopped = at(helper, 22.5, DECK + 1, 8.5);
        StateTreeComponent left = walker(helper, 3, goalLeft);
        StateTreeComponent stopped = walker(helper, 8, goalStopped);
        Vec3[] at = new Vec3[2];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ready(helper, left);
                    ready(helper, stopped);
                })
                .thenExecute(() -> {
                    left.startLogic();
                    stopped.startLogic();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        following(left).status() == PathFollowingStatus.MOVING
                                && following(stopped).status() == PathFollowingStatus.MOVING,
                        "both moving"))
                .thenIdle(10)
                .thenExecute(() -> {
                    left.sendStateTreeEvent(GO);
                    stopped.stopLogic("test");
                    helper.assertFalse(stopped.isRunning(), "the tree stopped");
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(in(left, "Root", "Stopped"), "left: " + left.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            following(left).status() == PathFollowingStatus.IDLE
                                    && following(stopped).status() == PathFollowingStatus.IDLE,
                            "both moves cancelled: " + following(left).status() + ", "
                                    + following(stopped).status());
                    at[0] = left.hostEntity().position();
                    at[1] = stopped.hostEntity().position();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(
                            left.hostEntity().position().distanceTo(at[0]) < 1.5,
                            "the body that left stays: " + at[0] + " → "
                                    + left.hostEntity().position());
                    helper.assertTrue(
                            stopped.hostEntity().position().distanceTo(at[1]) < 1.5,
                            "the one stopped stays: " + at[1] + " → "
                                    + stopped.hostEntity().position());
                    helper.assertTrue(
                            left.hostEntity().position().distanceTo(goalLeft) > 4.0
                                    && stopped.hostEntity().position().distanceTo(goalStopped) > 4.0,
                            "both short of their goals");
                })
                .thenSucceed();
    }

    /**
     * A state running Move To taken again by its own transition — an event that sends it again, the state Sustained —
     * leaves Move To and enters it again: the move cancelled on the way out does not fail the state (Unreal's task stops
     * listening before it cancels, {@code AITask_MoveTo.cpp:265-283}), a new move is made, and the body gets there.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void aMoveToStateTakenAgainGoesOn(GameTestHelper helper) {
        deck(helper);
        Vec3 goal = at(helper, 22.5, DECK + 1, 5.5);
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
        StateTreeEditorState root = data.addSubTree("Root");
        moveTree(data, root, moveTo);
        StateTreeEditorState going = root.children.get(0);
        going.addTransition(TransitionTrigger.ON_EVENT, AGAIN, TransitionType.GOTO_STATE, going);
        moveTo[0].<StateTreeMoveToTask.Data>getInstanceData().destination = goal;
        StateTreeComponent component = body(helper, 4, DECK + 1, 5, data, true);
        long[] firstMove = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, component))
                .thenExecute(component::startLogic)
                .thenWaitUntil(() -> helper.assertTrue(
                        following(component).status() == PathFollowingStatus.MOVING,
                        "moving: " + following(component).status()))
                .thenIdle(5)
                .thenExecute(() -> {
                    firstMove[0] = following(component).currentRequestId();
                    component.sendStateTreeEvent(AGAIN);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(
                            in(component, "Root", "Going"), "still going: " + component.getActiveStateNames());
                    helper.assertTrue(
                            following(component).status() == PathFollowingStatus.MOVING
                                    && following(component).currentRequestId() != firstMove[0],
                            "on a new move: " + following(component).currentRequestId() + " after " + firstMove[0]);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "There"),
                        "there: " + component.getActiveStateNames() + " at "
                                + component.hostEntity().position()))
                .thenSucceed();
    }

    /**
     * Move To a Target Actor — a pig, through a parameter set on the component: tracked (Track Moving Goal, the default),
     * the body goes after the pig to where it is moved; not tracked, to where the pig stood as the state was entered. Each
     * succeeds where it went.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void moveToGoesAfterATargetActorOrToWhereItStood(GameTestHelper helper) {
        deck(helper);
        Pig[] pigs = new Pig[2];
        StateTreeComponent[] bodies = new StateTreeComponent[2];
        for (int i = 0; i < 2; i++) {
            int lane = 3 + i * 5;
            pigs[i] = helper.spawn(EntityType.PIG, new BlockPos(22, DECK + 1, lane));
            pigs[i].setNoAi(true);
            StateTreeEditorData data = tree();
            data.rootParameters.add("Target", Entity.class);
            StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
            moveTree(data, data.addSubTree("Root"), moveTo);
            moveTo[0].<StateTreeMoveToTask.Data>getInstanceData().trackMovingGoal = i == 0;
            data.addPropertyBinding(
                    PropertyBindingPath.parse(data.rootParametersId, "Target"),
                    PropertyBindingPath.parse(moveTo[0].id, "targetActor"));
            bodies[i] = body(helper, 4, DECK + 1, lane, data, true);
        }
        Vec3 stood = at(helper, 22.5, DECK + 1, 8.5);
        Vec3 trackedTo = at(helper, 13.5, DECK + 1, 5.5);
        Vec3 untrackedTo = at(helper, 18.5, DECK + 1, 5.5);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ready(helper, bodies[0]);
                    ready(helper, bodies[1]);
                })
                .thenExecute(() -> {
                    for (int i = 0; i < 2; i++) {
                        helper.assertTrue(bodies[i].setParameterOverride("Target", pigs[i]), "the pig taken");
                        bodies[i].startLogic();
                    }
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(in(bodies[0], "Root", "Going") && in(bodies[1], "Root", "Going"), "both going");
                    pigs[0].teleportTo(trackedTo.x, trackedTo.y, trackedTo.z);
                    pigs[1].teleportTo(untrackedTo.x, untrackedTo.y, untrackedTo.z);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(bodies[0], "Root", "There") && in(bodies[1], "Root", "There"),
                        "both there: " + bodies[0].getActiveStateNames() + ", " + bodies[1].getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            bodies[0].hostEntity().position().distanceTo(trackedTo) < 1.5,
                            "tracked: by the pig where it went: "
                                    + bodies[0].hostEntity().position());
                    helper.assertTrue(
                            bodies[1].hostEntity().position().distanceTo(stood) < 1.0,
                            "not tracked: where the pig stood: "
                                    + bodies[1].hostEntity().position());
                })
                .thenSucceed();
    }

    /**
     * Move To answered as its state is entered: a Destination with no ground near — four blocks up in the air — fails it
     * at once, the body not set off; one where the body stands already succeeds it at once.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void moveToIsAnsweredAtOnceWhenItCannotGoOrIsThere(GameTestHelper helper) {
        deck(helper);
        Vec3 inTheAir = at(helper, 13.5, DECK + 5, 3.5);
        Vec3 whereItStands = at(helper, 4.5, DECK + 1, 8.5);
        StateTreeComponent cannot = walker(helper, 3, inTheAir);
        StateTreeComponent there = walker(helper, 8, whereItStands);
        long[] started = new long[1];
        Vec3[] stood = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ready(helper, cannot);
                    ready(helper, there);
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            there.hostEntity().position().distanceTo(whereItStands) < 0.1,
                            "standing on its Destination: " + there.hostEntity().position());
                    stood[0] = cannot.hostEntity().position();
                    started[0] = helper.getLevel().getGameTime();
                    cannot.startLogic();
                    there.startLogic();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(cannot, "Root", "Failed") && in(there, "Root", "There"),
                        "failed, and there: " + cannot.getActiveStateNames() + ", " + there.getActiveStateNames()))
                .thenExecute(() -> {
                    long waited = helper.getLevel().getGameTime() - started[0];
                    helper.assertTrue(waited <= 2, "answered as the state was entered: " + waited + " ticks");
                    helper.assertTrue(
                            following(cannot).status() == PathFollowingStatus.IDLE
                                    && cannot.hostEntity().position().distanceTo(stood[0]) < 0.2,
                            "the body not set off: " + cannot.hostEntity().position());
                })
                .thenSucceed();
    }

    /**
     * Destination bound and moved less than Destination Move Tolerance: Move To does not send the body again — the move
     * it made goes on, and the body ends where it was first sent, not where Destination went.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void aDestinationMovedLessThanItsToleranceIsNotFollowed(GameTestHelper helper) {
        registerNodes();
        deck(helper);
        Vec3 first = at(helper, 22.5, DECK + 1, 4.5);
        Vec3 second = at(helper, 22.5, DECK + 1, 6.5);
        StateTreeEditorData data = tree();
        StateTreeEditorNode<MovingGoal> global = data.addGlobalTask(new MovingGoal());
        global.<MovingGoal.Data>getInstanceData().first = first;
        global.<MovingGoal.Data>getInstanceData().second = second;
        global.<MovingGoal.Data>getInstanceData().switchAt = 20;
        StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
        moveTree(data, data.addSubTree("Root"), moveTo);
        moveTo[0].<StateTreeMoveToTask.Data>getInstanceData().destinationMoveTolerance = 3.0f;
        data.addPropertyBinding(
                PropertyBindingPath.parse(global.id, "goal"), PropertyBindingPath.parse(moveTo[0].id, "destination"));
        StateTreeComponent component = body(helper, 4, DECK + 1, 5, data, true);
        long[] move = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, component))
                .thenExecute(component::startLogic)
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(following(component).status() == PathFollowingStatus.MOVING, "moving");
                    move[0] = following(component).currentRequestId();
                })
                .thenIdle(20)
                .thenExecute(() -> helper.assertTrue(
                        following(component).status() == PathFollowingStatus.MOVING
                                && following(component).currentRequestId() == move[0],
                        "Destination moved two blocks, under the tolerance of three: still the first move, "
                                + following(component).currentRequestId() + " vs " + move[0]))
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "There"),
                        "there: " + component.getActiveStateNames() + " at "
                                + component.hostEntity().position()))
                .thenExecute(() -> helper.assertTrue(
                        component.hostEntity().position().distanceTo(first) < 1.0,
                        "where it was first sent: " + component.hostEntity().position()))
                .thenSucceed();
    }

    /**
     * Destination moved, as the body goes, to where the body is: Move To, ticked, sends it there — there already, the move
     * ends at once, inside the tree's tick — and the state succeeds where the body was, short of where it was first sent.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void aDestinationMovedToTheBodyEndsTheMoveInTheTreesTick(GameTestHelper helper) {
        registerNodes();
        deck(helper);
        Vec3 first = at(helper, 22.5, DECK + 1, 5.5);
        StateTreeEditorData data = tree();
        StateTreeEditorNode<MovingGoal> global = data.addGlobalTask(new MovingGoal());
        global.<MovingGoal.Data>getInstanceData().first = first;
        global.<MovingGoal.Data>getInstanceData().toOwner = true;
        global.<MovingGoal.Data>getInstanceData().switchAt = 20;
        StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
        moveTree(data, data.addSubTree("Root"), moveTo);
        data.addPropertyBinding(
                PropertyBindingPath.parse(global.id, "goal"), PropertyBindingPath.parse(moveTo[0].id, "destination"));
        StateTreeComponent component = body(helper, 4, DECK + 1, 5, data, true);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, component))
                .thenExecute(component::startLogic)
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "There"),
                        "there: " + component.getActiveStateNames() + " at "
                                + component.hostEntity().position()))
                .thenExecute(() -> helper.assertTrue(
                        component.hostEntity().position().distanceTo(first) > 6.0,
                        "where the body was, short of where it was first sent: "
                                + component.hostEntity().position()))
                .thenSucceed();
    }

    /**
     * Destination bound to a global task's output that moves: Move To — ticked for it, as Unreal's compile decides — sends
     * the body on to the new place, and succeeds there.
     */
    @GameTest(template = "nav_area", batch = "state_tree_move", timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void moveToFollowsADestinationThatMoves(GameTestHelper helper) {
        registerNodes();
        deck(helper);
        Vec3 first = at(helper, 22.5, DECK + 1, 3.5);
        Vec3 second = at(helper, 12.5, DECK + 1, 9.5);
        StateTreeEditorData data = tree();
        StateTreeEditorNode<MovingGoal> global = data.addGlobalTask(new MovingGoal());
        global.<MovingGoal.Data>getInstanceData().first = first;
        global.<MovingGoal.Data>getInstanceData().second = second;
        global.<MovingGoal.Data>getInstanceData().switchAt = 30;
        StateTreeEditorNode<StateTreeMoveToTask>[] moveTo = new StateTreeEditorNode[1];
        moveTree(data, data.addSubTree("Root"), moveTo);
        data.addPropertyBinding(
                PropertyBindingPath.parse(global.id, "goal"), PropertyBindingPath.parse(moveTo[0].id, "destination"));
        StateTreeComponent component = body(helper, 4, DECK + 1, 5, data, true);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, component))
                .thenExecute(component::startLogic)
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "There")),
                        "there: " + component.getActiveStateNames() + " at "
                                + component.hostEntity().position()))
                .thenExecute(() -> helper.assertTrue(
                        component.hostEntity().position().distanceTo(second) < 1.5,
                        "at the second place, not the first: "
                                + component.hostEntity().position()))
                .thenSucceed();
    }
}
