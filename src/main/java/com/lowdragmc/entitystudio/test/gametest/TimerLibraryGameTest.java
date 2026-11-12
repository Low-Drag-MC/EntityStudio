package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.TimerLibrary;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>Timers that run a script's event, as a script sets them</b> — {@link TimerLibrary} with {@code Create Event}:
 * Unreal's rules for Set Timer by Event and Set Timer by Function Name, each where it is easy to get wrong.
 *
 * <p>Each script counts its event's firings on the fixture's {@code bump}; the counts are read after a known number of
 * ticks. Begin Play sets the timers on the run's first tick, and the timers count from the tick after it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TimerLibraryGameTest {

    private TimerLibraryGameTest() {}

    /** A {@code Custom Script Event} {@code name} that bumps the fixture once. */
    private static void pulse(ScriptMembersGameTest.Chain chain, String name, float y) {
        NodeModel event =
                GraphAuthoring.addNode(chain.model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(event, "name", name);
        NodeModel bump = GraphAuthoring.addFunction(
                chain.model, ScriptMembersGameTest.Fixture.class, "bump", new Vector2f(300, y));
        GraphAuthoring.wire(chain.model, event, "next", bump, "trigger");
    }

    /** Set Timer by Event on a Create Event naming {@code event}, next on the chain. */
    private static NodeModel timer(ScriptMembersGameTest.Chain chain, String event, float time, boolean looping) {
        NodeModel timer = chain.then(
                GraphAuthoring.addFunction(chain.model, TimerLibrary.class, "setTimerByEvent", chain.next()));
        GraphAuthoring.wire(
                chain.model,
                GraphAuthoring.addCreateEvent(chain.model, event, new Vector2f(chain.x, 250)),
                "event",
                timer,
                "event");
        GraphAuthoring.setInputConstant(timer, "time", time);
        GraphAuthoring.setInputConstant(timer, "looping", looping);
        return timer;
    }

    private static void ticks(ScriptMembersGameTest.Run run, int n) {
        for (int i = 0; i < n; i++) {
            frameThenTick(run.body());
        }
    }

    /**
     * ⭐ Setting a timer for an event that has one replaces it, as Unreal's finds the delegate's timer and sets it
     * again ({@code KismetSystemLibrary.cpp:752-753}): two loops on one event are one loop, at the second's rate.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void settingAnEventsTimerAgainReplacesIt(GameTestHelper helper) {
        CompoundTag script = ScriptMembersGameTest.script(chain -> {
            pulse(chain, "pulse", 500);
            timer(chain, "pulse", 0.1f, true);
            timer(chain, "pulse", 0.5f, true);
        });
        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script);
        int before = run.own().calls;
        ticks(run, 20);
        int fired = run.own().calls - before;
        assertTrue(
                helper,
                "one loop, every half second — two or three in a second, not the dozen two loops make: " + fired,
                fired >= 1 && fired <= 3);
        helper.succeed();
    }

    /**
     * ⭐ The first firing waits Time + Initial Start Delay ({@code KismetSystemLibrary.cpp:753}): a one-shot of a tenth
     * of a second, delayed a further half second, has not fired when the tenth is long past.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInitialStartDelayIsAddedToTheFirstFiring(GameTestHelper helper) {
        CompoundTag script = ScriptMembersGameTest.script(chain -> {
            pulse(chain, "late", 500);
            NodeModel timer = timer(chain, "late", 0.1f, false);
            GraphAuthoring.setInputConstant(timer, "initialStartDelay", 0.5f);
        });
        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script);
        int before = run.own().calls;
        ticks(run, 6); // 0.45 s counted at most: past the tenth, short of the six tenths
        assertEq(helper, "not after its Time alone", 0, run.own().calls - before);
        ticks(run, 10);
        assertEq(helper, "once Time and the delay are past, and only once", 1, run.own().calls - before);
        helper.succeed();
    }

    /** ⭐ Set Timer for Next Tick by Event runs the event on the next tick, once. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNextTickTimerRunsTheEventOnceOnTheNextTick(GameTestHelper helper) {
        CompoundTag script = ScriptMembersGameTest.script(chain -> {
            pulse(chain, "soon", 500);
            NodeModel timer = chain.then(GraphAuthoring.addFunction(
                    chain.model, TimerLibrary.class, "setTimerForNextTickByEvent", chain.next()));
            GraphAuthoring.wire(
                    chain.model,
                    GraphAuthoring.addCreateEvent(chain.model, "soon", new Vector2f(chain.x, 250)),
                    "event",
                    timer,
                    "event");
        });
        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script);
        assertEq(helper, "it ran, once", 1, run.own().calls);
        ticks(run, 5);
        assertEq(helper, "and not again", 1, run.own().calls);
        helper.succeed();
    }

    /**
     * ⭐ Set Timer by Function Name runs an object's event by name — and refuses one with parameters, as Unreal refuses a
     * function that takes any ({@code KismetSystemLibrary.cpp:697-705}): no timer, no handle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTimerByFunctionNameRunsANamedEventAndRefusesOneWithParameters(GameTestHelper helper) {
        CompoundTag script = ScriptMembersGameTest.script(chain -> {
            pulse(chain, "named", 500);
            NodeModel withArgs =
                    GraphAuthoring.addNode(chain.model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 700));
            GraphAuthoring.setOption(withArgs, "name", "takesArgs");
            GraphAuthoring.setOption(
                    withArgs,
                    EventParams.OPTION,
                    EventParams.write(List.of(new EventParams.Param("damage", TypeHandles.FLOAT))));
            NodeModel byName = chain.then(GraphAuthoring.addFunction(
                    chain.model, TimerLibrary.class, "setTimerByFunctionName", chain.next()));
            GraphAuthoring.setInputConstant(byName, "functionName", "named");
            GraphAuthoring.setInputConstant(byName, "time", 0.1f);
            chain.keep("named", byName, MemberNodes.RESULT);
            NodeModel refused = chain.then(GraphAuthoring.addFunction(
                    chain.model, TimerLibrary.class, "setTimerByFunctionName", chain.next()));
            GraphAuthoring.setInputConstant(refused, "functionName", "takesArgs");
            GraphAuthoring.setInputConstant(refused, "time", 0.1f);
            chain.keep("refused", refused, MemberNodes.RESULT);
        });
        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script);
        assertTrue(
                helper,
                "the named event's timer was set: " + run.read("named"),
                run.read("named") instanceof ESTimers.Handle handle && handle.isSet());
        assertEq(helper, "the one with parameters was refused", ESTimers.Handle.NONE, run.read("refused"));
        ticks(run, 4);
        assertEq(helper, "the named event ran once", 1, run.own().calls);
        helper.succeed();
    }
}
