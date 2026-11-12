package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addEvent;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFilter;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setInputConstant;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setOption;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The mover's tags, from a graph an author could draw</b> — R10's functions ({@code MovementComponent}'s script
 * members, doc 47) on a real entity: the events through the script component that hosts them, the loose tags a
 * script adds, and ending features by tag.
 *
 * <p>{@code MoverTagsTest} and {@code MoverGameplayTagsTest} hold what the tags are and when they
 * are announced. What is in question here is only what those cannot see: that a script on the body
 * is actually subscribed, that each function reaches the mover it is aimed at, and that a tag a script
 * adds is one the simulation reads.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverTagNodesGameTest {

    private MoverTagNodesGameTest() {}

    private static final String SCRIPT_REF = "estest:mover_tags";
    private static final GameplayTag MARKER = GameplayTag.of("test.marker");
    private static final GameplayTag DASH = GameplayTag.of("test.dash");

    private static StudioEntity body(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /** A run of the script on the body's own tree, the way a Begin Play would arrive; the runner, to read what it wrote. */
    private static EsScriptRunner run(StudioEntity entity, CompoundTag script) {
        MovementComponent mover = entity.movement();
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(mover.owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        return runner;
    }

    /** One of the mover's script functions, placed. */
    private static NodeModel mover(CustomGraphModelImpl model, String function, float x, float y) {
        return GraphAuthoring.addFunction(model, MovementComponent.class, function, new Vector2f(x, y));
    }

    /** {@code Begin Play -> function(pin = value)}. */
    private static CompoundTag beginPlay(String function, String pin, String value) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel call = mover(model, function, 300, 0);
        setInputConstant(call, pin, value);
        wire(model, begin, "next", call, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static int until(GameTestHelper helper, Entity body, String what, BooleanSupplier done, int limit) {
        int ticks = 0;
        while (!done.getAsBoolean() && ticks < limit) {
            ESGameTestHelpers.tick(body);
            ticks++;
        }
        assertTrue(helper, what + " (within " + limit + " ticks)", done.getAsBoolean());
        return ticks;
    }

    /**
     * ⭐⭐⭐ <b>Every function is in the menu a script graph offers</b> — behaviour and reachability are two properties,
     * and only the menu's list answers the second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theTagFunctionsCanActuallyBePlaced(GameTestHelper helper) {
        List<Member> offered = new ArrayList<>();
        ScriptMembers.byCategory(EsScriptGraph.class).values().forEach(offered::addAll);
        ScriptMembers.ClassMembers members = ScriptMembers.of(MovementComponent.class);
        for (String name : List.of(
                "hasGameplayTag",
                "getGameplayTags",
                "hasFeaturesWithTag",
                "cancelFeaturesWithTag",
                "addGameplayTag",
                "removeGameplayTag",
                "addGameplayTags",
                "removeGameplayTags")) {
            MemberFunction function = members.function(name);
            assertTrue(helper, name + " is one of the mover's script functions", function != null);
            assertTrue(helper, name + " is in the script graph's menu", offered.contains(function));
        }
        assertTrue(
                helper,
                "and so is the Event node",
                EsScriptGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes.OnEvent.class));
        for (var event : List.of(MovementComponent.ON_GAMEPLAY_TAG_ADDED, MovementComponent.ON_GAMEPLAY_TAG_REMOVED)) {
            assertTrue(
                    helper,
                    event.id() + " is one of the events the Event node offers",
                    com.lowdragmc.entitystudio.runtime.event.ESEvents.byId(event.id()) == event);
        }
        // an Animation Blueprint reads the tag through the same member — and may write it, as Unreal's Event Graph
        // may call anything; a write only keeps that graph on the game thread
        List<com.lowdragmc.entitystudio.runtime.script.member.Member> blueprintOffers = new java.util.ArrayList<>();
        ScriptMembers.byCategory(com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph.class)
                .values()
                .forEach(blueprintOffers::addAll);
        assertTrue(
                helper,
                "and Has Gameplay Tag is in the animation blueprint's menu",
                blueprintOffers.contains(members.function("hasGameplayTag")));
        assertTrue(helper, "and Add Gameplay Tag too", blueprintOffers.contains(members.function("addGameplayTag")));
        helper.succeed();
    }

    // ---- the events, on a body carrying the script ----

    /**
     * A script listening to its own body: the air tag arriving and going, a parent entry, one on a
     * tag nothing gives, a loose tag it adds itself, and every tick what the body holds.
     */
    private static CompoundTag listeningScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // On Mover Tag Added(mover.is_in_air) -> airTag = tag -> airExternal = external
        NodeModel air = addEvent(model, MovementComponent.ON_GAMEPLAY_TAG_ADDED, new Vector2f(0, 0));
        setFilter(air, "tag", MoverTags.IS_IN_AIR.name());
        NodeModel setAir = setFrom(model, "airTag", air, "tag", 300, 0);
        wire(model, air, "next", setAir, "trigger");
        wire(model, setAir, "next", setFrom(model, "airExternal", air, "external", 500, 0), "trigger");

        // On Mover Tag Removed(mover.is_in_air) -> landedTag = tag
        NodeModel landed = addEvent(model, MovementComponent.ON_GAMEPLAY_TAG_REMOVED, new Vector2f(0, 200));
        setFilter(landed, "tag", MoverTags.IS_IN_AIR.name());
        wire(model, landed, "next", setFrom(model, "landedTag", landed, "tag", 300, 200), "trigger");

        // On Mover Tag Added(mover) -> parentHeard = tag: a parent hears its children
        NodeModel parent = addEvent(model, MovementComponent.ON_GAMEPLAY_TAG_ADDED, new Vector2f(0, 400));
        setFilter(parent, "tag", MoverTags.MOVER.name());
        wire(model, parent, "next", setFrom(model, "parentHeard", parent, "tag", 300, 400), "trigger");

        // On Mover Tag Added(somebody.else) -> wrong = tag
        NodeModel quiet = addEvent(model, MovementComponent.ON_GAMEPLAY_TAG_ADDED, new Vector2f(0, 600));
        setFilter(quiet, "tag", "somebody.else");
        wire(model, quiet, "next", setFrom(model, "wrong", quiet, "tag", 300, 600), "trigger");

        // On Mover Tag Removed() -> anyGone = tag: the entry as an author drops it, with no filter
        NodeModel any = addEvent(model, MovementComponent.ON_GAMEPLAY_TAG_REMOVED, new Vector2f(0, 700));
        wire(model, any, "next", setFrom(model, "anyGone", any, "tag", 300, 700), "trigger");

        // On Mover Tag Added(test) -> markerTag = tag -> markerExternal = external
        NodeModel marker = addEvent(model, MovementComponent.ON_GAMEPLAY_TAG_ADDED, new Vector2f(0, 800));
        setFilter(marker, "tag", "test");
        NodeModel setMarker = setFrom(model, "markerTag", marker, "tag", 300, 800);
        wire(model, marker, "next", setMarker, "trigger");
        wire(model, setMarker, "next", setFrom(model, "markerExternal", marker, "external", 500, 800), "trigger");

        // Begin Play -> Add Gameplay Tag(test.marker)
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 1000));
        NodeModel add = mover(model, "addGameplayTag", 300, 1000);
        setInputConstant(add, "tagToAdd", MARKER.name());
        wire(model, begin, "next", add, "trigger");

        // Tick -> onGround = Has Gameplay Tag(mover.is_on_ground, exact) -> held = Get Gameplay Tags
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 1200));
        NodeModel has = mover(model, "hasGameplayTag", 200, 1350);
        setInputConstant(has, "tagToFind", MoverTags.IS_ON_GROUND.name());
        setInputConstant(has, "exactMatch", true);
        NodeModel setGround = setFrom(model, "onGround", has, MemberNodes.RESULT, 400, 1200);
        wire(model, tick, "next", setGround, "trigger");
        NodeModel tags = mover(model, "getGameplayTags", 600, 1350);
        NodeModel setHeld = setFrom(model, "held", tags, MemberNodes.RESULT, 800, 1200);
        wire(model, setGround, "next", setHeld, "trigger");
        // -> parentLoose = Has Gameplay Tag(mover) -> parentExact = Has Gameplay Tag(mover, exact)
        NodeModel loose = mover(model, "hasGameplayTag", 1000, 1350);
        setInputConstant(loose, "tagToFind", MoverTags.MOVER.name());
        NodeModel setLoose = setFrom(model, "parentLoose", loose, MemberNodes.RESULT, 1100, 1200);
        wire(model, setHeld, "next", setLoose, "trigger");
        NodeModel exact = mover(model, "hasGameplayTag", 1300, 1350);
        setInputConstant(exact, "tagToFind", MoverTags.MOVER.name());
        setInputConstant(exact, "exactMatch", true);
        wire(model, setLoose, "next", setFrom(model, "parentExact", exact, MemberNodes.RESULT, 1400, 1200), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private record Scripted(StudioEntity body, CharacterMovementComponent mover, ScriptComponent script) {}

    /** A body whose prefab carries a mover and, beside it, a script component running {@code script}. */
    private static Scripted scripted(GameTestHelper helper, CompoundTag script) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        var tree = MoverPrefabs.giveBody(
                entity,
                ESMountFlags.CONTROL_ONLY,
                ESAssets.builder()
                        .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                        .build(),
                () -> {
                    ESObject root = new ESObject("Body");
                    root.addComponent(new CharacterMovementComponent());
                    ScriptComponent component = new ScriptComponent();
                    component.setScriptRef(SCRIPT_REF);
                    root.addComponent(component);
                    return root;
                });
        assertTrue(helper, "the body's tree built", tree != null);
        CharacterMovementComponent mover = tree.root().getComponent(CharacterMovementComponent.class);
        ScriptComponent component = tree.root().getComponent(ScriptComponent.class);
        assertTrue(helper, "carrying both", mover != null && component != null);
        return new Scripted(entity, mover, component);
    }

    /**
     * ⭐⭐⭐ <b>A jump is heard by the script as the air tag arriving, and landing as it going</b> —
     * Unreal's {@code OnGameplayTagAdded/Removed} on the mover, through the component that hosts the
     * entries, with nothing fired by hand.
     *
     * <p>⚠️ The loose tag Begin Play adds is heard <b>at once</b> — inside Begin Play's run, as the
     * tag is added, the listener already attached — and marked external; the air tag the simulation
     * gives is not.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aJumpIsHeardByTheScriptAsTagsArrivingAndGoing(GameTestHelper helper) {
        Scripted s = scripted(helper, listeningScript());
        until(
                helper,
                s.body,
                "the script runs and reads the body standing",
                () -> s.script.runner() != null
                        && Boolean.TRUE.equals(s.script.runner().variable("onGround")),
                10);
        EsScriptRunner runner = s.script.runner();
        assertEq(helper, "Begin Play's Add Gameplay Tag was heard", MARKER.name(), runner.variable("markerTag"));
        assertEq(helper, "as added from outside", true, runner.variable("markerExternal"));
        assertTrue(
                helper,
                "Get Gameplay Tags lists it beside walking's: " + runner.variable("held"),
                runner.variable("held") instanceof String held
                        && held.contains(MARKER.name())
                        && held.contains(MoverTags.IS_ON_GROUND.name()));
        assertEq(helper, "Has Gameplay Tag finds a parent asked loosely", true, runner.variable("parentLoose"));
        assertEq(helper, "and not asked exactly", false, runner.variable("parentExact"));
        // whatever settling onto the floor said is not what is being tested
        for (String name : List.of("airTag", "airExternal", "landedTag", "parentHeard", "anyGone")) {
            runner.clearVariable(name);
        }

        s.mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        until(helper, s.body, "leaving the ground was heard", () -> runner.variable("airTag") != null, 3);
        assertEq(helper, "as the air tag arriving", MoverTags.IS_IN_AIR.name(), runner.variable("airTag"));
        assertEq(helper, "given by the simulation, not from outside", false, runner.variable("airExternal"));
        assertTrue(
                helper,
                "an entry on the parent hears its children, got " + runner.variable("parentHeard"),
                runner.variable("parentHeard") instanceof String heard && heard.startsWith("mover."));
        assertEq(
                helper,
                "and one with no filter hears every tag — the ground going",
                MoverTags.IS_ON_GROUND.name(),
                runner.variable("anyGone"));
        until(
                helper,
                s.body,
                "Has Gameplay Tag reads it off the ground",
                () -> Boolean.FALSE.equals(runner.variable("onGround")),
                2);

        until(helper, s.body, "landing was heard", () -> runner.variable("landedTag") != null, 60);
        assertEq(helper, "as the air tag going", MoverTags.IS_IN_AIR.name(), runner.variable("landedTag"));
        until(
                helper,
                s.body,
                "and Has Gameplay Tag reads it standing again",
                () -> Boolean.TRUE.equals(runner.variable("onGround")),
                2);
        assertTrue(helper, "an entry on a tag nothing gives stayed quiet", runner.variable("wrong") == null);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        s.body.discard();
        helper.succeed();
    }

    // ---- what a script's own tags do ----

    /** Ticks until the body stops moving vertically; how far it came down. */
    private static double fallToRest(GameTestHelper helper, StudioEntity entity) {
        // ⚠️ Came to rest on whatever is under it, not "reached the stone floor": GameTest's barrier
        // box can be the first thing below a body spawned in the air, and what this is about is
        // a floor being met, not which one
        double start = entity.getY();
        int still = 0;
        for (int i = 0; i < 40 && still < 3; i++) {
            double before = entity.getY();
            ESGameTestHelpers.tick(entity);
            still = Math.abs(entity.getY() - before) < 1e-6 ? still + 1 : 0;
        }
        assertTrue(
                helper,
                "it fell and came to rest, " + (start - entity.getY()) + " down",
                still >= 3 && start - entity.getY() > 0.5);
        return start - entity.getY();
    }

    /**
     * ⭐ <b>A modifier a graph queued carrying {@code mover.disable_landing} holds the body in the
     * air</b>: it reaches the floor, rests on it in the air mode, and lands once a graph cancels the
     * modifier by that tag. The tag reaches the modifier through Queue Movement Modifier's own pin.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aModifierCarryingDisableLandingHoldsTheBodyInTheAir(GameTestHelper helper) {
        StudioEntity entity = body(helper, new BlockPos(1, 4, 1)); // two blocks up
        CharacterMovementComponent mover = (CharacterMovementComponent) entity.movement();

        // Begin Play -> Queue Movement Modifier(Scaled Speed, for good, gameplayTags = mover.disable_landing)
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel queue = GraphAuthoring.addFunction(
                model, MovementComponent.class, "queueMovementModifier", new Vector2f(300, 0));
        setOption(queue, "movementModifier", ScaledSpeedModifier.TYPE.id());
        setInputConstant(queue, "duration", -1f);
        setInputConstant(
                queue, PinExpansions.pinId("movementModifier", "gameplayTags"), MoverTags.DISABLE_LANDING.name());
        wire(model, begin, "next", queue, "trigger");
        run(entity, model.serializeNBT(Platform.getFrozenRegistry()));
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "the modifier the graph queued carries the pin's tag",
                mover.state().modifiers.activeCount() == 1
                        && mover.state()
                                .modifiers
                                .activeAt(0)
                                .gameplayTags
                                .equals(GameplayTagContainer.of(MoverTags.DISABLE_LANDING)));

        fallToRest(helper, entity);
        assertEq(helper, "on the floor and still in the air mode", MovementModes.FALLING, mover.state().modeId);
        assertTrue(helper, "touching it — or every tick of resting is a landing", mover.isGrounded());
        assertEq(helper, "the floor stops the fall all the same", 0f, mover.state().velocity.y, 1e-4f);

        run(entity, beginPlay("cancelFeaturesWithTag", "tagToCancel", MoverTags.DISABLE_LANDING.name()));
        until(helper, entity, "cancelled, the body lands", () -> MovementModes.WALKING.equals(mover.state().modeId), 3);
        entity.discard();
        helper.succeed();
    }

    /**
     * ⚠️ <b>Added from outside, {@code mover.disable_landing} holds nothing</b> — ChaosMover's landing
     * asks the simulation's own tags — though the body holds it; and the add and remove functions, one and
     * several at a time.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anOutsideDisableLandingIsHeldButNotObeyed(GameTestHelper helper) {
        StudioEntity entity = body(helper, new BlockPos(1, 4, 1)); // two blocks up
        CharacterMovementComponent mover = (CharacterMovementComponent) entity.movement();
        run(entity, beginPlay("addGameplayTags", "tagsToAdd", MoverTags.DISABLE_LANDING.name() + ", " + MARKER.name()));
        assertTrue(
                helper,
                "both were added",
                mover.hasGameplayTag(MoverTags.DISABLE_LANDING, true) && mover.hasGameplayTag(MARKER, true));

        fallToRest(helper, entity);
        assertEq(helper, "it landed anyway", MovementModes.WALKING, mover.state().modeId);

        run(entity, beginPlay("removeGameplayTag", "tagToRemove", MoverTags.DISABLE_LANDING.name()));
        assertTrue(helper, "one taken off", !mover.hasGameplayTag(MoverTags.DISABLE_LANDING, true));
        assertTrue(helper, "and the other still held", mover.hasGameplayTag(MARKER, true));
        run(entity, beginPlay("removeGameplayTags", "tagsToRemove", MARKER.name()));
        assertTrue(helper, "until it too is taken off", !mover.hasGameplayTag(MARKER, true));
        entity.discard();
        helper.succeed();
    }

    // ---- where the events come from ----

    /**
     * ⚠️ <b>Switched off and on again, a script still hears its body.</b> Switching a component
     * changes no tree's shape, and the subscription was memoised on it: the entries went dead for
     * good, with Begin Play running again on the way back as if nothing were wrong.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptSwitchedOffAndOnAgainStillHearsItsBody(GameTestHelper helper) {
        Scripted s = scripted(helper, listeningScript());
        until(
                helper,
                s.body,
                "the script runs and reads the body standing",
                () -> s.script.runner() != null
                        && Boolean.TRUE.equals(s.script.runner().variable("onGround")),
                10);

        s.script.setEnabled(false);
        ESGameTestHelpers.tick(s.body);
        s.script.setEnabled(true);
        // ⚠️ Ticked, not waited for: the variables outlive the switch, so "reads the body standing"
        // is already true and a wait would take no tick — and the subscription is made on the
        // component's tick, as the first one was
        ESGameTestHelpers.tick(s.body);
        ESGameTestHelpers.tick(s.body);
        EsScriptRunner runner = s.script.runner();
        assertTrue(helper, "running again", runner != null && !runner.hasFailed());
        runner.clearVariable("airTag");

        s.mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        until(helper, s.body, "leaving the ground was heard", () -> runner.variable("airTag") != null, 3);
        s.body.discard();
        helper.succeed();
    }

    private static final ResourceLocation FX = ResourceLocation.fromNamespaceAndPath("estest", "mover_tag_fx");

    /**
     * ⚠️ <b>A script on another mount hears the body's mover</b> — the one its unwired tag functions aim
     * at — even when that mount is attached after the script's own. Memoised on its own tree's
     * shape, it looked once, found no mover and never looked again.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptOnAnotherMountHearsTheBodysMover(GameTestHelper helper) {
        CompoundTag script = listeningScript();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESAssets.installServer(ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.PREFAB, ref -> {
                    if (MoverPrefabs.REF.toString().equals(ref)) {
                        ESObject body = new ESObject("Body");
                        body.addComponent(new CharacterMovementComponent());
                        return body;
                    }
                    if (FX.toString().equals(ref)) {
                        ESObject fx = new ESObject("Fx");
                        ScriptComponent component = new ScriptComponent();
                        component.setScriptRef(SCRIPT_REF);
                        fx.addComponent(component);
                        return fx;
                    }
                    return null;
                }))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                .build());
        // the script's mount first, and the body a few ticks after it
        IESEntity.of(entity).addESMount(new ESMount("fx", FX, ESMountFlags.ADDITIVE));
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(entity);
        }
        ScriptComponent component = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the script is running on its own mount", component != null && component.runner() != null);
        IESEntity.of(entity).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.CONTROL_ONLY));
        MovementComponent mover = null;
        for (int i = 0; i < 10 && (mover == null || !mover.hasGameplayTag(MoverTags.IS_ON_GROUND, true)); i++) {
            ESGameTestHelpers.tick(entity);
            mover = DrivenEntities.drivingMover(entity);
        }
        assertTrue(
                helper,
                "the body's mover arrived and stands",
                mover != null && mover.hasGameplayTag(MoverTags.IS_ON_GROUND, true));
        EsScriptRunner runner = component.runner();
        // ⚠️ standing, not merely "not in the air": before the mover arrived the call had nothing to be made on and
        // answered false, which is also what a body off the ground answers
        until(
                helper,
                entity,
                "the script's unwired Has Gameplay Tag reaches the mover on the other mount",
                () -> Boolean.TRUE.equals(runner.variable("onGround")),
                3);
        runner.clearVariable("airTag");

        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        until(helper, entity, "the script heard the body leave the ground", () -> runner.variable("airTag") != null, 3);
        until(
                helper,
                entity,
                "and reads it off the ground",
                () -> Boolean.FALSE.equals(runner.variable("onGround")),
                2);
        entity.discard();
        helper.succeed();
    }

    /**
     * <b>Has and Cancel Features With Tag reach a running move and a running modifier</b> — a parent
     * found loosely, the very tag ended exactly, and both gone the moment they are cancelled.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphFindsAndEndsTheFeaturesCarryingATag(GameTestHelper helper) {
        StudioEntity entity = body(helper, new BlockPos(1, 2, 1));
        MovementComponent mover = entity.movement();
        ESGameTestHelpers.tick(entity);
        mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(DASH));
        mover.queueLayeredMove(LinearVelocityMove.push(new Vector3f(0f, 0f, 0.5f), -1f, MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(DASH));
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "both are running",
                mover.state().modifiers.activeCount() == 1
                        && mover.state().layered.size() == 1);
        assertTrue(helper, "and the body holds their tag", mover.hasGameplayTag(DASH, true));

        // Begin Play -> before = Has Features(test) -> Cancel Features(test, exact) -> missed
        //            -> Cancel Features(test.dash, exact) -> cancelled -> after = Has Features(test)
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel hasBefore = mover(model, "hasFeaturesWithTag", 200, 200);
        setInputConstant(hasBefore, "tagToFind", "test");
        NodeModel setBefore = setFrom(model, "before", hasBefore, MemberNodes.RESULT, 300, 0);
        wire(model, begin, "next", setBefore, "trigger");
        NodeModel hasExact = mover(model, "hasFeaturesWithTag", 300, 200);
        setInputConstant(hasExact, "tagToFind", "test");
        setInputConstant(hasExact, "requireExactMatch", true);
        NodeModel setBeforeExact = setFrom(model, "beforeExact", hasExact, MemberNodes.RESULT, 350, 0);
        wire(model, setBefore, "next", setBeforeExact, "trigger");
        NodeModel parentExact = mover(model, "cancelFeaturesWithTag", 400, 200);
        setInputConstant(parentExact, "tagToCancel", "test");
        setInputConstant(parentExact, "requireExactMatch", true);
        wire(model, setBeforeExact, "next", parentExact, "trigger");
        NodeModel setMissed = setFrom(model, "missed", parentExact, MemberNodes.RESULT, 450, 0);
        wire(model, parentExact, "next", setMissed, "trigger");
        NodeModel cancel = mover(model, "cancelFeaturesWithTag", 500, 0);
        setInputConstant(cancel, "tagToCancel", DASH.name());
        setInputConstant(cancel, "requireExactMatch", true);
        wire(model, setMissed, "next", cancel, "trigger");
        NodeModel setCancelled = setFrom(model, "cancelled", cancel, MemberNodes.RESULT, 700, 0);
        wire(model, cancel, "next", setCancelled, "trigger");
        NodeModel hasAfter = mover(model, "hasFeaturesWithTag", 800, 200);
        setInputConstant(hasAfter, "tagToFind", "test");
        wire(model, setCancelled, "next", setFrom(model, "after", hasAfter, MemberNodes.RESULT, 900, 0), "trigger");
        EsScriptRunner runner = run(entity, model.serializeNBT(Platform.getFrozenRegistry()));

        assertEq(helper, "a parent, asked loosely, finds them", true, runner.variable("before"));
        assertEq(helper, "asked exactly, it does not", false, runner.variable("beforeExact"));
        assertEq(helper, "a parent, cancelled exactly, reaches nothing", false, runner.variable("missed"));
        assertEq(helper, "the very tag does", true, runner.variable("cancelled"));
        assertEq(helper, "and at once nothing carries it", false, runner.variable("after"));
        assertTrue(helper, "nor does the body hold it", !mover.hasGameplayTag(DASH, true));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the modifier has gone", 0, mover.state().modifiers.activeCount());
        assertEq(helper, "and so has the move", 0, mover.state().layered.size());
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        entity.discard();
        helper.succeed();
    }
}
