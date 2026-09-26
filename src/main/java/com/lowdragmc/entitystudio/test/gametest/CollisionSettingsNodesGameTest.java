package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.script.EsCollisionNodes;
import com.lowdragmc.entitystudio.runtime.script.EsCombatNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

/**
 * <b>A volume's settings and a body's switches, from a graph</b> — Unreal's primitive-component
 * collision functions and its actor-level ones, each a thin node over the Java a mod would call
 * (doc 41 §4.5). What is asserted is the Java side of each write, and what the reading node says
 * back: a node wired to nothing would pass a test of its pins alone.
 *
 * <p>One body carrying a script and a trigger, and a pig standing inside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionSettingsNodesGameTest {

    private static final String SCRIPT_REF = "estest:collision_settings_nodes";

    private CollisionSettingsNodesGameTest() {
    }

    private record Fixture(Pig host, Pig victim, ScriptComponent script, ColliderComponent trigger) {

        void call(String event, Object... args) {
            script.callCustomScriptEvent(event, args);
        }

        Object read(String variable) {
            return script.runner().variable(variable);
        }
    }

    private static Fixture fixture(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        CollisionProfiles.bootstrap();
        buildFloor(helper);
        Pig host = pig(helper, new BlockPos(2, 2, 2));
        Pig victim = pig(helper, new BlockPos(3, 2, 2));
        CompoundTag script = script();
        var blueprint = giveBlueprint(host, clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    ColliderComponent trigger = ColliderComponent.trigger(EsShape.sphere(1.5f));
                    trigger.offset().set(0f, 0.5f, 0f);
                    root.addComponent(trigger);
                });
        blueprint.setUpdateRateOptimization(false);
        for (int i = 0; i < 4; i++) {
            frameThenTick(host);
        }
        ScriptComponent scripted = blueprint.owner().getComponent(ScriptComponent.class);
        ColliderComponent trigger = blueprint.owner().getComponent(ColliderComponent.class);
        assertTrue(helper, "the script runs", scripted != null && scripted.runner() != null);
        assertTrue(helper, "the pig stands in the trigger", trigger != null && trigger.isOverlapping(victim));
        return new Fixture(host, victim, scripted, trigger);
    }

    // ---- the graph: one custom event per question ----

    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        float y = 0f;

        NodeModel setProfile = step(model, "profile", EsCollisionNodes.SetCollisionProfileName.class, y);
        GraphAuthoring.setInputConstant(setProfile, "profile", CollisionProfiles.HURT_BOX);
        keep(model, setProfile, "profile", EsCollisionNodes.GetCollisionProfileName.class, "profile", y);

        y += 300f;
        NodeModel setType = step(model, "objectType", EsCollisionNodes.SetCollisionObjectType.class, y);
        GraphAuthoring.setInputConstant(setType, "objectType", CollisionChannels.TRIGGER_ID);
        NodeModel keptType = keep(model, setType, "objectType", EsCollisionNodes.GetCollisionObjectType.class,
                "objectType", y);
        keep(model, keptType, "profileAfterType", EsCollisionNodes.GetCollisionProfileName.class, "profile", y + 150f);

        y += 450f;
        NodeModel respond = step(model, "respond", EsCollisionNodes.SetCollisionResponseToChannel.class, y);
        GraphAuthoring.setInputConstant(respond, "channel", CollisionChannels.VISIBILITY_ID);
        GraphAuthoring.setInputConstant(respond, "response", ChannelResponse.BLOCK);
        NodeModel askVisibility = GraphAuthoring.addNode(model, EsCollisionNodes.GetCollisionResponseToChannel.class,
                new Vector2f(300, y + 150f));
        GraphAuthoring.setInputConstant(askVisibility, "channel", CollisionChannels.VISIBILITY_ID);
        GraphAuthoring.wire(model, respond, "next", setFrom(model, "visibility", askVisibility, "response", 600, y),
                "trigger");

        y += 300f;
        NodeModel respondAll = step(model, "respondAll", EsCollisionNodes.SetCollisionResponseToAllChannels.class, y);
        GraphAuthoring.setInputConstant(respondAll, "response", ChannelResponse.IGNORE);
        NodeModel askAttack = GraphAuthoring.addNode(model, EsCollisionNodes.GetCollisionResponseToChannel.class,
                new Vector2f(300, y + 150f));
        GraphAuthoring.setInputConstant(askAttack, "channel", CollisionChannels.ATTACK_ID);
        GraphAuthoring.wire(model, respondAll, "next", setFrom(model, "attack", askAttack, "response", 600, y),
                "trigger");

        y += 300f;
        NodeModel quiet = step(model, "quiet", EsCollisionNodes.SetGenerateOverlapEvents.class, y);
        GraphAuthoring.setInputConstant(quiet, "generate", false);
        keep(model, quiet, "generating", EsCollisionNodes.GetGenerateOverlapEvents.class, "generate", y);

        y += 300f;
        NodeModel ignoreEvent = event(model, "ignore", true, y);
        NodeModel ignore = GraphAuthoring.addNode(model, EsCollisionNodes.IgnoreActorWhenMoving.class,
                new Vector2f(300, y));
        GraphAuthoring.wire(model, ignoreEvent, "next", ignore, "trigger");
        GraphAuthoring.wire(model, ignoreEvent, EventParams.portId(0), ignore, "actor");
        GraphAuthoring.wire(model, ignore, "next", setFrom(model, "ignoreFound", ignore, "found", 600, y), "trigger");

        y += 300f;
        NodeModel actors = GraphAuthoring.addNode(model, EsCollisionNodes.GetOverlappingActorsOfActor.class,
                new Vector2f(300, y + 150f));
        NodeModel inside = GraphAuthoring.addNode(model, EsCollisionNodes.IsOverlappingActorOfActor.class,
                new Vector2f(300, y + 300f));
        NodeModel actorsEvent = event(model, "actors", true, y);
        GraphAuthoring.wire(model, actorsEvent, EventParams.portId(0), inside, "other");
        NodeModel keptCount = setFrom(model, "actorCount", actors, "count", 600, y);
        GraphAuthoring.wire(model, actorsEvent, "next", keptCount, "trigger");
        GraphAuthoring.wire(model, keptCount, "next", setFrom(model, "actorInside", inside, "inside", 900, y),
                "trigger");

        y += 450f;
        NodeModel allied = GraphAuthoring.addNode(model, EsCombatNodes.IsAllied.class, new Vector2f(300, y + 150f));
        NodeModel alliedEvent = event(model, "allied", true, y);
        GraphAuthoring.wire(model, alliedEvent, EventParams.portId(0), allied, "other");
        GraphAuthoring.wire(model, alliedEvent, "next", setFrom(model, "allied", allied, "allied", 600, y), "trigger");

        y += 300f;
        NodeModel off = step(model, "switch", EsCollisionNodes.SetActorEnableCollision.class, y);
        GraphAuthoring.setInputConstant(off, "enabled", false);
        keep(model, off, "actorEnabled", EsCollisionNodes.GetActorEnableCollision.class, "enabled", y);

        y += 300f;
        NodeModel actorIgnoreEvent = event(model, "actorIgnore", true, y);
        NodeModel actorIgnore = GraphAuthoring.addNode(model, EsCollisionNodes.IgnoreActorWhenMoving.class,
                new Vector2f(300, y));
        GraphAuthoring.wire(model, actorIgnoreEvent, "next", actorIgnore, "trigger");
        GraphAuthoring.wire(model, actorIgnoreEvent, EventParams.portId(0), actorIgnore, "actor");
        NodeModel keptActors = keep(model, actorIgnore, "ignoredActors", EsCollisionNodes.GetMoveIgnoreActors.class,
                "entities", y);
        NodeModel clearActors = GraphAuthoring.addNode(model, EsCollisionNodes.ClearMoveIgnoreActors.class,
                new Vector2f(1200, y));
        GraphAuthoring.wire(model, keptActors, "next", clearActors, "trigger");
        keep(model, clearActors, "actorsAfterClear", EsCollisionNodes.GetMoveIgnoreActors.class, "entities", y + 150f);

        y += 450f;
        NodeModel compIgnoreEvent = componentEvent(model, "compIgnore", y);
        NodeModel compIgnore = GraphAuthoring.addNode(model, EsCollisionNodes.IgnoreComponentWhenMoving.class,
                new Vector2f(300, y));
        GraphAuthoring.wire(model, compIgnoreEvent, "next", compIgnore, "trigger");
        GraphAuthoring.wire(model, compIgnoreEvent, EventParams.portId(0), compIgnore, "component");
        NodeModel keptComps = keep(model, compIgnore, "ignoredComps", EsCollisionNodes.GetMoveIgnoreComponents.class,
                "components", y);
        NodeModel clearComps = GraphAuthoring.addNode(model, EsCollisionNodes.ClearMoveIgnoreComponents.class,
                new Vector2f(1200, y));
        GraphAuthoring.wire(model, keptComps, "next", clearComps, "trigger");
        keep(model, clearComps, "compsAfterClear", EsCollisionNodes.GetMoveIgnoreComponents.class, "components",
                y + 150f);

        y += 450f;
        NodeModel compInsideEvent = componentEvent(model, "compInside", y);
        NodeModel isInside = GraphAuthoring.addNode(model, EsCollisionNodes.IsOverlappingComponent.class,
                new Vector2f(300, y + 150f));
        GraphAuthoring.wire(model, compInsideEvent, EventParams.portId(0), isInside, "component");
        NodeModel keptInside = setFrom(model, "compInside", isInside, "inside", 600, y);
        GraphAuthoring.wire(model, compInsideEvent, "next", keptInside, "trigger");
        NodeModel comps = GraphAuthoring.addNode(model, EsCollisionNodes.GetOverlappingComponents.class,
                new Vector2f(300, y + 300f));
        GraphAuthoring.wire(model, keptInside, "next", setFrom(model, "compCount", comps, "count", 900, y), "trigger");

        y += 450f;
        NodeModel begin = GraphAuthoring.addEvent(model,
                com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.ON_COMPONENT_BEGIN_OVERLAP, new Vector2f(0, y));
        NodeModel keptOther = setFrom(model, "otherComp", begin, "otherComp", 300, y);
        GraphAuthoring.wire(model, begin, "next", keptOther, "trigger");
        GraphAuthoring.wire(model, keptOther, "next", setFrom(model, "overlapped", begin, "overlappedComponent", 600, y),
                "trigger");

        y += 300f;
        NodeModel bodyQuietEvent = event(model, "bodyQuiet", true, y);
        NodeModel bodyQuiet = GraphAuthoring.addNode(model, EsCollisionNodes.SetBodyGenerateOverlapEvents.class,
                new Vector2f(300, y));
        GraphAuthoring.setInputConstant(bodyQuiet, "generate", false);
        GraphAuthoring.wire(model, bodyQuietEvent, "next", bodyQuiet, "trigger");
        GraphAuthoring.wire(model, bodyQuietEvent, EventParams.portId(0), bodyQuiet, "actor");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A custom event, with one Entity parameter when {@code withActor}. */
    private static NodeModel event(CustomGraphModelImpl model, String name, boolean withActor, float y) {
        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(event, "name", name);
        if (withActor) {
            GraphAuthoring.setOption(event, EventParams.OPTION, EventParams.write(List.of(
                    new EventParams.Param("actor", TypeHandleHelpers.fromType(Entity.class)))));
        }
        return event;
    }

    /** A custom event with one ESComponent parameter. */
    private static NodeModel componentEvent(CustomGraphModelImpl model, String name, float y) {
        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(event, "name", name);
        GraphAuthoring.setOption(event, EventParams.OPTION, EventParams.write(List.of(
                new EventParams.Param("component", TypeHandleHelpers.fromType(
                        com.lowdragmc.entitystudio.runtime.prefab.ESComponent.class)))));
        return event;
    }

    /** An event with no parameter and the one node it runs. */
    private static NodeModel step(CustomGraphModelImpl model, String name, Class<? extends Node> node, float y) {
        NodeModel event = event(model, name, false, y);
        NodeModel ran = GraphAuthoring.addNode(model, node, new Vector2f(300, y));
        GraphAuthoring.wire(model, event, "next", ran, "trigger");
        return ran;
    }

    /** After {@code after}, keeps what a reading node says in {@code variable}. */
    private static NodeModel keep(CustomGraphModelImpl model, NodeModel after, String variable,
                                  Class<? extends Node> reader, String port, float y) {
        NodeModel read = GraphAuthoring.addNode(model, reader, new Vector2f(600, y + 150f));
        NodeModel set = setFrom(model, variable, read, port, 900, y);
        GraphAuthoring.wire(model, after, "next", set, "trigger");
        return set;
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                     float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    // ---- the tests ----

    /** ⭐ Each setting node writes what its Java writes, and its reading node says so. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSettingsNodesWriteWhatTheirJavaWrites(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fixture fixture = fixture(helper);
        ColliderComponent trigger = fixture.trigger();

        fixture.call("profile");
        assertEq(helper, "on the Hurt Box preset", CollisionProfiles.HURT_BOX, trigger.profile());
        assertEq(helper, "and Get Collision Profile Name says so", CollisionProfiles.HURT_BOX, fixture.read("profile"));

        fixture.call("objectType");
        assertEq(helper, "a trigger by type now", CollisionChannels.TRIGGER_ID, trigger.objectType());
        assertEq(helper, "read back", CollisionChannels.TRIGGER_ID, fixture.read("objectType"));
        assertEq(helper, "and edited, so Custom", CollisionProfiles.CUSTOM, fixture.read("profileAfterType"));

        fixture.call("respond");
        assertEq(helper, "blocks sight", ChannelResponse.BLOCK, trigger.responseTo(CollisionChannels.VISIBILITY_ID));
        assertEq(helper, "read back", ChannelResponse.BLOCK, fixture.read("visibility"));

        fixture.call("respondAll");
        assertEq(helper, "ignores everything, attacks included", ChannelResponse.IGNORE,
                trigger.responseTo(CollisionChannels.ATTACK_ID));
        assertEq(helper, "read back", ChannelResponse.IGNORE, fixture.read("attack"));

        fixture.call("quiet");
        assertTrue(helper, "reports no overlaps", !trigger.isGeneratingOverlapEvents());
        assertEq(helper, "read back", false, fixture.read("generating"));
        helper.succeed();
    }

    /**
     * ⭐⭐ The actor-level overlap nodes answer for the whole body; and a body that stops generating
     * overlap events leaves the trigger on the spot and stays out.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theActorNodesAnswerForTheWholeBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fixture fixture = fixture(helper);

        fixture.call("actors", fixture.victim());
        assertEq(helper, "the host overlaps one body", 1, fixture.read("actorCount"));
        assertEq(helper, "and it is the pig", true, fixture.read("actorInside"));

        fixture.call("bodyQuiet", fixture.victim());
        assertTrue(helper, "the pig no longer generates overlap events",
                !Body.of(fixture.victim()).isGeneratingOverlapEvents());
        assertTrue(helper, "and has left the trigger at once", !fixture.trigger().isOverlapping(fixture.victim()));
        frameThenTick(fixture.host());
        assertTrue(helper, "and the next update does not let it back in",
                !fixture.trigger().isOverlapping(fixture.victim()));

        fixture.call("actors", fixture.victim());
        assertEq(helper, "the host overlaps nobody", 0, fixture.read("actorCount"));
        assertEq(helper, "the pig included", false, fixture.read("actorInside"));
        helper.succeed();
    }

    /** Ignore Actor When Moving ends the pair it has with the body and keeps it ended. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ignoreActorWhenMovingEndsThePairAndKeepsItOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fixture fixture = fixture(helper);

        fixture.call("ignore", fixture.victim());

        assertEq(helper, "the node found the volume", true, fixture.read("ignoreFound"));
        assertTrue(helper, "the pig is on its list", fixture.trigger().ignoredWhenOverlapping().contains(fixture.victim()));
        assertTrue(helper, "the pair ended", !fixture.trigger().isOverlapping(fixture.victim()));
        frameThenTick(fixture.host());
        assertTrue(helper, "and stays ended", !fixture.trigger().isOverlapping(fixture.victim()));
        helper.succeed();
    }

    /**
     * ⭐ <b>Unreal's move-ignore lists and component overlaps, from a graph</b>: Get / Clear Move Ignore
     * Actors, Ignore Component When Moving with Get / Clear Move Ignore Components, Is Overlapping Component
     * and Get Overlapping Components — and an overlap entry's Other Comp, which is what they take.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMoveIgnoreAndComponentNodesAnswer(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fixture fixture = fixture(helper);

        // a lit blade on the pig: the trigger sees it, and it reports back — the only pair to begin now, the
        // pig's body being in the trigger since the fixture
        ColliderComponent blade = ColliderGameTest.mounted(helper, fixture.victim(), c -> {
            c.setProfile(CollisionProfiles.ATTACK_VOLUME);
            c.setGenerateOverlapEvents(true);   // a preset does not carry it; the Attack Volume factory would
        });
        var lease = blade.lease();
        try {
            for (int i = 0; i < 2; i++) {
                frameThenTick(fixture.victim());
                frameThenTick(fixture.host());
            }
            assertTrue(helper, "the trigger holds the blade: blade in world " + blade.isInWorld() + ", on "
                    + blade.isCollisionEnabled() + ", reports " + blade.isGeneratingOverlapEvents() + "; trigger holds "
                    + fixture.trigger().overlappingVolumes() + " / " + fixture.trigger().overlapping() + ", blade holds "
                    + blade.overlappingVolumes(), fixture.trigger().isOverlapping(blade));
            assertEq(helper, "On Component Begin Overlap handed the blade over as Other Comp", blade,
                    fixture.read("otherComp"));
            assertEq(helper, "and the trigger as Overlapped Component", fixture.trigger(), fixture.read("overlapped"));
            fixture.call("compInside", blade);
            assertEq(helper, "Is Overlapping Component says so", true, fixture.read("compInside"));
            assertEq(helper, "Get Overlapping Components counts it", 1, fixture.read("compCount"));

            fixture.call("compIgnore", blade);
            assertEq(helper, "Ignore Component When Moving put it on the list", List.of(blade),
                    fixture.read("ignoredComps"));
            assertTrue(helper, "which ended the pair", !fixture.trigger().isOverlapping(blade));
            assertEq(helper, "and Clear took it off", List.of(), fixture.read("compsAfterClear"));
        } finally {
            lease.close();
        }

        fixture.call("actorIgnore", fixture.victim());
        assertEq(helper, "Get Move Ignore Actors lists the pig", List.of(fixture.victim()), fixture.read("ignoredActors"));
        assertEq(helper, "and after Clear, nobody", List.of(), fixture.read("actorsAfterClear"));
        helper.succeed();
    }

    /** Is Allied is Minecraft's own answer: nobody on no team, and yes on one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void isAlliedIsMinecraftsAnswer(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fixture fixture = fixture(helper);
        fixture.call("allied", fixture.victim());
        assertEq(helper, "two pigs on no team are not allies", false, fixture.read("allied"));

        Scoreboard board = helper.getLevel().getScoreboard();
        PlayerTeam team = board.addPlayerTeam("estest_allied_" + fixture.host().getId());
        try {
            board.addPlayerToTeam(fixture.host().getScoreboardName(), team);
            board.addPlayerToTeam(fixture.victim().getScoreboardName(), team);
            fixture.call("allied", fixture.victim());
            assertEq(helper, "on one team they are", true, fixture.read("allied"));
        } finally {
            board.removePlayerTeam(team);
        }
        helper.succeed();
    }

    /** Set Actor Enable Collision takes the body out, and what it was overlapping is told at once. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void setActorEnableCollisionTakesTheBodyOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fixture fixture = fixture(helper);

        fixture.call("switch");

        assertTrue(helper, "the host is out of collision", !Body.of(fixture.host()).isCollisionEnabled());
        assertEq(helper, "read back", false, fixture.read("actorEnabled"));
        assertTrue(helper, "and its trigger's pair with the pig ended", !fixture.trigger().isOverlapping(fixture.victim()));
        helper.succeed();
    }
}
