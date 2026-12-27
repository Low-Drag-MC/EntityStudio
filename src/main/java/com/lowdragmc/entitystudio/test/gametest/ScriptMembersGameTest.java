package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.settings.ClimbingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FallingSettings;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagLibrary;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.LatentAction;
import com.lowdragmc.entitystudio.runtime.script.LatentInfo;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.MemberStruct;
import com.lowdragmc.entitystudio.runtime.script.member.MemberTargets;
import com.lowdragmc.entitystudio.runtime.script.member.PinType;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Script members (doc 47), end to end: the build's tables as the runtime reads them, and the three
 * nodes every member is placed as — through a real script on a real tree, so what is asserted is the Java
 * side of each call, not the pins alone.
 *
 * <p>{@link Fixture} is a component of this package, annotated like any other and read by the same
 * processor, so it carries every shape a member can have without leaning on a gameplay class for it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptMembersGameTest {

    private ScriptMembersGameTest() {}

    /** Every shape a member can have, on one component. */
    @ScriptClass(category = "es_test", formerNames = Fixture.FORMER_NAME)
    public static final class Fixture extends ESComponent {

        /** What this class was called before a move, as a graph saved then names it. */
        static final String FORMER_NAME = "com.lowdragmc.entitystudio.test.gametest.OldScriptFixture";

        static final String TYPE = "script_member_fixture";

        int calls;
        String lastWord = "";
        int labelWrites;
        float total;

        /** Read and written straight in the field, so a write marks the state dirty. */
        @ScriptProperty
        public int counter;

        /** A name, read and written through its accessors. */
        @ScriptProperty(getter = "label", setter = "setLabel")
        private String label = "";

        /** Read only. */
        @ScriptProperty(readOnly = true)
        public int fixed = 7;

        /** A colour, as a field with no colour annotation says it. */
        @ScriptProperty(kind = "color")
        public int tint = 0xFFFFFFFF;

        @Override
        public String type() {
            return TYPE;
        }

        /** The label — read through this getter. */
        public String label() {
            return label;
        }

        /** Sets the label, counting the writes that came through here. */
        public void setLabel(String value) {
            labelWrites++;
            label = value;
        }

        /**
         * Counts one call.
         *
         * @return the count after it
         */
        @ScriptCallable
        public int bump() {
            return ++calls;
        }

        /**
         * Doubles a number.
         *
         * @param x the number
         */
        @ScriptCallable(pure = true)
        public float twice(float x) {
            return x * 2f;
        }

        /**
         * A parcel, handed over taken apart.
         *
         * @param howMany its count
         */
        @ScriptCallable(pure = true)
        @ScriptPin(split = true)
        public static Parcel splitParcel(int howMany) {
            return new Parcel("split", howMany, 1.5f);
        }

        /**
         * Packs a parcel, counting the call, and hands it over taken apart.
         *
         * @param howMany its count
         */
        @ScriptCallable
        @ScriptPin(split = true)
        public Parcel packParcel(int howMany) {
            calls++;
            return new Parcel("packed", howMany, 3f);
        }

        /** No parcel at all, handed over taken apart. */
        @Nullable
        @ScriptCallable
        @ScriptPin(split = true)
        public Parcel noParcel() {
            return null;
        }

        /**
         * Adds to a running total — a call with a number going in and nothing coming back.
         *
         * @param amount how much
         */
        @ScriptCallable
        public void nudge(float amount) {
            total += amount;
        }

        /**
         * Remembers a word.
         *
         * @param word the word
         */
        @ScriptCallable(formerNames = "speak")
        public void say(String word) {
            lastWord = word;
        }

        /**
         * Whether the object is the one this component is on.
         *
         * @param object the object; unwired, the script's own
         */
        @ScriptCallable(pure = true)
        public boolean isOwner(@ScriptPin(defaultToSelf = true) ESObject object) {
            return object == owner();
        }

        /** Throws. */
        @ScriptCallable
        public void explode() {
            throw new IllegalStateException("the fixture explodes");
        }

        /**
         * Adds to the count on every fixture it reaches.
         *
         * @param amount how much
         */
        @ScriptCallable(each = true)
        public void add(int amount) {
            calls += amount;
        }

        /**
         * Waits for the test to {@link Signal#fire} it — a latent function of another mod's: its own action, no
         * timer. Reached again while it waits, it keeps that wait and takes the newer tag, as this function decides.
         *
         * @param tag what the wait was last reached with
         */
        @ScriptCallable
        public void waitForSignal(LatentInfo latent, int tag) {
            Signal pending = latent.existing(Signal.class);
            if (pending != null) {
                pending.tag = tag;
                return;
            }
            Signal signal = new Signal(this, latent, tag);
            signals.add(signal);
            latent.start(signal);
        }

        final List<Signal> signals = new ArrayList<>();
        /** How many of the waits {@link #waitForSignal} started were let go. */
        int signalsCancelled;

        /**
         * Waits for nothing: its action finishes as it starts — a wait whose condition already holds. Reached again
         * while that is still to come back, it keeps it.
         */
        @ScriptCallable
        public void waitForNothing(LatentInfo latent) {
            if (latent.existing(Signal.class) != null) {
                return;
            }
            Signal done = new Signal(this, latent, 0);
            latent.start(done);
            done.fire();
        }

        /**
         * Adds two numbers.
         *
         * @param a one
         * @param b the other
         */
        @ScriptCallable(pure = true)
        public static int sum(int a, int b) {
            return a + b;
        }

        /** How many times it has been asked — a value that says how often a pure node was worked out. */
        @ScriptCallable(pure = true)
        public static int nextCount() {
            return ++counted;
        }

        static int counted;

        /** Only where the copy has authority. */
        @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
        public void serverOnly() {
            calls += 100;
        }

        /** Three tags — a container to carry across a wire. */
        @ScriptCallable(pure = true)
        public static GameplayTagContainer threeTags() {
            return GameplayTagContainer.of(
                    GameplayTag.of("test.members.a"),
                    GameplayTag.of("test.members.b"),
                    GameplayTag.of("test.members.c"));
        }

        /**
         * How many tags a container holds.
         *
         * @param tags the container
         */
        @ScriptCallable(pure = true)
        public static int tagCount(GameplayTagContainer tags) {
            return tags.size();
        }

        /**
         * Pins that start somewhere of their own.
         *
         * @param scale a vector, from text
         * @param tint  an ARGB colour, from hex
         * @param side  an enum given nothing
         */
        @ScriptCallable
        public void startsAt(
                @ScriptPin(defaultValue = "1, 2, 3") Vector3f scale,
                @ScriptPin(kind = "color", defaultValue = "0xFFFF0000") int tint,
                ScriptSide side) {}

        /**
         * The name of the object the run is on, and a suffix — the run handed over rather than wired.
         *
         * @param context the run
         * @param suffix  what follows the name
         */
        @ScriptCallable(pure = true)
        public static String whereAmI(ScriptContext context, String suffix) {
            ESObject owner = context.owner();
            return (owner == null ? "nowhere" : owner.name()) + suffix;
        }

        /**
         * The tags' names, joined — each element of a list of tags read as a tag.
         *
         * @param tags the tags
         */
        @ScriptCallable(pure = true)
        public static String tagNames(List<GameplayTag> tags) {
            StringBuilder out = new StringBuilder();
            for (GameplayTag tag : tags) {
                out.append(out.isEmpty() ? "" : ",").append(tag.name());
            }
            return out.toString();
        }

        /** Two tags as a list — each onto a wire as a tag pin carries one. */
        @ScriptCallable(pure = true)
        public static List<GameplayTag> twoTags() {
            return List.of(GameplayTag.of("test.members.a"), GameplayTag.of("test.members.b"));
        }

        /**
         * How many different tags there are — a set made of whatever list came.
         *
         * @param tags the tags
         */
        @ScriptCallable(pure = true)
        public static int distinctTags(Set<GameplayTag> tags) {
            return tags.size();
        }

        /**
         * The side it was handed, by name — "none" for nothing.
         *
         * @param side the side
         */
        @ScriptCallable(pure = true)
        public static String sideName(ScriptSide side) {
            return side == null ? "none" : side.name();
        }

        /**
         * Adds one to the list it was handed and counts it — a member changing what it was given, its own to change.
         *
         * @param numbers the numbers; unwired, an empty list of its own
         */
        @ScriptCallable(pure = true)
        public static int addedCount(List<Integer> numbers) {
            numbers.add(1);
            return numbers.size();
        }

        /**
         * How many of the list are objects — an element that is not one is none.
         *
         * @param objects the objects
         */
        @ScriptCallable(pure = true)
        public static int objectCount(List<ESObject> objects) {
            int count = 0;
            for (ESObject object : objects) {
                count += object != null ? 1 : 0;
            }
            return count;
        }
    }

    /**
     * A value a script makes and takes apart.
     *
     * @param name  what it is called
     * @param count how many
     * @param scale how big — 2 until given
     */
    @ScriptStruct
    @ScriptClass(category = "es_test")
    public record Parcel(
            @ScriptProperty String name,
            @ScriptProperty int count,
            @ScriptProperty @ScriptPin(defaultValue = "2") float scale) {

        /** The count, doubled — a value worked out from the others. */
        @ScriptProperty
        public int twiceCount() {
            return count * 2;
        }
    }

    /** What {@link Fixture#waitForSignal} waits on: finished when the test fires it, let go when the graph goes. */
    static final class Signal implements LatentAction {
        final Fixture fixture;
        final LatentInfo latent;
        int tag;
        boolean cancelled;

        Signal(Fixture fixture, LatentInfo latent, int tag) {
            this.fixture = fixture;
            this.latent = latent;
            this.tag = tag;
        }

        void fire() {
            fixture.signals.remove(this);
            latent.finish(this);
        }

        @Override
        public void cancel() {
            cancelled = true;
            fixture.signalsCancelled++;
            fixture.signals.remove(this);
        }
    }

    /** A class whose members only an ability's graph has a target for. */
    @ScriptClass(category = "es_test")
    public static final class AbilityOnly {

        /** Only in an ability. */
        @ScriptCallable(pure = true)
        public int abilityValue() {
            return 1;
        }

        /** Everywhere: a static function has no target to lack. */
        @ScriptCallable(pure = true)
        public static int everywhereValue() {
            return 2;
        }
    }

    // ---- a tree to run on ----

    private static final String SCRIPT_REF = "estest:script_members";

    /**
     * A root carrying a fixture and the script, with a child {@code arm} carrying another fixture, on {@code body} —
     * whose {@code frameThenTick} advances the tree's clock.
     */
    record Run(ESObject root, Fixture own, Fixture arm, ScriptComponent script, Pig body) {
        EsScriptRunner runner() {
            return script.runner();
        }

        Object read(String variable) {
            return script.runner().variable(variable);
        }
    }

    static Run run(GameTestHelper helper, CompoundTag script) {
        return run(helper, script, root -> {});
    }

    /** {@link #run(GameTestHelper, CompoundTag)} with more on the tree's root, put there before the script runs. */
    static Run run(GameTestHelper helper, CompoundTag script, Consumer<ESObject> more) {
        ESComponents.register(Fixture.TYPE, Fixture::new);
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    root.addComponent(new Fixture());
                    ESObject arm = new ESObject("arm");
                    arm.addComponent(new Fixture());
                    root.addChild(arm);
                    more.accept(root);
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        blueprint.setUpdateRateOptimization(false);
        ESObject root = blueprint.owner();
        Fixture own = root.getComponent(Fixture.class);
        Fixture arm = root.findByName("arm").getComponent(Fixture.class);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        ScriptComponent scripted = root.getComponent(ScriptComponent.class);
        assertTrue(helper, "the script ran", scripted != null && scripted.runner() != null);
        return new Run(root, own, arm, scripted, pig);
    }

    /** A graph whose Begin Play runs the nodes {@code build} chains, each after the one before. */
    static CompoundTag script(Consumer<Chain> build) {
        EsScriptGraph graph = new EsScriptGraph();
        Chain chain = new Chain(graph.graphModel);
        build.accept(chain);
        return graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A graph whose custom event {@code event} runs the nodes {@code build} chains — run when the test calls it. */
    static CompoundTag onEvent(String event, Consumer<Chain> build) {
        EsScriptGraph graph = new EsScriptGraph();
        NodeModel entry =
                GraphAuthoring.addNode(graph.graphModel, EsLatentNodes.CustomScriptEvent.class, new Vector2f());
        GraphAuthoring.setOption(entry, "name", event);
        Chain chain = new Chain(graph.graphModel, entry);
        build.accept(chain);
        return graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Builds a straight line of exec nodes from an entry. */
    static final class Chain {
        final CustomGraphModelImpl model;
        NodeModel last;
        float x = 300;

        Chain(CustomGraphModelImpl model) {
            this(model, GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0)));
        }

        Chain(CustomGraphModelImpl model, NodeModel entry) {
            this.model = model;
            this.last = entry;
        }

        /** Runs {@code node} next. */
        NodeModel then(NodeModel node) {
            GraphAuthoring.wire(model, last, "next", node, "trigger");
            last = node;
            return node;
        }

        NodeModel call(String name) {
            return then(GraphAuthoring.addFunction(model, Fixture.class, name, next()));
        }

        /** A pure node placed off the line, for something to read. */
        NodeModel pure(Class<?> owner, String name) {
            return GraphAuthoring.addFunction(model, owner, name, new Vector2f(x, 200));
        }

        /** Keeps what {@code port} of {@code from} says in the variable. */
        void keep(String variable, NodeModel from, String port) {
            NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, next());
            GraphAuthoring.setOption(set, "varName", variable);
            GraphAuthoring.wire(model, from, port, set, "value");
            then(set);
        }

        Vector2f next() {
            Vector2f at = new Vector2f(x, 0);
            x += 300;
            return at;
        }
    }

    // ---- the tables ----

    /** What this mod annotated, class by class — every table the runtime must be able to read. */
    private static final List<Class<?>> OURS = List.of(
            ColliderComponent.class,
            Body.class,
            CollisionLease.class,
            WorldUIComponent.class,
            HUDComponent.class,
            MeshRendererBase.class,
            FxPlayer.class,
            FxHandle.class,
            ESTimers.class,
            com.lowdragmc.entitystudio.runtime.prefab.BoundedRenderer.class,
            com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.ClothInteractor.class,
            com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent.class,
            com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent.class,
            com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary.class,
            com.lowdragmc.entitystudio.runtime.script.TimerLibrary.class,
            ScriptContext.class,
            ESObject.class,
            ESTransform.class,
            ESComponent.class,
            BoundEvents.class,
            ActionSource.class,
            MotionWarpingComponent.class,
            WarpTarget.class,
            MotionWarpings.class,
            com.lowdragmc.entitystudio.runtime.warp.MotionWarpingWindowData.class,
            WarpEvents.RootMotionCall.class,
            WarpEvents.ConditionCall.class,
            FxPlaybacks.class,
            ESPreload.class,
            WorldReticleComponent.class,
            HitResult.class,
            OverlapResult.class,
            DebugDraw.class,
            com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary.class,
            com.lowdragmc.entitystudio.runtime.collision.TraceResults.class,
            com.lowdragmc.entitystudio.runtime.collision.OverlapResults.class,
            ESEntityRuntime.class,
            GameplayTagLibrary.class,
            com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent.JointAnglesInDegrees.class,
            com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent.class,
            com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent.ElementTransform.class,
            com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent.class,
            com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent.BodyTarget.class,
            com.lowdragmc.entitystudio.core.physics.SpringSetting.class,
            com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings.class,
            com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot.class,
            com.lowdragmc.entitystudio.runtime.physics.PhysicsBody.class,
            com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent.class,
            com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent.class,
            com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent.ConstrainedComponents.class,
            com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent.ConstraintForces.class,
            com.lowdragmc.entitystudio.runtime.control.ControllerComponent.class,
            com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class,
            com.lowdragmc.entitystudio.runtime.movement.MovementComponent.PredictedMovement.class,
            com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings.class,
            com.lowdragmc.entitystudio.core.movement.settings.StanceSettings.class,
            com.lowdragmc.entitystudio.core.movement.settings.FlightSettings.class,
            com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings.class,
            FallingSettings.class,
            ClimbingSettings.class,
            com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.class,
            com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier.class,
            com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier.class,
            com.lowdragmc.entitystudio.core.movement.modifier.ScaledTurnModifier.class,
            com.lowdragmc.entitystudio.core.movement.modifier.SpeedCapModifier.class,
            com.lowdragmc.entitystudio.core.movement.modifier.PlaneConstraintModifier.class,
            com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.ChangeModeEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.SetSprintingEffect.class,
            com.lowdragmc.entitystudio.core.movement.instant.SetFacingEffect.class,
            com.lowdragmc.entitystudio.runtime.entity.ESMount.class,
            com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.class,
            com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary.class,
            com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.class,
            com.lowdragmc.entitystudio.core.effects.ExecutionContext.class,
            com.lowdragmc.entitystudio.core.effects.ExecutionOutput.class,
            com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo.class,
            com.lowdragmc.entitystudio.core.effects.EffectQuery.class,
            com.lowdragmc.entitystudio.core.effects.ActiveEffectEvents.StackChange.class,
            com.lowdragmc.entitystudio.core.effects.EffectComponents.UIData.class,
            com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToSelfTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToSelfTask.Applied.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToTargetTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToTargetTask.Applied.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectRemovedTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectStackChangeTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectBlockedImmunityTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectBlockedImmunityTask.Blocked.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagRemovedTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeThresholdTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeThresholdTask.Change.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeRatioThresholdTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeRatioThresholdTask.RatioChange.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagCountChangedTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagCountChangedTask.Count.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagQueryTask.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsync.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayEvent.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagAdded.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagRemoved.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagCountChanged.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagQuery.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitAttributeChanged.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitAttributeChanged.Changed.class,
            com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayEffectApplied.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.RepeatTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.RepeatTask.Action.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitVelocityChangeTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitMovementModeChangeTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitMovementModeChangeTask.ModeChange.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.StartAbilityStateTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.SpawnActorTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.SpawnActorTask.Spawned.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.VisualizeTargetingTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.PlayAnimAndWaitTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask.Received.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityActivateTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityActivateTask.Activated.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityCommitTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityCommitTask.Committed.class,
            com.lowdragmc.entitystudio.runtime.ability.GameplayAbilityActorInfo.class,
            com.lowdragmc.entitystudio.runtime.ability.GameplayAbilityActivationInfo.class,
            com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary.AbilityFromSpecHandle.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitOverlapTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitOverlapTask.Overlapped.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.PerformTargetingTask.class,
            com.lowdragmc.entitystudio.runtime.targeting.TargetingResults.class,
            com.lowdragmc.entitystudio.runtime.targeting.PerformTargetingAction.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitCancelTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitNetSyncTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputPressTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputPressTask.Pressed.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputReleaseTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputReleaseTask.Released.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask.TargetData.class,
            com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask.class,
            com.lowdragmc.entitystudio.runtime.animation.PlayMontageTask.class,
            com.lowdragmc.entitystudio.runtime.animation.PlayMontageTask.MontageEvent.class,
            com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.FollowPoseComponent.class,
            com.lowdragmc.entitystudio.core.ability.GameplayEventData.class,
            com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters.class,
            com.lowdragmc.entitystudio.runtime.cue.GameplayCueLibrary.class,
            com.lowdragmc.entitystudio.runtime.combat.CombatLibrary.class,
            com.lowdragmc.entitystudio.runtime.combat.DamageEvents.Incoming.class,
            com.lowdragmc.entitystudio.runtime.combat.BossBarComponent.class,
            com.lowdragmc.entitystudio.runtime.combat.LockOnComponent.class,
            com.lowdragmc.entitystudio.runtime.combat.DamageNumbersComponent.class,
            com.lowdragmc.entitystudio.runtime.combat.DamageNumbers.class,
            com.lowdragmc.entitystudio.runtime.entity.ActorLibrary.class,
            // Minecraft's items in use, for a body's animation (doc 67)
            com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary.class,
            // who rides what (doc 80 §11.5)
            com.lowdragmc.entitystudio.runtime.entity.RidingLibrary.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.Teams.class,
            com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent.class,
            com.lowdragmc.entitystudio.runtime.camera.CameraComponent.class,
            com.lowdragmc.entitystudio.runtime.light.LightComponent.class,
            com.lowdragmc.entitystudio.runtime.audio.AudioComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase.class,
            com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent.class,
            com.lowdragmc.entitystudio.runtime.prefab.BlobShadowComponent.class,
            com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.class,
            com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent.class,
            com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent.class,
            com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent.class,
            // movement bases (doc 58)
            com.lowdragmc.entitystudio.core.movement.MovementBase.class,
            com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary.class,
            com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary.BaseTransform.class,
            com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary.BaseVelocity.class,
            com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary.BasedLocation.class,
            com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary.BasedDirection.class,
            com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary.BasedRotation.class,
            com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary.class,
            com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
            com.lowdragmc.entitystudio.runtime.script.MathLibrary.class,
            com.lowdragmc.entitystudio.runtime.script.ColorLibrary.class,
            com.lowdragmc.entitystudio.runtime.script.ColorLibrary.ColorChannels.class,
            com.lowdragmc.entitystudio.runtime.script.ColorLibrary.HsvChannels.class,
            com.lowdragmc.entitystudio.runtime.script.ColorLibrary.ColorFromString.class,
            // AI and navigation (doc 50 §5.11)
            com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent.class,
            com.lowdragmc.entitystudio.runtime.ai.AIHelperLibrary.class,
            com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask.class,
            com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask.MoveResult.class,
            // sequences played from a script (doc 69 §17)
            com.lowdragmc.entitystudio.runtime.sequence.Sequences.class,
            com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback.class,
            com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer.class,
            com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask.class,
            com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask.SequenceNotice.class,
            com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask.EventData.class,
            com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent.class,
            com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary.ProjectedPoint.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary.RandomPoint.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary.RaycastHit.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary.PathLength.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary.PathCost.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavigationPath.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavInvokerComponent.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavModifierComponent.class,
            com.lowdragmc.entitystudio.runtime.navigation.NavLinkComponent.class,
            // perception (doc 50 §6)
            com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.ActorPerception.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent.PerceivedLocation.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.SenseEvent.class,
            com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSense.class,
            // state trees (doc 52)
            com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent.class,
            com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun.class,
            com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun.TaskRun.class,
            // scenes put into a world (doc 65 §10.26)
            com.lowdragmc.entitystudio.runtime.scene.PlaceSceneTask.class,
            com.lowdragmc.entitystudio.runtime.scene.PlaceSceneTask.Placed.class,
            com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary.class,
            com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary.FoundPlacement.class,
            com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary.PlacementInfo.class,
            com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary.AnchorPoint.class,
            com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary.FoundAnchor.class,
            Fixture.class,
            Parcel.class);

    /**
     * Every table is found, nothing in it was refused a pin, and everything in it says what it does — the doc
     * is the node's description, and a member without one is a node with nothing to say.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourTablesLoadWholeAndDocumented(GameTestHelper helper) {
        List<Class<?>> listed = new ArrayList<>();
        for (ScriptMembers.ClassMembers members : ScriptMembers.all()) {
            listed.add(members.owner());
            // the list below is kept by hand, so a class annotated since is caught here rather than left unchecked
            String name = members.owner().getName();
            if (name.startsWith("com.lowdragmc.entitystudio.")
                    && !name.contains(".test.")
                    && !name.contains(".uitest.")) {
                assertTrue(
                        helper,
                        name + " has a table and is in OURS, where the checks below reach it",
                        OURS.contains(members.owner()));
            }
        }
        assertTrue(
                helper,
                "no class of ours was annotated and built without its table",
                !WarnOnce.saidAny("script-table-missing:com.lowdragmc.entitystudio."));
        for (Class<?> owner : OURS) {
            assertTrue(helper, owner.getSimpleName() + " is among the tables the menu lists", listed.contains(owner));
            ScriptMembers.ClassMembers members = ScriptMembers.of(owner);
            assertTrue(helper, owner.getSimpleName() + " has members", !members.isEmpty());
            List<Member> all = new ArrayList<>(members.functions());
            all.addAll(members.properties());
            for (com.lowdragmc.entitystudio.runtime.script.member.MemberDelegate delegate : members.delegates()) {
                assertTrue(
                        helper,
                        owner.getSimpleName() + "#" + delegate.name() + " says when it fires",
                        !delegate.doc().isBlank());
            }
            for (Member member : all) {
                assertTrue(
                        helper,
                        member.ref() + " says what it does",
                        !member.doc().isBlank());
                if (member instanceof MemberFunction function && owner != Fixture.class) {
                    for (MemberFunction.MemberParam param : function.params()) {
                        // the run handed over has no pin, and nothing to say to an author
                        assertTrue(
                                helper,
                                member.ref() + "'s " + param.name() + " says what it is",
                                param.runContext() || !param.doc().isBlank());
                    }
                }
            }
        }
        // what is only checked when a node would be placed — a task's delegates, a hidden parameter's rule — asked of
        // every function of every table now, rather than whenever a menu happens to be built
        for (ScriptMembers.ClassMembers members : ScriptMembers.all()) {
            members.functions().forEach(ScriptMembers::problemOf);
        }
        assertEq(helper, "no member of any table was refused a pin", List.of(), ScriptMembers.rejected());
        helper.succeed();
    }

    /**
     * The keys a member's node asks for are the keys the build lists, with the English it would fall back to. Two
     * halves write them — the processor lists each class's keys and English beside its table, and the build merges
     * that into en_us; {@code MemberDocs} asks for them at run time — and a translation is made against the first and
     * read through the second. A key named one way on each side would be translated and never shown.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKeysAMemberAsksForAreTheOnesTheBuildListed(GameTestHelper helper) {
        net.minecraft.locale.Language english = net.minecraft.locale.Language.getInstance();
        List<String> wrong = new ArrayList<>();
        java.util.function.BiConsumer<String, String> expect = (key, text) -> {
            if (!english.has(key) || !english.getOrDefault(key).equals(text)) {
                wrong.add(key + (english.has(key) ? " reads '" + english.getOrDefault(key) + "'" : " is missing"));
            }
        };
        for (Class<?> owner : OURS) {
            if (owner.getName().contains(".test.")) {
                continue; // a fixture's manifest is dev-only, and not in the English
            }
            ScriptMembers.ClassMembers members = ScriptMembers.of(owner);
            expect.accept(MemberDocs.key(owner), MemberDocs.words(owner.getSimpleName()));
            List<Member> all = new ArrayList<>(members.functions());
            all.addAll(members.properties());
            if (members.struct() != null) {
                all.add(members.struct());
            }
            for (Member member : all) {
                if (!(member instanceof MemberStruct)) {
                    expect.accept(MemberDocs.key(member), member.displayName());
                }
                if (!member.doc().isEmpty()) {
                    expect.accept(MemberDocs.key(member) + ".desc", member.doc());
                }
                if (member instanceof MemberFunction function) {
                    for (MemberFunction.MemberParam param : function.params()) {
                        if (param.runContext()) {
                            continue;
                        }
                        if (param.label().isEmpty()) {
                            expect.accept(MemberDocs.pinKey(param.name()), MemberDocs.words(param.name()));
                        } else {
                            expect.accept(MemberDocs.paramKey(function, param.name()) + ".name", param.label());
                        }
                        if (!param.doc().isEmpty()) {
                            expect.accept(MemberDocs.paramKey(function, param.name()), param.doc());
                        }
                    }
                    if (function.result() != null && !function.result().doc().isEmpty()) {
                        expect.accept(
                                MemberDocs.resultKey(function),
                                function.result().doc());
                    }
                    if (function.result() != null && !function.result().label().isEmpty()) {
                        expect.accept(
                                MemberDocs.resultKey(function) + ".name",
                                function.result().label());
                    }
                }
            }
        }
        assertEq(
                helper,
                "every key a member node asks for is listed, with its fallback",
                List.of(),
                wrong.subList(0, Math.min(10, wrong.size())));
        helper.succeed();
    }

    /**
     * Every annotated member made it into its table. The processor is the only thing that writes a table, and a
     * class compiled without it would keep its annotations and lose every member to scripts — silently, but for
     * the runtime's warning. Read against the annotations themselves, which are kept at run time for this.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnnotatedMemberIsInItsTable(GameTestHelper helper) {
        for (Class<?> owner : OURS) {
            ScriptMembers.ClassMembers members = ScriptMembers.of(owner);
            for (Method method : owner.getDeclaredMethods()) {
                ScriptCallable callable = method.getAnnotation(ScriptCallable.class);
                if (callable != null) {
                    String name = callable.name().isEmpty() ? method.getName() : callable.name();
                    assertTrue(
                            helper,
                            owner.getSimpleName() + "." + method.getName() + " is in the table as " + name,
                            members.function(name) != null);
                }
            }
            for (Field field : owner.getDeclaredFields()) {
                ScriptProperty property = field.getAnnotation(ScriptProperty.class);
                if (property != null) {
                    String name = property.name().isEmpty() ? field.getName() : property.name();
                    assertTrue(
                            helper,
                            owner.getSimpleName() + "." + field.getName() + " is in the table as " + name,
                            members.property(name) != null);
                }
            }
            for (Method method : owner.getDeclaredMethods()) {
                ScriptProperty property = method.getAnnotation(ScriptProperty.class);
                if (property != null) {
                    String name = property.name().isEmpty() ? method.getName() : property.name();
                    assertTrue(
                            helper,
                            owner.getSimpleName() + "." + method.getName() + "() is in the table as " + name,
                            members.property(name) != null);
                }
            }
            if (owner.isAnnotationPresent(ScriptStruct.class)) {
                assertTrue(helper, owner.getSimpleName() + " is taken apart by a Break", members.struct() != null);
                assertTrue(
                        helper,
                        "whose description is the struct's own",
                        !members.struct().doc().isBlank());
            }
        }
        helper.succeed();
    }

    // ---- the pins ----

    static List<String> inputs(NodeModel node) {
        List<String> ids = new ArrayList<>();
        for (PortModel port : node.getInputsByDisplayOrder()) {
            ids.add(port.getPortId());
        }
        return ids;
    }

    private static List<String> outputs(NodeModel node) {
        List<String> ids = new ArrayList<>();
        for (PortModel port : node.getOutputsByDisplayOrder()) {
            ids.add(port.getPortId());
        }
        return ids;
    }

    /**
     * A node's pins are its member's signature, and its title the member's name: execution pins unless it is
     * pure; a target unless it is static, or its class takes its target from the run (a tree's timers); a body's
     * target is the entity it is picked by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNodesPinsAreItsMembersSignature(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel size = GraphAuthoring.addFunction(model, WorldUIComponent.class, "setDrawSize", new Vector2f());
        assertEq(
                helper,
                "Set Draw Size: exec in, target, its two parameters",
                List.of("trigger", ScriptTargets.PORT, "width", "height"),
                inputs(size));
        assertEq(helper, "and exec out", List.of("next"), outputs(size));
        assertEq(
                helper,
                "titled with the name in words",
                "Set Draw Size",
                size.getTitle().getString());
        // labelled as a custom node's are, not by their ids
        var trigger = size.getInputsById().get("trigger").getDisplayName();
        var next = size.getOutputsById().get("next").getDisplayName();
        assertTrue(
                helper,
                "the exec pins under kg.pin.<id>, got " + trigger + " and " + next,
                trigger.getContents() instanceof TranslatableContents in
                        && "kg.pin.trigger".equals(in.getKey())
                        && next.getContents() instanceof TranslatableContents out
                        && "kg.pin.next".equals(out.getKey()));

        NodeModel enabled =
                GraphAuthoring.addFunction(model, ColliderComponent.class, "isCollisionEnabled", new Vector2f());
        assertEq(helper, "a pure function has no execution pins", List.of(ScriptTargets.PORT), inputs(enabled));
        assertEq(helper, "only its result", List.of(MemberNodes.RESULT), outputs(enabled));

        NodeModel sum = GraphAuthoring.addFunction(model, Fixture.class, "sum", new Vector2f());
        assertEq(helper, "a static function has no target", List.of("a", "b"), inputs(sum));

        NodeModel active = GraphAuthoring.addFunction(model, ESTimers.class, "isTimerActive", new Vector2f());
        assertEq(
                helper,
                "a tree's timers come from the run, so there is no target pin",
                List.of("handle"),
                inputs(active));

        NodeModel body = GraphAuthoring.addFunction(model, Body.class, "setActorEnableCollision", new Vector2f());
        assertEq(
                helper,
                "a body is aimed at by its entity",
                KGTypeHandles.ENTITY,
                body.getInputsById().get(ScriptTargets.PORT).getDataTypeHandle());

        NodeModel twoSided = GraphAuthoring.addSetter(model, WorldUIComponent.class, "twoSided", new Vector2f());
        assertEq(
                helper,
                "a Set takes the value",
                List.of("trigger", ScriptTargets.PORT, MemberNodes.VALUE),
                inputs(twoSided));
        // not the input's id again: LDLib2's paste finds a wire's ends by id alone, inputs first
        assertEq(
                helper,
                "and hands back what the property holds after, on a pin of its own",
                List.of("next", MemberNodes.OUTPUT),
                outputs(twoSided));
        assertEq(
                helper,
                "titled Set and the property",
                "Set Two Sided",
                twoSided.getTitle().getString());
        boolean refused = false;
        try {
            GraphAuthoring.addSetter(model, Fixture.class, "fixed", new Vector2f());
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        assertTrue(helper, "a read-only property has no Set", refused);
        helper.succeed();
    }

    /**
     * A pin starts where its member says — {@code @ScriptPin(defaultValue)}, Unreal's C++ default argument — read
     * as its type and carried as its pin carries it; an enum given nothing starts on its first entry, as Unreal's
     * enum pins do.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPinStartsWhereItsMemberSays(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel startsAt = GraphAuthoring.addFunction(model, Fixture.class, "startsAt", new Vector2f());
        assertEq(helper, "a vector, from its text", new Vector3f(1f, 2f, 3f), constant(startsAt, "scale"));
        assertEq(
                helper,
                "a colour, from its hex, as the colour its pin carries",
                new com.lowdragmc.lowdraglib2.math.HDRColor(1f, 0f, 0f, 1f, 1f),
                constant(startsAt, "tint"));
        assertEq(helper, "an enum given nothing, on its first entry", ScriptSide.BOTH, constant(startsAt, "side"));
        NodeModel rate = GraphAuthoring.addFunction(model, FxHandle.class, "setFXPlayRate", new Vector2f());
        assertEq(
                helper,
                "Set FX Play Rate starts at 1, as Niagara's time dilation does — 0 would freeze the FX",
                1f,
                constant(rate, "rate"));
        NodeModel geometry =
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "setGeometryMode", new Vector2f());
        assertEq(
                helper,
                "Set Geometry Mode starts on a plane, Unreal's first entry",
                "plane",
                constant(geometry, "mode"));
        helper.succeed();
    }

    static Object constant(NodeModel node, String port) {
        var constant = node.getInputConstantsById().get(port);
        return constant == null ? null : constant.getValue();
    }

    // ---- structs ----

    /**
     * A struct is made by its Make — a pin per component, its {@code @ScriptPin} default where it has one — and taken
     * apart by one Break: the value in, every property out, a method's worked-out value too; a Break given nothing
     * hands out every property's zero. Its properties are read there, not through a Get each: the menu offers the
     * Break and the Make, as Unreal's does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStructIsMadeAndTakenApart(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel make = GraphAuthoring.addFunction(model, Parcel.class, "makeParcel", new Vector2f());
        assertEq(helper, "Make: a pin per component, in order", List.of("name", "count", "scale"), inputs(make));
        assertEq(helper, "Scale starts where its component says", 2f, constant(make, "scale"));
        assertEq(helper, "titled as Unreal's is", "Make Parcel", make.getTitle().getString());
        NodeModel split = GraphAuthoring.addBreak(model, Parcel.class, new Vector2f());
        assertEq(helper, "Break: the value in", List.of(MemberNodes.STRUCT), inputs(split));
        assertEq(
                helper,
                "every property out, the worked-out one too",
                List.of("name", "count", "scale", "twiceCount"),
                outputs(split));
        assertEq(
                helper,
                "titled as Unreal's is",
                "Break Parcel",
                split.getTitle().getString());

        List<Member> offered = new ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(offered::addAll);
        MemberStruct struct = ScriptMembers.of(Parcel.class).struct();
        assertTrue(helper, "the menu offers the Break", offered.contains(struct));
        assertTrue(
                helper,
                "and the Make",
                offered.contains(ScriptMembers.of(Parcel.class).function("makeParcel")));
        assertTrue(
                helper,
                "not a Get per property",
                offered.stream()
                        .noneMatch(member -> member instanceof MemberProperty && member.owner() == Parcel.class));

        CompoundTag script = script(chain -> {
            NodeModel made = chain.pure(Parcel.class, "makeParcel");
            GraphAuthoring.setInputConstant(made, "name", "box");
            GraphAuthoring.setInputConstant(made, "count", 3);
            NodeModel apart = GraphAuthoring.addBreak(chain.model, Parcel.class, new Vector2f(chain.x, 400));
            GraphAuthoring.wire(chain.model, made, MemberNodes.RESULT, apart, MemberNodes.STRUCT);
            chain.keep("name", apart, "name");
            chain.keep("count", apart, "count");
            chain.keep("scale", apart, "scale");
            chain.keep("twice", apart, "twiceCount");
            NodeModel nothing = GraphAuthoring.addBreak(chain.model, Parcel.class, new Vector2f(chain.x, 600));
            chain.keep("nothingName", nothing, "name");
            chain.keep("nothingCount", nothing, "count");
        });
        Run run = run(helper, script);
        assertEq(helper, "the name went in and came out", "box", run.read("name"));
        assertEq(helper, "the count too", 3, run.read("count"));
        assertEq(helper, "the scale nobody gave is the component's default", 2f, run.read("scale"));
        assertEq(helper, "and the worked-out value is worked out", 6, run.read("twice"));
        assertEq(helper, "a Break given nothing hands out a zero, not nothing", "", run.read("nothingName"));
        assertEq(helper, "for a number too", 0, run.read("nothingCount"));
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * A result split into its struct's properties — Unreal's out parameters, {@code @ScriptPin(split = true)}: no
     * Return Value, a pin per property, a worked-out one too, from a pure node and from one with a way on alike — and
     * the called one's pins read again after the call hand over what that call returned, not a second call.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSplitResultIsHandedOverTakenApart(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel pure = GraphAuthoring.addFunction(model, Fixture.class, "splitParcel", new Vector2f());
        assertEq(
                helper,
                "a pin per property and no Return Value",
                List.of("name", "count", "scale", "twiceCount"),
                outputs(pure));
        NodeModel called = GraphAuthoring.addFunction(model, Fixture.class, "packParcel", new Vector2f());
        assertEq(
                helper,
                "after the way on, for one with a way on",
                List.of(MemberNodes.NEXT, "name", "count", "scale", "twiceCount"),
                outputs(called));

        CompoundTag script = script(chain -> {
            // the pure one fed by a property written twice between its reads: worked out again for each step
            NodeModel made = chain.pure(Fixture.class, "splitParcel");
            NodeModel counter =
                    GraphAuthoring.addGetter(chain.model, Fixture.class, "counter", new Vector2f(chain.x, 400));
            GraphAuthoring.wire(chain.model, counter, MemberNodes.VALUE, made, "howMany");
            NodeModel four = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "counter", chain.next()));
            GraphAuthoring.setInputConstant(four, MemberNodes.VALUE, 4);
            chain.keep("pureName", made, "name");
            chain.keep("pureTwice", made, "twiceCount");
            NodeModel seven = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "counter", chain.next()));
            GraphAuthoring.setInputConstant(seven, MemberNodes.VALUE, 7);
            chain.keep("pureCountAgain", made, "count");

            NodeModel packed = chain.call("packParcel");
            GraphAuthoring.setInputConstant(packed, "howMany", 5);
            chain.keep("packedName", packed, "name");
            // and again after a tick's wait: that run is over, so its pins are read off what the call handed back
            // — not served from the run that called it, and not by calling it again
            NodeModel wait = chain.then(GraphAuthoring.addFunction(
                    chain.model,
                    com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary.class,
                    "delayUntilNextTick",
                    chain.next()));
            NodeModel later = GraphAuthoring.addNode(chain.model, SetVarNode.class, chain.next());
            GraphAuthoring.setOption(later, "varName", "packedCountLater");
            GraphAuthoring.wire(chain.model, packed, "count", later, "value");
            GraphAuthoring.wire(chain.model, wait, MemberNodes.COMPLETED, later, "trigger");
            chain.last = later;
            chain.keep("packedScaleLater", packed, "scale");

            NodeModel nothing = chain.call("noParcel");
            chain.keep("nothingCount", nothing, "count");
            chain.keep("nothingTwice", nothing, "twiceCount");
        });
        Run run = run(helper, script);
        assertEq(helper, "the pure one's properties come out", "split", run.read("pureName"));
        assertEq(helper, "its worked-out one too, off what went in", 8, run.read("pureTwice"));
        assertEq(helper, "and worked out again once what goes in changed", 7, run.read("pureCountAgain"));
        assertEq(helper, "the called one's, read after it ran", "packed", run.read("packedName"));
        assertEq(helper, "and a tick later, off what it handed back", 5, run.read("packedCountLater"));
        assertEq(helper, "every one", 3f, run.read("packedScaleLater"));
        assertEq(helper, "and reading them did not call it again", 1, run.own().calls);
        assertEq(helper, "a struct handed back as nothing gives each property its zero", 0, run.read("nothingCount"));
        assertEq(helper, "the worked-out one too", 0, run.read("nothingTwice"));
        assertTrue(helper, "the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * A hit is made by Make Hit Result — Unreal's {@code MakeHitResult}, the struct's own Make in place of its
     * constructor — and its Break shows the volume met, Unreal's Hit Component. What was met says the rest: a body's
     * object type is its profile's, a volume's its own, a block's the world's, with its face off the impact normal.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitIsMadeAndTakenApart(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel make = GraphAuthoring.addFunction(model, HitResult.class, "makeHitResult", new Vector2f());
        assertEq(
                helper,
                "titled as Unreal's is",
                "Make Hit Result",
                make.getTitle().getString());
        assertEq(
                helper,
                "Unreal's pins, in its order, and the block and the rigid body ours has",
                List.of(
                        "blocking",
                        "startPenetrating",
                        "time",
                        "distance",
                        "location",
                        "impactPoint",
                        "normal",
                        "impactNormal",
                        "actor",
                        "component",
                        "blockPos",
                        "traceStart",
                        "traceEnd",
                        "physicsBody"),
                inputs(make));
        assertEq(
                helper,
                "its normals start up, as Unreal's start along its up",
                new Vector3f(0f, 1f, 0f),
                constant(make, "impactNormal"));
        NodeModel split = GraphAuthoring.addBreak(model, HitResult.class, new Vector2f());
        assertTrue(
                helper,
                "the Break shows the volume met: " + outputs(split),
                outputs(split).contains("component"));
        List<Member> offered = new ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(offered::addAll);
        assertTrue(
                helper,
                "the menu offers the Make",
                offered.contains(ScriptMembers.of(HitResult.class).function("makeHitResult")));

        CompoundTag script = script(chain -> {
            NodeModel self = chain.pure(ScriptContext.class, "getHostEntity");
            NodeModel made = chain.pure(HitResult.class, "makeHitResult");
            GraphAuthoring.setInputConstant(made, "blocking", true);
            GraphAuthoring.setInputConstant(made, "time", 0.25f);
            GraphAuthoring.setInputConstant(made, "location", new Vector3d(1, 2, 3));
            GraphAuthoring.wire(chain.model, self, MemberNodes.RESULT, made, "actor");
            NodeModel apart = GraphAuthoring.addBreak(chain.model, HitResult.class, new Vector2f(chain.x, 400));
            GraphAuthoring.wire(chain.model, made, MemberNodes.RESULT, apart, MemberNodes.STRUCT);
            chain.keep("actor", apart, "actor");
            chain.keep("type", apart, "objectType");
            chain.keep("isBody", apart, "isBody");
            chain.keep("blocking", apart, "blocking");
            chain.keep("time", apart, "time");
            chain.keep("location", apart, "location");
            chain.keep("normal", apart, "impactNormal");
            chain.keep("component", apart, "component");
        });
        Run run = run(helper, script);
        assertTrue(
                helper,
                "the body it was given is the one met",
                run.read("actor") != null && run.read("actor") == run.root().hostEntity());
        assertEq(
                helper,
                "a body's object type is its profile's",
                Body.profileOf(run.root().hostEntity()).objectType(),
                run.read("type"));
        assertEq(helper, "met as its own box", true, run.read("isBody"));
        assertEq(helper, "what was given went in and came out", true, run.read("blocking"));
        assertEq(helper, "the time too", 0.25f, run.read("time"));
        assertEq(helper, "and the place", new Vector3d(1, 2, 3), run.read("location"));
        assertEq(helper, "the normal nobody gave is up", new Vector3f(0f, 1f, 0f), run.read("normal"));
        assertTrue(helper, "and no volume was met", run.read("component") == null);
        assertTrue(helper, "the script never gave up", !run.runner().hasFailed());

        // the same Make from Java: a block, and a volume
        Vector3f zero = new Vector3f();
        Vector3d origin = new Vector3d();
        HitResult block = HitResult.make(
                true,
                false,
                1f,
                0f,
                origin,
                origin,
                new Vector3f(0f, 1f, 0f),
                new Vector3f(-1f, 0f, 0f),
                null,
                null,
                new BlockPos(4, 5, 6),
                origin,
                origin,
                null);
        assertEq(helper, "a block's object type is the world's", CollisionChannels.WORLD_ID, block.objectType());
        assertEq(helper, "and its face is the one the impact normal leaves by", Direction.WEST, block.face());
        assertTrue(helper, "a block, not a body", block.isBlock() && !block.isBody());
        ColliderComponent blade = ColliderComponent.attackVolume(EsShape.sphere(1f));
        HitResult volume = HitResult.make(
                true, false, 1f, 0f, origin, origin, zero, zero, null, blade, null, origin, origin, null);
        assertEq(helper, "a volume's object type is its own", CollisionChannels.ATTACK_ID, volume.objectType());
        assertTrue(helper, "and no face", volume.face() == null);
        // a volume given without an actor was met on its body, as a query's hit on one is — Unreal's handle takes the
        // component's owner (FActorInstanceHandle's constructor); without it, target data from the hit affects nobody
        Pig victim = pig(helper, new BlockPos(3, 2, 1));
        ColliderComponent hurt = ColliderGameTest.mounted(helper, victim, collider -> {});
        HitResult onItsBody =
                HitResult.make(true, false, 1f, 0f, origin, origin, zero, zero, null, hurt, null, origin, origin, null);
        assertTrue(
                helper, "a volume on a body was met on that body: " + onItsBody.entity(), onItsBody.entity() == victim);
        assertEq(helper, "as the volume's kind of thing", hurt.objectType(), onItsBody.objectType());
        assertTrue(helper, "a part of the body, not the body's own box", !onItsBody.isBody());
        helper.succeed();
    }

    /**
     * A pure node is worked out again for each node on the flow that reads it, and once for everything one of them
     * reads — Unreal inlines an impure node's pure inputs in front of it, each once
     * ({@code FKismetCompilerContext::CompileFunction}). So a value read after something changed it is the new one:
     * Begin Play → keep {@code first} ← Next Count → keep {@code second} ← the same Next Count → keep {@code pair} ←
     * Sum(Next Count, the same Next Count).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPureNodeIsWorkedOutForEachNodeThatReadsIt(GameTestHelper helper) {
        Fixture.counted = 0;
        CompoundTag script = script(chain -> {
            NodeModel count = chain.pure(Fixture.class, "nextCount");
            chain.keep("first", count, MemberNodes.RESULT);
            chain.keep("second", count, MemberNodes.RESULT);
            NodeModel sum = chain.pure(Fixture.class, "sum");
            GraphAuthoring.wire(chain.model, count, MemberNodes.RESULT, sum, "a");
            GraphAuthoring.wire(chain.model, count, MemberNodes.RESULT, sum, "b");
            chain.keep("pair", sum, MemberNodes.RESULT);
        });
        Run run = run(helper, script);
        assertEq(helper, "the first read works it out", 1, run.read("first"));
        assertEq(helper, "the second, on another node, works it out again", 2, run.read("second"));
        assertEq(helper, "and a node reading it twice has it worked out once for both", 6, run.read("pair"));
        helper.succeed();
    }

    /**
     * A class whose rule says only one kind of graph has its target is offered in that kind alone — Unreal's menu
     * offers a Blueprint's own functions to that class's Blueprints — and its static functions everywhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMemberIsOfferedWhereItHasATarget(GameTestHelper helper) {
        MemberTargets.register(
                AbilityOnly.class,
                MemberTargets.onlyIn(EsAbilityGraph.class, MemberTargets.fromRun(context -> new AbilityOnly(), false)));
        MemberFunction own = ScriptMembers.of(AbilityOnly.class).function("abilityValue");
        MemberFunction everywhere = ScriptMembers.of(AbilityOnly.class).function("everywhereValue");
        List<Member> inScript = new ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(inScript::addAll);
        List<Member> inAbility = new ArrayList<>();
        ScriptMembers.byCategory(EsAbilityGraph.class).values().forEach(inAbility::addAll);
        assertTrue(helper, "a character script is not offered it", !inScript.contains(own));
        assertTrue(helper, "an ability is", inAbility.contains(own));
        assertTrue(
                helper,
                "a static function is offered in both",
                inScript.contains(everywhere) && inAbility.contains(everywhere));
        helper.succeed();
    }

    /**
     * A {@code ScriptContext} parameter is the run itself — Unreal's {@code WorldContext}: never a pin, filled in
     * with the run the call is made in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunIsHandedOverRatherThanWired(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel placed = GraphAuthoring.addFunction(model, Fixture.class, "whereAmI", new Vector2f());
        assertEq(helper, "the run has no pin; the suffix does", List.of("suffix"), inputs(placed));
        CompoundTag script = script(chain -> {
            NodeModel where = chain.pure(Fixture.class, "whereAmI");
            GraphAuthoring.setInputConstant(where, "suffix", "!");
            chain.keep("where", where, MemberNodes.RESULT);
        });
        Run run = run(helper, script);
        assertEq(
                helper, "the call was handed the run it was made in", run.root().name() + "!", run.read("where"));
        helper.succeed();
    }

    /**
     * A collection's elements cross as their own pins carry them — Unreal's array pin is typed by its element: a
     * list of tags goes onto a wire as their names and a list of names is taken as tags, a set is made where a set is
     * taken, and an element that cannot be read is null in its place. One that already holds the right kind goes in
     * as it is, not made again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    @SuppressWarnings("unchecked")
    public static void aCollectionsElementsCrossAsTheirPinsCarryThem(GameTestHelper helper) {
        GameplayTag a = GameplayTag.of("test.members.a");
        GameplayTag b = GameplayTag.of("test.members.b");
        ScriptMembers.ClassMembers fixture = ScriptMembers.of(Fixture.class);
        PinType names = fixture.function("tagNames").params().getFirst().pin();
        assertEq(helper, "names wired in are taken as tags", List.of(a, b), names.java(List.of(a.name(), b.name())));
        List<GameplayTag> tags = List.of(a, b);
        assertTrue(helper, "tags already are: the list itself, not a copy", names.java(tags) == tags);
        assertEq(
                helper,
                "a result's tags go onto a wire as their names",
                List.of(a.name(), b.name()),
                fixture.function("twoTags").result().pin().pin(tags));
        PinType distinct = fixture.function("distinctTags").params().getFirst().pin();
        Object set = distinct.java(List.of(a.name(), b.name(), a.name()));
        assertTrue(
                helper,
                "a set is made where a set is taken: " + set,
                set instanceof Set<?> made && made.equals(Set.of(a, b)));
        PinType objects = fixture.function("objectCount").params().getFirst().pin();
        ESObject object = new ESObject("some");
        List<Object> read = (List<Object>) objects.java(Arrays.asList(object, "not one", null));
        assertEq(helper, "one that cannot be read is null in its place", Arrays.asList(object, null, null), read);

        CompoundTag script = script(chain -> {
            NodeModel two = chain.pure(Fixture.class, "twoTags");
            NodeModel joined = chain.pure(Fixture.class, "tagNames");
            GraphAuthoring.wire(chain.model, two, MemberNodes.RESULT, joined, "tags");
            chain.keep("joined", joined, MemberNodes.RESULT);
            chain.keep("list", two, MemberNodes.RESULT);
        });
        Run run = run(helper, script);
        assertEq(
                helper,
                "a list of tags crossed a wire and was read as tags again",
                "test.members.a,test.members.b",
                run.read("joined"));
        assertEq(
                helper,
                "on the wire, their names — as a tag pin carries one",
                List.of(a.name(), b.name()),
                run.read("list"));
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    // ---- calls ----

    /** A call reaches the script's own component, carries its arguments, and hands back its result. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallRunsOnTheOwnComponentWithItsArguments(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel bump = chain.call("bump");
            chain.keep("count", bump, MemberNodes.RESULT);
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "hello");
            NodeModel twice = chain.pure(Fixture.class, "twice");
            GraphAuthoring.setInputConstant(twice, "x", 21f);
            chain.keep("twice", twice, MemberNodes.RESULT);
            NodeModel sum = chain.pure(Fixture.class, "sum");
            GraphAuthoring.setInputConstant(sum, "a", 2);
            GraphAuthoring.setInputConstant(sum, "b", 3);
            chain.keep("sum", sum, MemberNodes.RESULT);
            chain.keep("isOwner", chain.pure(Fixture.class, "isOwner"), MemberNodes.RESULT);
            chain.call("serverOnly");
            NodeModel tags = chain.pure(Fixture.class, "threeTags");
            NodeModel tagCount = chain.pure(Fixture.class, "tagCount");
            GraphAuthoring.wire(chain.model, tags, MemberNodes.RESULT, tagCount, "tags");
            chain.keep("tagCount", tagCount, MemberNodes.RESULT);
        });
        Run run = run(helper, script);
        assertEq(
                helper,
                "Bump ran once on the script's own fixture, and its authority-only call too",
                101,
                run.own().calls);
        assertEq(helper, "not on the arm's", 0, run.arm().calls);
        assertEq(helper, "its result reached the next node", 1, run.read("count"));
        assertEq(helper, "Say got its word", "hello", run.own().lastWord);
        assertEq(helper, "a pure call ran when its result was read", 42f, run.read("twice"));
        assertEq(helper, "a static one needs no target", 5, run.read("sum"));
        assertEq(helper, "an object parameter left unwired is the script's own", true, run.read("isOwner"));
        // a container once crossed a wire as its toString(), "[a, b, c]", and came back without its first and last
        assertEq(helper, "a tag container crosses a wire whole", 3, run.read("tagCount"));
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * A cloth member works end to end, through the script and back: a script sets the renderer's teleport distance
     * threshold and Reset After Teleport — the target left unwired, so the renderer on its own tree — reads both back
     * through their getters, and the renderer holds what it set, which is what its cloth is handed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClothMemberSetByAScriptReachesTheRenderer(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel threshold = chain.then(GraphAuthoring.addFunction(
                    chain.model,
                    com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class,
                    "setTeleportDistanceThreshold",
                    chain.next()));
            GraphAuthoring.setInputConstant(threshold, "threshold", 7f);
            NodeModel reset = chain.then(GraphAuthoring.addFunction(
                    chain.model,
                    com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class,
                    "setResetAfterTeleport",
                    chain.next()));
            GraphAuthoring.setInputConstant(reset, "reset", false);
            chain.keep(
                    "threshold",
                    chain.pure(
                            com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class,
                            "getTeleportDistanceThreshold"),
                    MemberNodes.RESULT);
            chain.keep(
                    "reset",
                    chain.pure(
                            com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class,
                            "getResetAfterTeleport"),
                    MemberNodes.RESULT);
        });
        Run run = run(
                helper,
                script,
                root -> root.addComponent(
                        new com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent()));
        var renderer =
                run.root().getComponent(com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class);
        assertEq(
                helper,
                "⭐ Set Teleport Distance Threshold reached the renderer",
                7f,
                renderer.teleportDistanceThreshold());
        assertEq(helper, "and Set Reset After Teleport", false, renderer.resetAfterTeleport());
        assertEq(helper, "⭐ read back by the script", 7f, run.read("threshold"));
        assertEq(helper, "both", false, run.read("reset"));
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * The target: an object wired in is searched at and below for the member's class; an {@code each} function
     * reaches every one of them; wired but empty drops the call and says so, rather than turning into "me"; and a
     * tree with none of the class says that too — in the sentences the hand-written nodes say it in
     * ({@code ScriptTargets}). A call not made answers its type's zero: false, an empty string and list, an enum's
     * first entry — Unreal's zeroed outputs.
     *
     * <p>The two keys asserted here are the format other tests assert the absence of ({@code FxNodesGameTest}'s server
     * run): a negative assertion on a key nobody says passes forever, so the format is held here, positively.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theTargetIsWhatIsWiredAndEachReachesAll(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            NodeModel arm = GraphAuthoring.addFunction(chain.model, ESObject.class, "findObject", new Vector2f(0, 300));
            GraphAuthoring.setInputConstant(arm, "path", "arm");
            NodeModel bumpArm = chain.call("bump");
            GraphAuthoring.wire(chain.model, arm, MemberNodes.RESULT, bumpArm, ScriptTargets.PORT);
            NodeModel add = chain.call("add");
            GraphAuthoring.setInputConstant(add, "amount", 10);
            NodeModel nowhere =
                    GraphAuthoring.addFunction(chain.model, ESObject.class, "findObject", new Vector2f(0, 500));
            GraphAuthoring.setInputConstant(nowhere, "path", "no_such_object");
            NodeModel bumpNowhere = chain.call("bump");
            GraphAuthoring.wire(chain.model, nowhere, MemberNodes.RESULT, bumpNowhere, ScriptTargets.PORT);
            NodeModel nobodyIsOwner = chain.pure(Fixture.class, "isOwner");
            GraphAuthoring.wire(chain.model, nowhere, MemberNodes.RESULT, nobodyIsOwner, "object");
            chain.keep("nobodyIsOwner", nobodyIsOwner, MemberNodes.RESULT);
            chain.keep("collider", chain.pure(ColliderComponent.class, "isCollisionEnabled"), MemberNodes.RESULT);
            chain.keep("profile", chain.pure(ColliderComponent.class, "getCollisionProfileName"), MemberNodes.RESULT);
            chain.keep("overlapping", chain.pure(ColliderComponent.class, "getOverlappingActors"), MemberNodes.RESULT);
            NodeModel response = chain.pure(ColliderComponent.class, "getCollisionResponseToChannel");
            GraphAuthoring.setInputConstant(response, "channel", "pawn");
            chain.keep("response", response, MemberNodes.RESULT);
        });
        Run run = run(helper, script);
        assertEq(
                helper,
                "Bump aimed at the arm reached the arm's fixture, then Add reached it too",
                11,
                run.arm().calls);
        assertEq(helper, "the root's got Add alone — each, at and below the owner", 10, run.own().calls);
        assertTrue(
                helper,
                "wired to nothing: dropped, and said",
                WarnOnce.said("target-null:Bump:" + run.root().name()));
        assertTrue(
                helper,
                "no collider anywhere: dropped, and said",
                WarnOnce.said("target-no-component:Is Collision Enabled:ColliderComponent:"
                        + run.root().name()));
        // Unreal fills self in only for a pin with no link; a wire that brought nothing brings nothing
        assertEq(
                helper,
                "a DefaultToSelf pin wired to nothing is not the script's own",
                false,
                run.read("nobodyIsOwner"));
        assertTrue(
                helper,
                "and that is said, as a target's is",
                WarnOnce.said("member-arg-null:" + ScriptMembers.ref(Fixture.class, "isOwner") + ":object:"
                        + run.root().name()));
        assertEq(helper, "the call not made answers false, not nothing", false, run.read("collider"));
        assertEq(helper, "an empty string", "", run.read("profile"));
        assertEq(helper, "an empty list", List.of(), run.read("overlapping"));
        assertEq(helper, "an enum's first entry", ChannelResponse.values()[0], run.read("response"));
        assertTrue(helper, "and the script went on", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * A plain value's target pin carries it the way its type's pins do — a tag as its name — and what arrives is
     * read as a parameter of the class would be; a member on a tag is reached through a tag pin's text.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlainTargetIsReadAsItsPinCarriesIt(GameTestHelper helper) {
        MemberTargets.Rule plain = MemberTargets.plain(false);
        MemberTargets.TargetCache cache = new MemberTargets.TargetCache();
        GameplayTag tag = GameplayTag.of("test.members.plain");
        assertEq(
                helper,
                "a tag's name on the wire is the tag",
                tag,
                plain.target(tag.name(), null, GameplayTag.class, cache));
        assertEq(helper, "the tag itself is itself", tag, plain.target(tag, null, GameplayTag.class, cache));
        assertEq(
                helper,
                "and unwired is nothing: a value has no own",
                null,
                plain.target(null, null, GameplayTag.class, cache));
        helper.succeed();
    }

    /** A member that throws drops that one call, says so, and the script goes on to the next node. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aThrowingMemberDropsOnlyThatCall(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            chain.call("explode");
            chain.call("bump");
        });
        Run run = run(helper, script);
        assertEq(helper, "the call after it ran", 1, run.own().calls);
        assertTrue(helper, "the script did not switch itself off", !run.runner().hasFailed());
        assertTrue(
                helper,
                "and the throw was said once",
                WarnOnce.said("member-threw:" + ScriptMembers.ref(Fixture.class, "explode")
                        + ":java.lang.IllegalStateException"));
        helper.succeed();
    }

    // ---- properties ----

    /**
     * A property is read and written through its accessors when it names them; a field written directly on a
     * component marks its state dirty after, as Unreal marks a replicated property it sets from Blueprint; a colour
     * kind rides as a 0..1 vector and lands packed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void propertiesGoThroughTheirAccessors(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel label = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "label", chain.next()));
            GraphAuthoring.setInputConstant(label, MemberNodes.VALUE, "named");
            chain.keep("setHandsBack", label, MemberNodes.OUTPUT);
            chain.keep(
                    "label",
                    GraphAuthoring.addGetter(chain.model, Fixture.class, "label", new Vector2f(0, 400)),
                    "value");
            NodeModel counter =
                    chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "counter", chain.next()));
            GraphAuthoring.setInputConstant(counter, "value", 9);
            NodeModel tint = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "tint", chain.next()));
            GraphAuthoring.setInputConstant(
                    tint, "value", new com.lowdragmc.lowdraglib2.math.HDRColor(0f, 1f, 0f, 0.5f, 1f));
            chain.keep(
                    "tint",
                    GraphAuthoring.addGetter(chain.model, Fixture.class, "tint", new Vector2f(0, 600)),
                    "value");
            chain.keep(
                    "fixed",
                    GraphAuthoring.addGetter(chain.model, Fixture.class, "fixed", new Vector2f(0, 800)),
                    "value");
        });
        Run run = run(helper, script);
        Fixture own = run.own();
        assertEq(helper, "Set Label went through the setter", 1, own.labelWrites);
        assertEq(helper, "and set it", "named", own.label());
        assertEq(helper, "the Set node handed back what the property holds after", "named", run.read("setHandsBack"));
        assertEq(helper, "Get Label read it through the getter", "named", run.read("label"));
        assertEq(helper, "Set Counter wrote the field", 9, own.counter);
        assertEq(helper, "the colour landed packed: half-transparent green", 0x8000FF00, own.tint);
        // back through the byte the int keeps: 0.5 alpha is 128, which reads as 128/255
        assertEq(
                helper,
                "and read back as a colour",
                new com.lowdragmc.lowdraglib2.math.HDRColor(0f, 1f, 0f, 128f / 255f, 1f),
                run.read("tint"));
        assertEq(helper, "a read-only property reads", 7, run.read("fixed"));
        helper.succeed();
    }

    /**
     * A field written straight in, on a component, leaves the component's state dirty for the next sync — what
     * Unreal's compiler inserts after a Blueprint sets a replicated property. A setter method marks its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDirectFieldWriteMarksTheStateDirty(GameTestHelper helper) {
        CompoundTag script = onEvent("write", chain -> {
            NodeModel counter =
                    chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "counter", chain.next()));
            GraphAuthoring.setInputConstant(counter, "value", 3);
        });
        Run run = run(helper, script);
        // a fresh component starts dirty — it has never been sent — so the flag is cleared before the write
        run.own().clearStateDirty();
        run.script().callCustomScriptEvent("write");
        assertEq(helper, "the field was written", 3, run.own().counter);
        assertTrue(
                helper,
                "and the component's state is dirty for the next sync",
                run.own().isStateDirty());
        MemberProperty label = ScriptMembers.of(Fixture.class).property("label");
        assertTrue(helper, "a property with a setter is not a direct write", label != null && !label.directWrite());
        helper.succeed();
    }

    // ---- saved graphs ----

    /**
     * What the serializer keeps one level down, under {@code _additional}: a graph's lists, a node's constants.
     * Read at the top, a helper finds nothing in a real save — which is how a retired-pin warning once passed its
     * test while never firing.
     */
    static CompoundTag saved(CompoundTag tag) {
        return tag.getCompound("_additional");
    }

    /** An option's saved key: the value of its own pin, which LDLib2 names with a prefix. */
    static String optionKey(String option) {
        return NodeOption.PORT_ID_PREFIX + option;
    }

    /** The saved member node naming {@code ref}. */
    static CompoundTag savedNode(CompoundTag graph, String ref) {
        ListTag nodes = saved(graph).getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodes.size(); i++) {
            CompoundTag member = saved(nodes.getCompound(i))
                    .getCompound("inputConstants")
                    .getCompound(optionKey(MemberNodes.MEMBER_OPTION));
            if (ref.equals(member.getString("value"))) {
                return nodes.getCompound(i);
            }
        }
        throw new IllegalStateException("no saved node names " + ref);
    }

    /** Points a saved member node at another member name, as a rename would leave it. */
    static void rename(CompoundTag graph, String from, String to) {
        saved(savedNode(graph, from))
                .getCompound("inputConstants")
                .getCompound(optionKey(MemberNodes.MEMBER_OPTION))
                .putString("value", to);
    }

    /**
     * A graph saved against a member's former name finds it by that name, and one saved against its class's former
     * name finds the class — Unreal's redirects, Unity's RenamedFrom — for a member or a class a mod renamed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedNodeFindsItsMemberByAFormerName(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "old");
            chain.call("bump");
        });
        rename(script, ScriptMembers.ref(Fixture.class, "say"), ScriptMembers.ref(Fixture.class, "speak"));
        rename(script, ScriptMembers.ref(Fixture.class, "bump"), Fixture.FORMER_NAME + "#bump");
        Run run = run(helper, script);
        assertEq(helper, "the node saved as Speak ran Say, with its word", "old", run.own().lastWord);
        assertEq(helper, "the node saved against the class's old name ran Bump", 1, run.own().calls);
        helper.succeed();
    }

    /**
     * A member that is gone keeps its node's pins and wires — drawn from what the node wrote down when it was
     * saved — and the node says so when it runs, rather than vanishing with everything wired to it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMissingMemberKeepsItsPinsAndSaysSo(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            NodeModel bump = chain.call("bump");
            chain.keep("count", bump, MemberNodes.RESULT);
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "after");
        });
        String gone = ScriptMembers.ref(Fixture.class, "vanished");
        rename(script, ScriptMembers.ref(Fixture.class, "bump"), gone);

        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script);
        NodeModel node = GraphAuthoring.require(loaded.graphModel, MemberNodes.CallFunction.class);
        assertEq(
                helper,
                "its pins are the ones it was saved with",
                List.of("trigger", ScriptTargets.PORT),
                inputs(node));
        assertEq(helper, "outputs too", List.of("next", MemberNodes.RESULT), outputs(node));
        assertTrue(
                helper,
                "the wire from its result survived",
                !node.getOutputsById()
                        .get(MemberNodes.RESULT)
                        .getConnectedWires()
                        .isEmpty());
        assertTrue(
                helper,
                "and its title says what is missing: " + node.getTitle().getString(),
                node.getTitle().getString().contains("vanished"));

        Run run = run(helper, script);
        assertTrue(helper, "running it said so", WarnOnce.said("member-missing:" + gone));
        assertEq(helper, "it did nothing", 0, run.own().calls);
        assertEq(helper, "and the script went on past it to Say", "after", run.own().lastWord);
        assertTrue(helper, "without switching itself off", !run.runner().hasFailed());
        helper.succeed();
    }

    /** A Get and a Break whose member is gone say so when they are read, as a function does when it runs. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMissingGetOrBreakSaysSoToo(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            chain.keep(
                    "label",
                    GraphAuthoring.addGetter(chain.model, Fixture.class, "label", new Vector2f(0, 300)),
                    MemberNodes.VALUE);
            NodeModel parts = GraphAuthoring.addBreak(chain.model, Parcel.class, new Vector2f(0, 500));
            chain.keep("parcelName", parts, "name");
        });
        String goneProperty = ScriptMembers.ref(Fixture.class, "vanishedLabel");
        rename(script, ScriptMembers.ref(Fixture.class, "label"), goneProperty);
        String goneStruct = ScriptMembers.ref(Fixture.class, MemberStruct.BREAK);
        rename(script, ScriptMembers.ref(Parcel.class, MemberStruct.BREAK), goneStruct);

        Run run = run(helper, script);
        assertTrue(helper, "the Get said so", WarnOnce.said("member-missing:" + goneProperty));
        assertTrue(helper, "and the Break", WarnOnce.said("member-missing:" + goneStruct));
        assertTrue(helper, "without switching the script off", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * An enum a saved graph names by a constant the enum no longer has reaches the member as nothing — not as its
     * first constant, which the member could not tell from a choice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEnumThatCannotBeReadIsNothing(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel name = chain.pure(Fixture.class, "sideName");
            GraphAuthoring.setInputConstant(name, "side", ScriptSide.AUTHORITY_ONLY);
            chain.keep("side", name, MemberNodes.RESULT);
        });
        CompoundTag side = saved(savedNode(script, ScriptMembers.ref(Fixture.class, "sideName")))
                .getCompound("inputConstants")
                .getCompound("side");
        assertTrue(
                helper,
                "the pin saved its constant by name: " + side,
                side.toString().contains("AUTHORITY_ONLY"));
        side.putString("value", "NO_SUCH_SIDE");
        Run run = run(helper, script);
        assertEq(helper, "the member was handed nothing", "none", run.read("side"));
        helper.succeed();
    }

    /**
     * An argument nobody gave is a zero of the member's own: a list it may add to. A shared empty list would throw
     * the moment the member changed it, and the call would come to nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnwiredListIsTheMembersOwnToChange(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script =
                script(chain -> chain.keep("added", chain.pure(Fixture.class, "addedCount"), MemberNodes.RESULT));
        Run run = run(helper, script);
        assertEq(helper, "the member added to the list it was handed", 1, run.read("added"));
        assertTrue(
                helper,
                "and did not throw doing it",
                !WarnOnce.saidAny("member-threw:" + ScriptMembers.ref(Fixture.class, "addedCount") + ":"));
        helper.succeed();
    }

    /**
     * A pin of one kind of component takes any of the tree's, however exactly the wire is typed — a Break Hit
     * Result's Component is a collider pin — and a pin of any component at all takes only a component.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComponentPinTakesAnyOfTheTreesWires(GameTestHelper helper) {
        assertTrue(
                helper,
                "a collider into a warping target",
                MemberTargets.acceptsTreeReference(MotionWarpingComponent.class, ColliderComponent.class));
        assertTrue(
                helper,
                "an object into a renderer's",
                MemberTargets.acceptsTreeReference(MeshRendererBase.class, ESObject.class));
        assertTrue(
                helper,
                "not an object into a pin of any component: there is no one kind to look for",
                !MemberTargets.acceptsTreeReference(ESComponent.class, ESObject.class));
        assertTrue(
                helper,
                "nor what is not of the tree at all",
                !MemberTargets.acceptsTreeReference(MotionWarpingComponent.class, String.class));
        helper.succeed();
    }
}
