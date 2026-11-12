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
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The collision nodes from inside a running script</b> — the last seam in doc 28 §6.
 *
 * <p>{@code CollisionQueryGameTest} asserts the rules; this asserts that an author can reach them:
 * a graph on a body, ticking, asking its own attack volume what it is touching and getting a real
 * answer back — with nothing between the node and the volume typed twice.
 *
 * <p>⚠️ Skips when the natives are absent, like every other query test.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionNodesGameTest {

    private static final String SCRIPT_REF = "estest:collision_nodes";

    private CollisionNodesGameTest() {}

    /**
     * Tick → Component Overlap Actors (unwired: this body's own volume, asked as itself) → hit;
     * Line Trace For Objects, hurt volumes (start, end) → traceHit.
     *
     * <p>⚠️ The trace asks <b>for objects</b>, not by channel, on purpose: an attack <i>overlaps</i> a
     * hurt box, and a trace's {@code hit} is Unreal's return value — "something blocked" — so by the
     * attack channel it would say no with the victim squarely in the way. An object-type trace counts
     * every hit as blocking, as in Unreal.
     *
     * <p>⚠️ The trace's ends are baked as <b>absolute</b> world coordinates, because a constant pin
     * cannot ask where the scene ended up. They are computed from the victim after it has been
     * spawned, which is why the graph is built per test rather than once.
     */
    private static CompoundTag script(Vector3f traceFrom, Vector3f traceTo) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));

        NodeModel overlap = GraphAuthoring.addFunction(
                model, ColliderComponent.class, "componentOverlapActors", new Vector2f(300, 0));
        GraphAuthoring.wire(model, tick, "next", overlap, "trigger");
        NodeModel hit = setFrom(model, "hit", overlap, "any", 600, 0);
        GraphAuthoring.wire(model, overlap, "next", hit, "trigger");

        NodeModel trace =
                GraphAuthoring.addFunction(model, CollisionLibrary.class, "lineTraceForObjects", new Vector2f(900, 0));
        GraphAuthoring.setInputConstant(trace, "start", new Vector3f(traceFrom));
        GraphAuthoring.setInputConstant(trace, "end", new Vector3f(traceTo));
        GraphAuthoring.setInputConstant(trace, "objectTypes", CollisionChannels.HURT_ID);
        // drawn, in this test's own colours — a colour pin is 0..1, as the picker edits it: the pins reaching the query
        // is asserted from the lines
        GraphAuthoring.setInputConstant(trace, "drawDebugType", DrawDebugTrace.FOR_ONE_FRAME);
        GraphAuthoring.setInputConstant(trace, "traceColor", picked(NODE_WAY));
        GraphAuthoring.setInputConstant(trace, "traceHitColor", picked(NODE_WAY_ON));
        GraphAuthoring.wire(model, hit, "next", trace, "trigger");
        NodeModel traceHit = setFrom(model, "traceHit", trace, "hit", 1200, 0);
        GraphAuthoring.wire(model, trace, "next", traceHit, "trigger");

        // and what the blocking hit says, read apart by Break Hit Result — HitResult's Break (doc 47)
        NodeModel broken = GraphAuthoring.addBreak(model, HitResult.class, new Vector2f(1200, 300));
        GraphAuthoring.wire(model, trace, "blockingHit", broken, MemberNodes.STRUCT);
        NodeModel previous = traceHit;
        float x = 1500;
        for (String[] kept : new String[][] {
            {"tracedType", "objectType"},
            {"tracedStart", "traceStart"},
            {"tracedImpactNormal", "impactNormal"},
            {"tracedBone", "bone"},
            {"tracedBlock", "blockPos"},
            {"tracedComponent", "component"}
        }) {
            NodeModel set = setFrom(model, kept[0], broken, kept[1], x, 0);
            GraphAuthoring.wire(model, previous, "next", set, "trigger");
            previous = set;
            x += 300;
        }

        // the other two families down the same line, and Only Object Types narrowing what a channel or a profile meets
        previous = traced(
                model,
                previous,
                x,
                "lineTraceByChannel",
                traceFrom,
                traceTo,
                "narrowMet",
                "narrowHit",
                "traceChannel",
                CollisionChannels.ATTACK_ID,
                "onlyObjectTypes",
                CollisionChannels.HURT_ID);
        previous = traced(
                model,
                previous,
                x + 900,
                "lineTraceByChannel",
                traceFrom,
                traceTo,
                "wrongTypeMet",
                null,
                "traceChannel",
                CollisionChannels.ATTACK_ID,
                "onlyObjectTypes",
                CollisionChannels.TRIGGER_ID);
        traced(
                model,
                previous,
                x + 1800,
                "lineTraceByProfile",
                traceFrom,
                traceTo,
                "profileMet",
                "profileHit",
                "profileName",
                CollisionProfiles.ATTACK_VOLUME);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One more trace down the same line, what it met and whether anything blocked kept in variables. */
    private static NodeModel traced(
            CustomGraphModelImpl model,
            NodeModel previous,
            float x,
            String function,
            Vector3f from,
            Vector3f to,
            String metVar,
            @Nullable String hitVar,
            String... constants) {
        NodeModel trace = GraphAuthoring.addFunction(model, CollisionLibrary.class, function, new Vector2f(x, 300));
        GraphAuthoring.setInputConstant(trace, "start", new Vector3f(from));
        GraphAuthoring.setInputConstant(trace, "end", new Vector3f(to));
        for (int i = 0; i < constants.length; i += 2) {
            GraphAuthoring.setInputConstant(trace, constants[i], constants[i + 1]);
        }
        GraphAuthoring.wire(model, previous, "next", trace, "trigger");
        NodeModel last = setFrom(model, metVar, trace, "hits", x + 300, 300);
        GraphAuthoring.wire(model, trace, "next", last, "trigger");
        if (hitVar != null) {
            NodeModel hit = setFrom(model, hitVar, trace, "hit", x + 600, 300);
            GraphAuthoring.wire(model, last, "next", hit, "trigger");
            last = hit;
        }
        return last;
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** An ARGB colour as a colour pin holds it (doc 49). */
    private static HDRColor picked(int argb) {
        return new HDRColor(Colors.rgba(argb), 1f);
    }

    /** Whether a trace's hits met a hurt volume. */
    private static boolean metAHurtBox(@Nullable Object hits) {
        return hits instanceof List<?> met
                && met.stream()
                        .anyMatch(hit -> hit instanceof HitResult h
                                && h.volume() != null
                                && CollisionChannels.HURT_ID.equals(h.volume().objectType()));
    }

    /** The Line Trace's debug colours — this class's own, so no other test's lines are read. */
    private static final int NODE_WAY = 0xFF0A0B0C;

    private static final int NODE_WAY_ON = 0xFF0C0B0A;

    /** The running script, the body it rides, which one test has to move, and where its trace went. */
    private record Running(EsScriptRunner runner, Pig attacker, Vector3f traceFrom, Vector3f traceTo) {}

    private static EsScriptRunner run(GameTestHelper helper, boolean withVictim) {
        return running(helper, withVictim).runner();
    }

    /**
     * An attacker carrying a script and one {@code es:attack} volume, and — when {@code withVictim}
     * — a second body two blocks away carrying an ordinary hurt volume.
     */
    private static Running running(GameTestHelper helper, boolean withVictim) {
        CollisionProfiles.bootstrap();
        buildFloor(helper);

        Vector3f traceFrom = new Vector3f();
        Vector3f traceTo = new Vector3f();
        if (withVictim) {
            Pig victim = pig(helper, new BlockPos(3, 2, 1));
            // ⚠️ A generous volume, and the reason is Line Trace's one documented limit: its ends come
            // from graph vector pins, which are floats, so a trace aimed at an absolute world
            // position is only as accurate as a float at that magnitude — and a game test's
            // structures sit eleven million blocks out, where that is half a block. This test is
            // about the node being wired to the query layer at all; sizing the target so a float's
            // rounding cannot flip the answer keeps it about that, rather than about arithmetic
            // the node cannot do anything about.
            ColliderGameTest.mounted(helper, victim, c -> c.shape().radius = 2f);
            ESGameTestHelpers.tick(victim);
            ESGameTestHelpers.tick(victim);
            // ⚠️ Straight down through the victim, not along the ground: game test scenes share one
            // level and a horizontal ray reaches the neighbouring test's bodies. Nothing is above.
            traceFrom.set((float) victim.getX(), (float) victim.getY() + 5f, (float) victim.getZ());
            traceTo.set((float) victim.getX(), (float) victim.getY() + 0.2f, (float) victim.getZ());
        } else {
            // somewhere empty, and still vertical
            traceFrom.set((float) helper.absolutePos(new BlockPos(1, 2, 5)).getX(), 40f, (float)
                    helper.absolutePos(new BlockPos(1, 2, 5)).getZ());
            traceTo.set(traceFrom.x, 35f, traceFrom.z);
        }

        Pig attacker = pig(helper, new BlockPos(1, 2, 1));
        CompoundTag script = script(traceFrom, traceTo);
        var blueprint = giveBlueprint(
                attacker,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    // the blade: an attack volume big enough to reach the body two blocks away —
                    // switched on for good, since no window is here to borrow it
                    ColliderComponent blade = ColliderComponent.attackVolume(EsShape.sphere(2f));
                    blade.setCollisionEnabled(true);
                    blade.offset().set(0f, 1f, 0f);
                    root.addComponent(blade);
                });
        blueprint.setUpdateRateOptimization(false);
        ScriptComponent scripted = blueprint.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        for (int i = 0; i < 4; i++) {
            frameThenTick(attacker);
        }
        assertTrue(helper, "the script ran", scripted.runner() != null);
        return new Running(scripted.runner(), attacker, traceFrom, traceTo);
    }

    /** The Line Trace's debug lines along this test's own trace, in its own colours. */
    private static List<DebugDraw.Mark> traceMarks(GameTestHelper helper, Running running, int colour) {
        List<DebugDraw.Mark> out = new ArrayList<>();
        for (DebugDraw.Mark mark : DebugDraw.marks(helper.getLevel())) {
            if (mark.argb() == colour
                    && Math.abs(mark.ax() - running.traceFrom().x) < 1.0E-3
                    && Math.abs(mark.az() - running.traceFrom().z) < 1.0E-3) {
                out.add(mark);
            }
        }
        return out;
    }

    /** ⭐ A script asks its own attack volume what it is touching, and is told. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptAsksItsOwnVolumeWhatItTouches(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Running running = running(helper, true);
        EsScriptRunner runner = running.runner();

        assertEq(helper, "Component Overlap Actors found the other body", true, runner.variable("hit"));
        assertEq(helper, "and Line Trace met it too", true, runner.variable("traceHit"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        // ⭐ Break Hit Result's later pins, read off the hit the trace was stopped by
        assertEq(helper, "a hurt volume was met", CollisionChannels.HURT_ID, runner.variable("tracedType"));
        assertTrue(
                helper,
                "by a trace from where it was asked: " + runner.variable("tracedStart"),
                runner.variable("tracedStart") instanceof Vector3f start
                        && start.distance(running.traceFrom()) < 1.0E-3f);
        // ⚠️ Mostly up, not straight up: the trace's ends are floats eleven million blocks out, so it comes
        // down up to half a block off the sphere's axis in x and z — cos 20.7° at the worst, on a radius of 2
        assertTrue(
                helper,
                "whose top faces up: " + runner.variable("tracedImpactNormal"),
                runner.variable("tracedImpactNormal") instanceof Vector3f up && up.y > 0.9f);
        assertEq(helper, "on no bone — the volume's object is bound to no joint", "", runner.variable("tracedBone"));
        assertTrue(helper, "and no block", runner.variable("tracedBlock") == null);
        assertTrue(
                helper,
                "the volume met is the victim's hurt volume, Unreal's Hit Component: "
                        + runner.variable("tracedComponent"),
                runner.variable("tracedComponent") instanceof ColliderComponent met
                        && met.host() != null
                        && met.host() != running.attacker()
                        && CollisionChannels.HURT_ID.equals(met.objectType()));
        // ⭐ the node's debug pins reach the query: its way drawn in the colour it was given, split
        // where the victim stopped it
        assertTrue(
                helper,
                "the trace drew its way in, in its trace colour",
                traceMarks(helper, running, NODE_WAY).stream().anyMatch(m -> !m.isPoint()));
        assertTrue(
                helper,
                "and on past the victim in its hit colour",
                !traceMarks(helper, running, NODE_WAY_ON).isEmpty());
        assertTrue(
                helper,
                "with a point where it was stopped",
                traceMarks(helper, running, NODE_WAY).stream().anyMatch(DebugDraw.Mark::isPoint));
        // ⭐ By Channel narrowed by Only Object Types: the hurt box is met, and a type nothing there is meets nothing
        assertTrue(
                helper,
                "by the attack channel, hurt boxes only, the victim's is met: " + runner.variable("narrowMet"),
                metAHurtBox(runner.variable("narrowMet")));
        // still asked as the attack channel, which a hurt box only overlaps — asked as object types, it would block
        assertEq(helper, "and only overlapped, so nothing blocked", false, runner.variable("narrowHit"));
        assertEq(helper, "and triggers only, nothing", List.of(), runner.variable("wrongTypeMet"));
        // ⭐ By Profile: asked as an attack volume, with its table — the hurt box overlaps it, so it is in Hits and
        // nothing blocked: Hit is "something blocked", not "something was met"
        assertTrue(
                helper,
                "asked as the attack volume profile, the victim's hurt box is met: " + runner.variable("profileMet"),
                metAHurtBox(runner.variable("profileMet")));
        assertEq(helper, "and only overlapped, so nothing blocked", false, runner.variable("profileHit"));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The node asks where the blade is <i>now</i>, not where it was last tick.</b>
     *
     * <h2>Why a whole test for one line</h2>
     *
     * <p>A collider ticks at {@code TickOrder.COLLISION} = 200, <i>after</i> the animation that
     * moves it. Everything that asks it questions runs earlier — a script component at
     * {@code DEFAULT} = 0, an attack notify from inside the animation update itself. So within one
     * tick the volume in the world is still where it was at the end of the <b>previous</b> one, and
     * without {@code ColliderComponent.syncNow} every swing in the game is tested against a blade one
     * tick behind the one being drawn. Standing still nobody could tell; in a fight it is the
     * difference between a hit and a miss.
     *
     * <h2>⚠️ Written because deleting that call changed nothing</h2>
     *
     * <p>The two tests above tick four times before asking, so the volume has caught up by then
     * whether or not anything pulled it — they were green with {@code syncNow()} removed. What is
     * needed is a query in the <b>same tick</b> as a move, and that is what this does: the body is
     * put twenty blocks up and asked once.
     *
     * <p>⚠️ {@code tick}, not {@code frameThenTick}. The frame pass writes the volume too
     * ({@code ColliderComponent.updateFrame}), so framing first would place it before the script
     * ever ran and this would be green against the bug for a second reason.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theOverlapUsesThisTicksBladeAndNotLastTicks(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Running running = running(helper, true);
        EsScriptRunner runner = running.runner();
        assertEq(helper, "it starts on the victim", true, runner.variable("hit"));

        // ⚠️ Straight up, where a game test scene has no neighbours. Sideways would move the blade
        // into whatever the next scene along put there.
        Pig attacker = running.attacker();
        attacker.setPos(attacker.getX(), attacker.getY() + 20.0, attacker.getZ());

        ESGameTestHelpers.tick(attacker);

        assertEq(
                helper,
                "one tick later — the same tick as the move — the blade is already gone " + "from the victim",
                false,
                runner.variable("hit"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * <b>And says no when there is nothing there</b> — the half that stops "always true" from
     * passing the test above.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNothingInRangeBothAnswerNo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Running running = running(helper, false);
        EsScriptRunner runner = running.runner();

        assertEq(helper, "Component Overlap Actors found nothing", false, runner.variable("hit"));
        assertEq(helper, "and neither did Line Trace", false, runner.variable("traceHit"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        assertTrue(
                helper,
                "the clear trace is drawn in its trace colour alone",
                !traceMarks(helper, running, NODE_WAY).isEmpty()
                        && traceMarks(helper, running, NODE_WAY_ON).isEmpty());
        helper.succeed();
    }

    private static final String ACTORS_REF = "estest:overlap_actors";

    /**
     * ⭐ <b>Sphere Overlap Actors By Channel names each entity once, and every volume once</b> — the two answers
     * it has: {@code Actors} is Unreal's (each actor once), {@code Results} is ours (one row per volume,
     * so a caller can tell a head from a shield). A body with two hurt boxes in the sphere is the case
     * that tells them apart; a caller about to deal damage per element of the wrong one would deal it
     * twice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void sphereOverlapActorsNamesEachEntityOnceAndEachVolumeOnce(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        CollisionProfiles.bootstrap();
        buildFloor(helper);
        Pig victim = pig(helper, new BlockPos(4, 2, 4));
        // ⚠️ Ten blocks up: the template is one block and the scenes a few apart, so a sphere at pig
        // height would also find the next scene's pig. Nothing else in the suite is up there.
        var tree = MoverPrefabs.giveBody(victim, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("body");
            for (int i = 0; i < 2; i++) {
                var carrier = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("Part" + i);
                ColliderComponent part = ColliderComponent.hurtBox(EsShape.sphere(0.4f));
                part.offset().set(0f, 10f + i * 0.3f, 0f);
                carrier.addComponent(part);
                root.addChild(carrier);
            }
            return root;
        });
        assertTrue(helper, "the victim's tree built", tree != null);
        ESGameTestHelpers.tick(victim);
        ESGameTestHelpers.tick(victim);

        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel sphere = GraphAuthoring.addFunction(
                model, CollisionLibrary.class, "sphereOverlapActorsByChannel", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(
                sphere, "spherePos", new Vector3f((float) victim.getX(), (float) victim.getY() + 10.15f, (float)
                        victim.getZ()));
        GraphAuthoring.setInputConstant(sphere, "sphereRadius", 1.2f);
        GraphAuthoring.wire(model, tick, "next", sphere, "trigger");
        NodeModel actors = setFrom(model, "actors", sphere, "actors", 600, 0);
        GraphAuthoring.wire(model, sphere, "next", actors, "trigger");
        NodeModel results = setFrom(model, "results", sphere, "results", 900, 0);
        GraphAuthoring.wire(model, actors, "next", results, "trigger");
        CompoundTag script = model.serializeNBT(Platform.getFrozenRegistry());

        // the asker, well outside the sphere so ignoring itself is not what is being measured
        Pig asker = pig(helper, new BlockPos(1, 2, 8));
        var blueprint = giveBlueprint(
                asker,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> ACTORS_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(ACTORS_REF);
                    root.addComponent(scripted);
                });
        blueprint.setUpdateRateOptimization(false);
        ScriptComponent scripted = blueprint.owner().getComponent(ScriptComponent.class);
        for (int i = 0; i < 4; i++) {
            frameThenTick(asker);
        }
        EsScriptRunner runner = scripted.runner();
        assertTrue(helper, "the script ran", runner != null && !runner.hasFailed());

        java.util.List<?> named = (java.util.List<?>) runner.variable("actors");
        java.util.List<?> rows = (java.util.List<?>) runner.variable("results");
        assertTrue(helper, "both answers were written", named != null && rows != null);
        assertEq(helper, "Actors names the victim once", java.util.List.of(victim), named);
        assertEq(helper, "and Results has a row for each of its two volumes", 2, rows.size());
        helper.succeed();
    }
}
