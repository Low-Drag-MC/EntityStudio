package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.script.EsCollisionNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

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

    private CollisionNodesGameTest() {
    }

    /**
     * Tick → Overlap Collider (unwired: this body's own volume) → hit;
     * Trace(from, to) → traceHit, and whether anything blocked.
     *
     * <p>⚠️ The trace's ends are baked as <b>absolute</b> world coordinates, because a constant pin
     * cannot ask where the scene ended up. They are computed from the victim after it has been
     * spawned, which is why the graph is built per test rather than once.
     */
    private static CompoundTag script(Vector3f traceFrom, Vector3f traceTo) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));

        NodeModel overlap = GraphAuthoring.addNode(model, EsCollisionNodes.OverlapCollider.class,
                new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(overlap, "targetChannel", CollisionChannels.HURT_ID);
        GraphAuthoring.wire(model, tick, "next", overlap, "trigger");
        NodeModel hit = setFrom(model, "hit", overlap, "hit", 600, 0);
        GraphAuthoring.wire(model, overlap, "next", hit, "trigger");

        NodeModel trace = GraphAuthoring.addNode(model, EsCollisionNodes.Trace.class,
                new Vector2f(900, 0));
        GraphAuthoring.setInputConstant(trace, "from", new Vector3f(traceFrom));
        GraphAuthoring.setInputConstant(trace, "to", new Vector3f(traceTo));
        GraphAuthoring.setInputConstant(trace, "queryChannel", CollisionChannels.ATTACK_ID);
        GraphAuthoring.setInputConstant(trace, "targetChannel", CollisionChannels.HURT_ID);
        GraphAuthoring.wire(model, hit, "next", trace, "trigger");
        NodeModel traceHit = setFrom(model, "traceHit", trace, "hit", 1200, 0);
        GraphAuthoring.wire(model, trace, "next", traceHit, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from,
                                     String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** The running script and the body it rides, which one test has to move. */
    private record Running(EsScriptRunner runner, Pig attacker) {
    }

    private static EsScriptRunner run(GameTestHelper helper, boolean withVictim) {
        return running(helper, withVictim).runner();
    }

    /**
     * An attacker carrying a script and one {@code es:attack} volume, and — when {@code withVictim}
     * — a second body two blocks away carrying an ordinary hurt volume.
     */
    private static Running running(GameTestHelper helper, boolean withVictim) {
        CollisionChannels.bootstrap();
        buildFloor(helper);

        Vector3f traceFrom = new Vector3f();
        Vector3f traceTo = new Vector3f();
        if (withVictim) {
            Pig victim = pig(helper, new BlockPos(3, 2, 1));
            // ⚠️ A generous volume, and the reason is Trace's one documented limit: its ends come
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
            traceFrom.set((float) helper.absolutePos(new BlockPos(1, 2, 5)).getX(), 40f,
                    (float) helper.absolutePos(new BlockPos(1, 2, 5)).getZ());
            traceTo.set(traceFrom.x, 35f, traceFrom.z);
        }

        Pig attacker = pig(helper, new BlockPos(1, 2, 1));
        CompoundTag script = script(traceFrom, traceTo);
        var blueprint = giveBlueprint(attacker, clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    // the blade: an attack volume big enough to reach the body two blocks away
                    ColliderComponent blade = new ColliderComponent();
                    blade.setChannel(CollisionChannels.ATTACK_ID);
                    blade.shape().kind = EsShape.Kind.SPHERE;
                    blade.shape().radius = 2f;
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
        return new Running(scripted.runner(), attacker);
    }

    /** ⭐ A script asks its own attack volume what it is touching, and is told. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptAsksItsOwnVolumeWhatItTouches(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        EsScriptRunner runner = run(helper, true);

        assertEq(helper, "Overlap Collider found the other body", true, runner.variable("hit"));
        assertEq(helper, "and Trace met it too", true, runner.variable("traceHit"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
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

        assertEq(helper, "one tick later — the same tick as the move — the blade is already gone "
                + "from the victim", false, runner.variable("hit"));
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
        EsScriptRunner runner = run(helper, false);

        assertEq(helper, "Overlap Collider found nothing", false, runner.variable("hit"));
        assertEq(helper, "and neither did Trace", false, runner.variable("traceHit"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }
}
