package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.Fixture;
import com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.Run;
import com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.Signal;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>Latent functions</b> (doc 47) — a {@code @ScriptCallable} taking a {@code LatentInfo}, Unreal's
 * {@code meta=(Latent)}: placed as {@code MemberNodes.CallLatent}, whose run stops at it and goes on from
 * {@code Completed} when the action the function started finishes. The waits {@code Delay} and its kin are three of
 * them ({@link FlowControlLibrary}); {@link Fixture#waitForSignal} is one of another mod's, with an action of its own
 * and no timer, so what is asserted is the framework, not the timers.
 */
@GameTestHolder(EntityStudio.MODID)
public final class LatentFunctionsGameTest {

    private LatentFunctionsGameTest() {}

    /**
     * ⭐ <b>The run stops at the node, and comes back at Completed when the action finishes</b> — and the function
     * decides what reaching the node again while it waits means: this one keeps its wait and takes the newer
     * argument. An action that is no longer the node's — finished, or let go with the graph — finishes nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLatentFunctionGoesOnFromCompletedWhenWhatItStartedFinishes(GameTestHelper helper) {
        Run run = ScriptMembersGameTest.run(helper, waitScript());
        Fixture own = run.own();

        run.script().callCustomScriptEvent("wait", ESGameTestHelpers.argsOf(1));
        assertEq(
                helper,
                "the function started its wait, on the fixture the unwired target means",
                1,
                own.signals.size());
        Signal signal = own.signals.get(0);
        assertEq(helper, "with the argument its pin brought", 1, signal.tag);
        assertEq(helper, "and the run stopped there: nothing after Completed ran", 0, own.calls);

        run.script().callCustomScriptEvent("wait", ESGameTestHelpers.argsOf(2));
        assertEq(helper, "reached again while it waits, the function kept its one wait", 1, own.signals.size());
        assertTrue(helper, "the same one, not cancelled", own.signals.get(0) == signal && !signal.cancelled);
        assertEq(helper, "and took the newer argument, as it chose to", 2, signal.tag);
        assertEq(helper, "still nothing after Completed", 0, own.calls);

        signal.fire();
        assertEq(helper, "⭐ finished, the node went on from Completed, there and then", 1, own.calls);
        signal.fire();
        assertEq(helper, "an action already finished finishes nothing again", 1, own.calls);

        run.script().callCustomScriptEvent("wait", ESGameTestHelpers.argsOf(3));
        Signal replaced = own.signals.get(0);
        // another action takes its place, on a host that still runs: the one let go finishing is nothing
        Signal instead = new Signal(own, replaced.latent, 4);
        replaced.latent.start(instead);
        assertTrue(helper, "the wait taken over was let go", replaced.cancelled);
        replaced.fire();
        assertEq(helper, "and finishing it anyway does not go on", 1, own.calls);
        instead.fire();
        assertEq(helper, "the one that took its place does", 2, own.calls);

        run.script().callCustomScriptEvent("wait", ESGameTestHelpers.argsOf(3));
        Signal second = own.signals.get(0);
        assertTrue(helper, "reached after it finished, the node waits anew", second != signal && second.tag == 3);
        run.script().setEnabled(false);
        assertTrue(helper, "⭐ the graph went, and let the wait go with it", second.cancelled && own.signals.isEmpty());
        second.fire();
        assertEq(helper, "a wait let go never comes back into the graph", 2, own.calls);
        assertTrue(helper, "the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /** wait(n) → Wait For Signal(tag = n) → (Completed) Bump. */
    private static CompoundTag waitScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f());
        GraphAuthoring.setOption(entry, "name", "wait");
        ESGameTestHelpers.declareIntParam(entry);
        NodeModel wait = GraphAuthoring.addFunction(model, Fixture.class, "waitForSignal", new Vector2f(300, 0));
        GraphAuthoring.wire(model, entry, "next", wait, MemberNodes.TRIGGER);
        GraphAuthoring.wire(model, entry, "p0", wait, "tag");
        NodeModel bump = GraphAuthoring.addFunction(model, Fixture.class, "bump", new Vector2f(600, 0));
        GraphAuthoring.wire(model, wait, MemberNodes.COMPLETED, bump, MemberNodes.TRIGGER);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>A latent function's node</b>: Trigger in, Completed out — no Then, no Return Value, no pin for the
     * {@code LatentInfo} — and only that node: a plain call naming it is a missing one, since it would go on at once
     * and then again. It is offered where a run can wait, and nowhere else, as Unreal offers no latent node in a
     * function graph.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLatentFunctionIsPlacedAsItsOwnNodeWhereARunCanWait(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        NodeModel delay =
                GraphAuthoring.addFunction(graph.graphModel, FlowControlLibrary.class, "delay", new Vector2f());
        assertTrue(
                helper,
                "placed as a latent call",
                delay instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.CallLatent);
        assertEq(
                helper,
                "its inputs: Trigger and Duration",
                Set.of(MemberNodes.TRIGGER, "duration"),
                delay.getInputsById().keySet());
        assertEq(
                helper,
                "its one output: Completed",
                Set.of(MemberNodes.COMPLETED),
                delay.getOutputsById().keySet());

        String ref = ScriptMembers.ref(FlowControlLibrary.class, "delay");
        NodeModel plain =
                GraphAuthoring.addNode(graph.graphModel, MemberNodes.CallFunction.class, new Vector2f(0, 200));
        GraphAuthoring.setOption(plain, MemberNodes.MEMBER_OPTION, ref);
        assertTrue(
                helper,
                "a plain call naming it does not resolve it",
                plain instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof MemberNodes.CallFunction call
                        && call.member() == null);

        assertTrue(helper, "offered in a script", offers(EsScriptGraph.class, ref));
        // Unreal offers a latent call in every ubergraph, an Animation Blueprint's event graph too
        // (EdGraphSchema_K2.cpp:713-718); its blueprint is the host its wait comes back through (doc 14 §8)
        assertTrue(helper, "and in an event graph, whose blueprint hosts the wait", offers(EsEventGraph.class, ref));
        helper.succeed();
    }

    private static boolean offers(Class<?> graphType, String ref) {
        for (List<Member> members : ScriptMembers.byCategory(graphType).values()) {
            for (Member member : members) {
                if (member.ref().equals(ref)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * <b>Retriggerable Delay counts its whole Duration again from the latest time it is reached</b> — Unreal's
     * resets {@code TimeRemaining} to the new {@code Duration} ({@code KismetSystemLibrary.cpp:2664-2680}): reached
     * at 0 s and again at 0.1 s, a 0.2 s wait completes at 0.3 s, not 0.2 s.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRetriggerableDelayCountsItsDurationFromTheLatestTrigger(GameTestHelper helper) {
        Run run = ScriptMembersGameTest.run(helper, ScriptMembersGameTest.onEvent("poke", chain -> {
            NodeModel wait = chain.then(GraphAuthoring.addFunction(
                    chain.model, FlowControlLibrary.class, "retriggerableDelay", chain.next()));
            GraphAuthoring.setInputConstant(wait, "duration", 0.2f);
            NodeModel bump = GraphAuthoring.addFunction(chain.model, Fixture.class, "bump", chain.next());
            GraphAuthoring.wire(chain.model, wait, MemberNodes.COMPLETED, bump, MemberNodes.TRIGGER);
        }));
        Fixture own = run.own();
        run.script().callCustomScriptEvent("poke", (java.util.Map<String, Object>) null);
        frameThenTick(run.body());
        frameThenTick(run.body());
        run.script().callCustomScriptEvent("poke", (java.util.Map<String, Object>) null);
        for (int i = 0; i < 3; i++) {
            frameThenTick(run.body());
        }
        assertEq(helper, "0.25 s after the first trigger, 0.15 s after the second: not yet", 0, own.calls);
        int more = 0;
        while (own.calls == 0 && more < 4) {
            frameThenTick(run.body());
            more++;
        }
        assertEq(helper, "it completed, once, when 0.2 s had passed since the second trigger", 1, own.calls);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A latent node whose function is gone stops</b>, where a missing plain call goes on: its way on means later,
     * and a Delay whose Completed leads back into it would otherwise go round at once, for ever, on the server thread.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLatentNodeWhoseFunctionIsGoneStops(GameTestHelper helper) {
        CompoundTag saved = ScriptMembersGameTest.script(chain -> {
            NodeModel gone = GraphAuthoring.addNode(chain.model, MemberNodes.CallLatent.class, chain.next());
            // a latent function this build does not have, drawn as it was saved: Trigger in, Completed out
            GraphAuthoring.setOption(gone, MemberNodes.MIRROR_OPTION, "latent\n");
            GraphAuthoring.setOption(gone, MemberNodes.MEMBER_OPTION, "com.example.Gone#waitAWhile");
            chain.then(gone);
            NodeModel bump = GraphAuthoring.addFunction(chain.model, Fixture.class, "bump", chain.next());
            GraphAuthoring.wire(chain.model, gone, MemberNodes.COMPLETED, bump, MemberNodes.TRIGGER);
        });
        Run run = ScriptMembersGameTest.run(helper, saved);
        assertEq(helper, "nothing after Completed ran", 0, run.own().calls);
        assertTrue(helper, "it was said", WarnOnce.said("member-missing:com.example.Gone#waitAWhile"));
        assertTrue(
                helper, "and the script did not give up over it", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * ⭐ <b>A wait that finishes inside a run comes back once</b>, however often the run reaches its node before it
     * does: the finished wait stays the node's until the node has gone on, as Unreal's stays in its manager until the
     * manager runs it — reached again, the function finds it there rather than starting a second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitFinishedInsideARunComesBackOnce(GameTestHelper helper) {
        Run run = ScriptMembersGameTest.run(helper, ScriptMembersGameTest.onEvent("twice", chain -> {
            NodeModel both = GraphAuthoring.addNode(
                    chain.model, com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode.class, chain.next());
            GraphAuthoring.wire(chain.model, chain.last, "next", both, "in");
            NodeModel wait = GraphAuthoring.addFunction(chain.model, Fixture.class, "waitForNothing", chain.next());
            GraphAuthoring.wire(
                    chain.model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(1), wait, MemberNodes.TRIGGER);
            GraphAuthoring.wire(
                    chain.model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(2), wait, MemberNodes.TRIGGER);
            NodeModel bump = GraphAuthoring.addFunction(chain.model, Fixture.class, "bump", chain.next());
            GraphAuthoring.wire(chain.model, wait, MemberNodes.COMPLETED, bump, MemberNodes.TRIGGER);
        }));
        run.script().callCustomScriptEvent("twice", (java.util.Map<String, Object>) null);
        assertEq(helper, "reached twice, finished at once, it went on once", 1, run.own().calls);
        run.script().callCustomScriptEvent("twice", (java.util.Map<String, Object>) null);
        assertEq(
                helper,
                "and once more for the next run: the finished wait was let go when it went on",
                2,
                run.own().calls);
        helper.succeed();
    }

    /**
     * <b>A wait End Play starts is let go as it starts</b> — the graph's waits were swept before End Play ran, and one
     * kept after would be held by nothing that could take it back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitEndPlayStartsIsLetGo(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel end = GraphAuthoring.addNode(model, EsScriptNodes.EndPlay.class, new Vector2f());
        NodeModel wait = GraphAuthoring.addFunction(model, Fixture.class, "waitForSignal", new Vector2f(300, 0));
        GraphAuthoring.wire(model, end, "next", wait, MemberNodes.TRIGGER);
        Run run = ScriptMembersGameTest.run(helper, model.serializeNBT(Platform.getFrozenRegistry()));
        run.script().setEnabled(false);
        assertEq(helper, "End Play started one, and it was let go there and then", 1, run.own().signalsCancelled);
        assertTrue(helper, "nothing is left waiting", run.own().signals.isEmpty());
        helper.succeed();
    }

    /**
     * <b>A run with nothing to wait under says so once and stops</b> — a notify script, a standalone run: nothing
     * would ever run the node again, so the function is not called and nothing after Completed runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLatentCallWithNothingToWaitUnderSaysSoAndStops(GameTestHelper helper) {
        Run run = ScriptMembersGameTest.run(helper, ScriptMembersGameTest.script(chain -> {}));
        CompoundTag saved = ScriptMembersGameTest.script(chain -> {
            NodeModel wait =
                    chain.then(GraphAuthoring.addFunction(chain.model, Fixture.class, "waitForSignal", chain.next()));
            NodeModel bump = GraphAuthoring.addFunction(chain.model, Fixture.class, "bump", chain.next());
            GraphAuthoring.wire(chain.model, wait, MemberNodes.COMPLETED, bump, MemberNodes.TRIGGER);
        });
        EsScriptRunner runner = EsScriptRunner.of(saved);
        runner.execute(
                ScriptContext.of(run.root(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        assertTrue(
                helper,
                "the function was not called — there is nothing to keep its wait",
                run.own().signals.isEmpty());
        assertEq(helper, "nothing after Completed ran", 0, run.own().calls);
        assertTrue(
                helper,
                "and it was said",
                WarnOnce.said("member-latent-no-host:" + ScriptMembers.ref(Fixture.class, "waitForSignal")));
        assertTrue(helper, "the script did not give up over it", !runner.hasFailed());
        helper.succeed();
    }
}
