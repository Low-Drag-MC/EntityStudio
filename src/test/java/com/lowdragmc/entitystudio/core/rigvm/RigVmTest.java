package com.lowdragmc.entitystudio.core.rigvm;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigGenericUnits;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The graph executor: that a graph compiles to instructions that do what the graph says, in the order it says, and
 * that what is wrong with a graph is said with the node it is about.
 *
 * <p>The graphs here are built in Java and run in a small host that has variables to write answers into and a list
 * to write the order of things into. The nodes that are not the library's are a few made for these tests: one that
 * writes a number into the list, one that counts how often it runs, one that counts how often it is worked out.
 */
class RigVmTest {

    private static final float EPS = 1e-5f;

    /** What the test graphs run in. */
    static final class Host implements RigVmHost, RigClock {
        final RigVariables variables = new RigVariables(LAYOUT);
        final List<Integer> trace = new ArrayList<>();
        int worked;
        float delta = 0.1f;

        @Override
        public Variables variableStore() {
            return variables;
        }

        @Override
        public float deltaTime() {
            return delta;
        }

        @Override
        public float absoluteTime() {
            return 0f;
        }

        float out() {
            return variables.getFloat(LAYOUT.index("Out"));
        }

        int count() {
            return variables.getInt(LAYOUT.index("Count"));
        }
    }

    private static final RigVariables.Layout LAYOUT = new RigVariables.Builder()
            .input("In", RigType.FLOAT, 2f)
            .input("Flag", RigType.BOOL, true)
            .input("Which", RigType.INT, 0)
            .local("Out", RigType.FLOAT, 0f)
            .local("Count", RigType.INT, 0)
            .local("Sum", RigType.FLOAT, 0f)
            .local("Point", RigType.VECTOR3, null)
            .local("Numbers", RigType.arrayOf(RigType.FLOAT), null)
            .build();

    /** What {@code test.counter} remembers. */
    static final class Counted {
        int runs;
    }

    /** What {@code test.tally} remembers. */
    static final class Tallied {
        float total;
    }

    @BeforeAll
    static void nodes() {
        if (RigUnits.get("test.trace") != null) {
            return;
        }
        RigUnits.register(RigUnitInfo.builder("test.trace")
                .context(Host.class)
                .in("value", RigType.INT)
                .op((m, a, c) -> ((Host) c).trace.add(m.i[a[0]]))
                .build());
        // a step that says how many times it has run where it stands
        RigUnits.register(RigUnitInfo.builder("test.counter")
                .state("state", Counted::new)
                .out("runs", RigType.INT)
                .op((m, a, c) -> m.i[a[1]] = ++((Counted) m.o[a[0]]).runs)
                .build());
        // a value that is another each time it is worked out, and counts the times
        RigUnits.register(RigUnitInfo.builder("test.worked")
                .pure()
                .context(Host.class)
                .in("value", RigType.FLOAT)
                .out("result", RigType.FLOAT)
                .op((m, a, c) -> {
                    ((Host) c).worked++;
                    m.f[a[1]] = m.f[a[0]];
                })
                .build());
        // a value that moves on each time it is worked out: what it has been given so far, added up
        RigUnits.register(RigUnitInfo.builder("test.tally")
                .pure()
                .varying()
                .in("by", RigType.FLOAT)
                .state("state", Tallied::new)
                .out("total", RigType.FLOAT)
                .op((m, a, c) -> m.f[a[2]] = ((Tallied) m.o[a[1]]).total += m.f[a[0]])
                .build());
        // a step that follows a number, half of what is left each time it runs
        RigUnits.register(RigUnitInfo.builder("test.ease")
                .in("target", RigType.FLOAT)
                .state("state", Tallied::new)
                .out("value", RigType.FLOAT)
                .op((m, a, c) -> {
                    Tallied state = (Tallied) m.o[a[1]];
                    state.total += (m.f[a[0]] - state.total) * 0.5f;
                    m.f[a[2]] = state.total;
                })
                .build());
        RigUnits.register(RigUnitInfo.builder("test.fail")
                .op((m, a, c) -> {
                    throw new IllegalStateException("failed on purpose");
                })
                .build());
    }

    private static RigProgram compile(RigGraphBuilder g) {
        RigCompiler.Result result =
                RigCompiler.compile(g.build(), new RigCompiler.Settings(LAYOUT, Host.class, 10_000));
        assertTrue(result.ok(), () -> "compiled with errors: " + result.messages());
        return result.program();
    }

    private static List<RigCompiler.Message> errors(RigGraphBuilder g) {
        RigCompiler.Result result =
                RigCompiler.compile(g.build(), new RigCompiler.Settings(LAYOUT, Host.class, 10_000));
        assertFalse(result.ok(), "a graph with an error has no program");
        return result.errors();
    }

    private static Host run(RigProgram program, String event) {
        Host host = new Host();
        RigVm.run(program, program.newMemory(), program.entry(event), host);
        return host;
    }

    private static RigGraphBuilder.Node trace(RigGraphBuilder g, int value) {
        return g.unit("test.trace").set("value", value);
    }

    private static RigGraphBuilder.Node setOut(RigGraphBuilder g, RigGraphBuilder.Pin value) {
        return g.setVariable("Out").in("value", value);
    }

    // ------------------------------------------------------------------------------------------------ values

    @Test
    void aNodeGivenOnlyConstantsIsWorkedOutWhenTheGraphIsCompiled() {
        RigGraphBuilder g = new RigGraphBuilder();
        var product = g.unit("math.float.multiply").set("a", 2f).set("b", 3f);
        var sum = g.unit("math.float.add").in("a", product.out("result")).set("b", 4f);
        g.event("Run").then(setOut(g, sum.out("result")));
        RigProgram program = compile(g);
        assertEquals(10f, run(program, "Run").out(), EPS);
        assertEquals(
                2,
                program.instructionCount(),
                "setting the variable and the return: no arithmetic left\n" + program.dump());
    }

    @Test
    void aValueFromAVariableIsWorkedOutEachRun() {
        RigGraphBuilder g = new RigGraphBuilder();
        var in = g.getVariable("In");
        var doubled = g.unit("math.float.multiply").in("a", in.out("value")).set("b", 2f);
        g.event("Run").then(setOut(g, doubled.out("result")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(4f, host.out(), EPS);
        host.variables.setFloat(LAYOUT.index("In"), 5f);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(10f, host.out(), EPS);
    }

    @Test
    void anUnwiredPinHoldsWhatIsTypedOnItOrTheNodesOwnDefault() {
        RigGraphBuilder g = new RigGraphBuilder();
        // multiply's pins default to one, so nothing typed leaves the other side as it is
        var same = g.unit("math.float.multiply").in("a", g.getVariable("In").out("value"));
        g.event("Run").then(setOut(g, same.out("result")));
        assertEquals(2f, run(compile(g), "Run").out(), EPS);
    }

    @Test
    void aNodeWithSeveralNumbersToGiveGivesEachOnItsPin() {
        RigGraphBuilder g = new RigGraphBuilder();
        var made = g.unit("math.vector.make")
                .in("x", g.getVariable("In").out("value"))
                .set("y", 7f)
                .set("z", 9f);
        var broken = g.unit("math.vector.break").in("vector", made.out("result"));
        var sum = g.unit("math.float.add").in("a", broken.out("y")).in("b", broken.out("z"));
        g.event("Run")
                .then(g.setVariable("Point").in("value", made.out("result")))
                .then(setOut(g, sum.out("result")));
        Host host = run(compile(g), "Run");
        assertEquals(16f, host.out(), EPS);
        assertEquals(new Vector3f(2f, 7f, 9f), host.variables.<Vector3f>get(LAYOUT.index("Point")));
    }

    // ------------------------------------------------------------------------------------------------- order

    @Test
    void aBranchGoesOneWayAndThenOn() {
        RigGraphBuilder g = new RigGraphBuilder();
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run").then(trace(g, 1)).then(branch);
        branch.on("true", trace(g, 2));
        branch.on("false", trace(g, 3));
        branch.on("completed", trace(g, 4));
        RigProgram program = compile(g);
        assertEquals(List.of(1, 2, 4), run(program, "Run").trace);
        Host host = new Host();
        host.variables.setBool(LAYOUT.index("Flag"), false);
        RigVm.run(program, program.newMemory(), program.entry("Run"), host);
        assertEquals(List.of(1, 3, 4), host.trace);
    }

    @Test
    void aSequenceDoesEachOfItsStepsInTurn() {
        RigGraphBuilder g = new RigGraphBuilder();
        var sequence = g.sequence(3);
        g.event("Run").then(sequence);
        sequence.on("0", trace(g, 1)).then(trace(g, 2));
        sequence.on("1", trace(g, 3));
        sequence.on("2", trace(g, 4));
        assertEquals(List.of(1, 2, 3, 4), run(compile(g), "Run").trace);
    }

    private enum Side {
        LEFT,
        RIGHT,
        MIDDLE
    }

    @Test
    void aSwitchByAnEnumGoesTheWayNamedForItsValue() {
        RigType<Side> side = RigType.enumOf(Side.class);
        RigGraphBuilder g = new RigGraphBuilder();
        var which = g.unit(RigGenericUnits.INT_TO_ENUM, side)
                .in("value", g.getVariable("Which").out("value"));
        var choose = g.switchOn(side).in("index", which.out("result"));
        g.event("Run").then(choose);
        choose.on("LEFT", trace(g, 10));
        choose.on("MIDDLE", trace(g, 30));
        choose.on("default", trace(g, 99));
        choose.on("completed", trace(g, 0));
        RigProgram program = compile(g);
        int[][] expected = {{0, 10}, {2, 30}};
        for (int[] pair : expected) {
            Host host = new Host();
            host.variables.setInt(LAYOUT.index("Which"), pair[0]);
            RigVm.run(program, program.newMemory(), program.entry("Run"), host);
            assertEquals(List.of(pair[1], 0), host.trace);
        }
        // a value with nothing hanging from its way out is still that value's, not the default's
        Host host = new Host();
        host.variables.setInt(LAYOUT.index("Which"), 1);
        RigVm.run(program, program.newMemory(), program.entry("Run"), host);
        assertEquals(List.of(0), host.trace);

        g = new RigGraphBuilder();
        var wrong = g.switchOn(RigType.FLOAT);
        g.event("Run").then(wrong);
        assertEquals(wrong.id(), errors(g).get(0).node());
    }

    @Test
    void runOnceDoesItsThingTheFirstTimeAndNeverAgain() {
        RigGraphBuilder g = new RigGraphBuilder();
        var once = g.runOnce();
        g.event("Run").then(once);
        once.on("once", trace(g, 1));
        once.on("completed", trace(g, 2));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        for (int run = 0; run < 3; run++) {
            RigVm.run(program, memory, program.entry("Run"), host);
        }
        assertEquals(List.of(1, 2, 2, 2), host.trace);
        // another instance has its own first time
        Host other = new Host();
        RigVm.run(program, program.newMemory(), program.entry("Run"), other);
        assertEquals(List.of(1, 2), other.trace);

        // inside a loop, once for each turn
        g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 2);
        var each = g.runOnce();
        g.event("Run").then(loop);
        loop.on("body", each);
        each.on("once", g.unit("test.trace").in("value", loop.out("index")));
        program = compile(g);
        memory = program.newMemory();
        host = new Host();
        RigVm.run(program, memory, program.entry("Run"), host);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(0, 1), host.trace);
    }

    @Test
    void aTimerOnTheExecutionWireSaysWhenItStartsRunsAndIsDone() {
        RigGraphBuilder g = new RigGraphBuilder();
        var timer = g.timer().set("duration", 0.25f);
        g.event("Run").then(timer);
        timer.on("just_started", trace(g, 1));
        timer.on("is_running", trace(g, 2));
        timer.on("just_finished", trace(g, 3));
        timer.on("completed", trace(g, 4))
                .then(setOut(g, timer.out("time")))
                .then(g.setVariable("Sum").in("value", timer.out("ratio")));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        // a quarter of a second at a tenth a run: started and running, running, done on the third, and then nothing
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 2, 4), host.trace);
        assertEquals(0.1f, host.out(), EPS);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 2, 4, 2, 4), host.trace);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 2, 4, 2, 4, 3, 4), host.trace);
        assertEquals(0.25f, host.out(), EPS);
        assertEquals(1f, host.variables.getFloat(LAYOUT.index("Sum")), EPS);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 2, 4, 2, 4, 3, 4, 4), host.trace);

        // and a graph that runs in something with no clock cannot have one
        RigCompiler.Result result =
                RigCompiler.compile(g.build(), new RigCompiler.Settings(LAYOUT, RigVmHost.class, 10_000));
        assertFalse(result.ok());
        assertEquals(timer.id(), result.errors().get(0).node());
    }

    @Test
    void aSwitchGoesTheWayOfItsNumberOrTheDefault() {
        RigGraphBuilder g = new RigGraphBuilder();
        var choose = g.switchOn(2).in("index", g.getVariable("Which").out("value"));
        g.event("Run").then(choose);
        choose.on("0", trace(g, 10));
        choose.on("1", trace(g, 11));
        choose.on("default", trace(g, 99));
        choose.on("completed", trace(g, 0));
        RigProgram program = compile(g);
        for (int[] expected : new int[][] {{0, 10}, {1, 11}, {5, 99}, {-1, 99}}) {
            Host host = new Host();
            host.variables.setInt(LAYOUT.index("Which"), expected[0]);
            RigVm.run(program, program.newMemory(), program.entry("Run"), host);
            assertEquals(List.of(expected[1], 0), host.trace, "for " + expected[0]);
        }
    }

    @Test
    void aLoopCountsItsTurnsAndSaysHowFarThroughItIs() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 3);
        g.event("Run").then(loop);
        var scaled = g.unit("math.float.multiply").in("a", loop.out("ratio")).set("b", 10f);
        loop.on("body", g.unit("test.trace").in("value", loop.out("index")))
                .then(g.unit("test.trace")
                        .in(
                                "value",
                                g.unit("math.float.round")
                                        .in("value", scaled.out("result"))
                                        .out("int")));
        loop.on("completed", trace(g, 100));
        assertEquals(List.of(0, 0, 1, 5, 2, 10, 100), run(compile(g), "Run").trace);
    }

    @Test
    void aLoopOfNoTurnsOrFewerDoesNothing() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().in("count", g.getVariable("Which").out("value"));
        g.event("Run").then(loop);
        loop.on("body", trace(g, 1));
        loop.on("completed", trace(g, 2));
        RigProgram program = compile(g);
        Host host = new Host();
        host.variables.setInt(LAYOUT.index("Which"), -4);
        RigVm.run(program, program.newMemory(), program.entry("Run"), host);
        assertEquals(List.of(2), host.trace);
    }

    @Test
    void breakLeavesALoopAndContinueGoesOnToItsNextTurn() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 6);
        g.event("Run").then(loop);
        // turn 1 is skipped, and the loop is left at turn 4
        var isOne = g.unit(RigGenericUnits.EQUALS, RigType.INT)
                .in("a", loop.out("index"))
                .set("b", 1);
        var isFour = g.unit(RigGenericUnits.EQUALS, RigType.INT)
                .in("a", loop.out("index"))
                .set("b", 4);
        var skip = g.branch().in("condition", isOne.out("result"));
        var leave = g.branch().in("condition", isFour.out("result"));
        loop.on("body", skip);
        skip.on("true", g.continueLoop());
        skip.on("completed", leave);
        leave.on("true", g.breakLoop());
        leave.on("completed", g.unit("test.trace").in("value", loop.out("index")));
        loop.on("completed", trace(g, 100));
        assertEquals(List.of(0, 2, 3, 100), run(compile(g), "Run").trace);
    }

    @Test
    void aLoopOverAnArrayHasEachElementInTurn() {
        RigGraphBuilder g = new RigGraphBuilder();
        var numbers = g.arrayOf(RigType.FLOAT, 1.5f, 2.5f, 4f);
        var each = g.forEach(RigType.FLOAT).in("array", numbers.out("array"));
        var sum = g.unit("math.float.add")
                .in("a", g.getVariable("Sum").out("value"))
                .in("b", each.out("element"));
        g.event("Run").then(each);
        each.on("body", g.setVariable("Sum").in("value", sum.out("result")))
                .then(g.unit("test.trace").in("value", each.out("index")));
        each.on("completed", g.unit("test.trace").in("value", each.out("count")));
        Host host = run(compile(g), "Run");
        assertEquals(8f, host.variables.getFloat(LAYOUT.index("Sum")), EPS);
        assertEquals(List.of(0, 1, 2, 3), host.trace);
    }

    @Test
    void oneEventCanRunAnother() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event("Run").then(trace(g, 1)).then(g.invoke("Other")).then(trace(g, 3));
        g.event("Other").then(trace(g, 2));
        RigProgram program = compile(g);
        assertEquals(List.of(1, 2, 3), run(program, "Run").trace);
        assertEquals(List.of(2), run(program, "Other").trace);
        assertEquals(-1, program.entry("Nowhere"));
    }

    // ---------------------------------------------------------------------- when a value is worked out

    @Test
    void aValueIsWorkedOutOnceForABlockHoweverManyNodesOfItReadIt() {
        RigGraphBuilder g = new RigGraphBuilder();
        var worked = g.unit("test.worked").in("value", g.getVariable("In").out("value"));
        var twice = g.unit("math.float.add").in("a", worked.out("result")).in("b", worked.out("result"));
        g.event("Run")
                .then(setOut(g, twice.out("result")))
                .then(g.setVariable("Sum").in("value", worked.out("result")));
        Host host = run(compile(g), "Run");
        assertEquals(4f, host.out(), EPS);
        assertEquals(1, host.worked, "three readers in the event's one block");
    }

    @Test
    void aValueReadInALoopIsWorkedOutEachTurnAndOneReadOutsideItByItself() {
        RigGraphBuilder g = new RigGraphBuilder();
        var worked = g.unit("test.worked").in("value", g.getVariable("In").out("value"));
        var loop = g.forLoop().set("count", 3);
        g.event("Run").then(setOut(g, worked.out("result"))).then(loop);
        loop.on("body", g.setVariable("Sum").in("value", worked.out("result")));
        Host host = run(compile(g), "Run");
        assertEquals(4, host.worked, "once for the event's block and once a turn");
    }

    @Test
    void onlyTheSideOfAChoiceThatIsTakenIsWorkedOut() {
        RigGraphBuilder g = new RigGraphBuilder();
        var dear = g.unit("test.worked").set("value", 5f);
        var choice = g.ifElse(RigType.FLOAT)
                .in("condition", g.getVariable("Flag").out("value"))
                .set("true", 1f)
                .in("false", dear.out("result"));
        g.event("Run").then(setOut(g, choice.out("result")));
        RigProgram program = compile(g);
        Host host = run(program, "Run");
        assertEquals(1f, host.out(), EPS);
        assertEquals(0, host.worked, "the other side was not asked for");
        host = new Host();
        host.variables.setBool(LAYOUT.index("Flag"), false);
        RigVm.run(program, program.newMemory(), program.entry("Run"), host);
        assertEquals(5f, host.out(), EPS);
        assertEquals(1, host.worked);
    }

    @Test
    void aChoiceByANumberTakesTheFirstForANumberThatIsNoneOfThem() {
        RigGraphBuilder g = new RigGraphBuilder();
        var choice = g.select(RigType.FLOAT, 3)
                .in("index", g.getVariable("Which").out("value"))
                .set("0", 10f)
                .set("1", 11f)
                .set("2", 12f);
        g.event("Run").then(setOut(g, choice.out("result")));
        RigProgram program = compile(g);
        for (float[] expected : new float[][] {{0, 10}, {1, 11}, {2, 12}, {7, 10}, {-1, 10}}) {
            Host host = new Host();
            host.variables.setInt(LAYOUT.index("Which"), (int) expected[0]);
            RigVm.run(program, program.newMemory(), program.entry("Run"), host);
            assertEquals(expected[1], host.out(), EPS, "for " + expected[0]);
        }
    }

    // --------------------------------------------------------------------- a value that moves on each time

    private static float sum(Host host) {
        return host.variables.getFloat(LAYOUT.index("Sum"));
    }

    /**
     * A node that adds up what it is given is one tally however many blocks read it: read in the event's block, in a
     * side of a branch and after the branch, it has moved on once, and what it was given was worked out once.
     */
    @Test
    void aNodeThatMovesOnIsWorkedOutOnceARunWhoeverReadsIt() {
        RigGraphBuilder g = new RigGraphBuilder();
        var given = g.unit("test.worked").in("value", g.getVariable("In").out("value"));
        var tally = g.unit("test.tally").in("by", given.out("result"));
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run").then(setOut(g, tally.out("total"))).then(branch);
        branch.on("true", g.setVariable("Sum").in("value", tally.out("total")));
        branch.on(
                "completed",
                g.setVariable("Point")
                        .in(
                                "value",
                                g.unit("math.vector.make")
                                        .in("x", tally.out("total"))
                                        .out("result")));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        for (int run = 1; run <= 3; run++) {
            RigVm.run(program, memory, program.entry("Run"), host);
            assertEquals(2f * run, host.out(), EPS, "run " + run);
            assertEquals(2f * run, sum(host), EPS, "the side of the branch has the same answer");
            assertEquals(
                    2f * run,
                    host.variables.<Vector3f>get(LAYOUT.index("Point")).x,
                    EPS,
                    "and so has what follows the branch");
            assertEquals(run, host.worked, "what it is given is worked out when it is");
        }
    }

    /**
     * And it is the same tally when the first to read it is one side of a branch one run and the other side the
     * next: whichever block is reached first works it out.
     */
    @Test
    void aNodeThatMovesOnIsOneNodeToTheTwoSidesOfABranch() {
        RigGraphBuilder g = new RigGraphBuilder();
        var tally = g.unit("test.tally").set("by", 2f);
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run").then(branch);
        branch.on("true", setOut(g, tally.out("total")));
        branch.on("false", g.setVariable("Sum").in("value", tally.out("total")));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(2f, host.out(), EPS);
        host.variables.setBool(LAYOUT.index("Flag"), false);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(4f, sum(host), EPS, "the other side goes on from where the first left it");
        host.variables.setBool(LAYOUT.index("Flag"), true);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(6f, host.out(), EPS);
    }

    @Test
    void aNodeThatMovesOnDoesNotWhenNothingReadsIt() {
        RigGraphBuilder g = new RigGraphBuilder();
        var tally = g.unit("test.tally").set("by", 2f);
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run").then(branch);
        branch.on("true", setOut(g, tally.out("total")));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        host.variables.setBool(LAYOUT.index("Flag"), false);
        RigVm.run(program, memory, program.entry("Run"), host);
        RigVm.run(program, memory, program.entry("Run"), host);
        host.variables.setBool(LAYOUT.index("Flag"), true);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(2f, host.out(), EPS, "two runs went by without it");
    }

    /**
     * An event run from inside another is the same run: a tally both read has moved on once. Run by itself
     * afterwards, it is another run.
     */
    @Test
    void aNodeThatMovesOnIsWorkedOutOnceThroughTheEventsARunRuns() {
        RigGraphBuilder g = new RigGraphBuilder();
        var tally = g.unit("test.tally").set("by", 2f);
        g.event("Run").then(setOut(g, tally.out("total"))).then(g.invoke("Other"));
        g.event("Other").then(g.setVariable("Sum").in("value", tally.out("total")));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(2f, host.out(), EPS);
        assertEquals(2f, sum(host), EPS);
        RigVm.run(program, memory, program.entry("Other"), host);
        assertEquals(4f, sum(host), EPS);
    }

    /**
     * Inside a loop it is one tally a turn, each going its own way from run to run, and in a turn it is worked out
     * once: here it is read by the body's own block and again by a side of a branch in the body.
     */
    @Test
    void insideALoopANodeThatMovesOnIsOneATurnAndWorkedOutOnceInIt() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 3);
        var by = g.unit("math.float.add")
                .in(
                        "a",
                        g.unit("math.int.to_float")
                                .in("value", loop.out("index"))
                                .out("result"))
                .set("b", 1f);
        var tally = g.unit("test.tally").in("by", by.out("result"));
        var first = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", g.getVariable("Numbers").out("value"))
                .in("element", tally.out("total"));
        var second = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", g.getVariable("Numbers").out("value"))
                .in("element", tally.out("total"));
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run")
                .then(g.setVariable("Numbers")
                        .in("value", g.makeArray(RigType.FLOAT, 0).out("array")))
                .then(loop);
        loop.on("body", first)
                .then(g.setVariable("Numbers").in("value", first.out("array")))
                .then(branch);
        branch.on("true", second).then(g.setVariable("Numbers").in("value", second.out("array")));
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        RigVm.run(program, memory, program.entry("Run"), host);
        RigArray numbers = host.variables.get(LAYOUT.index("Numbers"));
        assertArrayEquals(new float[] {1f, 1f, 2f, 2f, 3f, 3f}, floats(numbers), EPS);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertArrayEquals(
                new float[] {2f, 2f, 4f, 4f, 6f, 6f},
                floats(host.variables.get(LAYOUT.index("Numbers"))),
                EPS,
                "each turn's tally went on from its own");
    }

    /**
     * Read in several loops, it is a tally of its own in each loop's each turn: two loops one after the other, and
     * a loop with another inside it, all number their turns from nothing, and none moves another's tally on.
     */
    @Test
    void aNodeThatMovesOnReadInSeveralLoopsIsItsOwnInEach() {
        RigGraphBuilder g = new RigGraphBuilder();
        var tally = g.unit("test.tally").set("by", 1f);
        var one = g.forLoop().set("count", 2);
        var other = g.forLoop().set("count", 2);
        var outer = g.forLoop().set("count", 2);
        var inner = g.forLoop().set("count", 2);
        g.event("Run")
                .then(g.setVariable("Numbers")
                        .in("value", g.makeArray(RigType.FLOAT, 0).out("array")))
                .then(one);
        one.on("body", appended(g, tally.out("total"))[0]);
        one.on("completed", other);
        other.on("body", appended(g, tally.out("total"))[0]);
        other.on("completed", outer);
        var inOuter = appended(g, tally.out("total"));
        outer.on("body", inOuter[0]);
        inOuter[1].then(inner);
        inner.on("body", appended(g, tally.out("total"))[0]);
        RigProgram program = compile(g);
        RigMemory memory = program.newMemory();
        Host host = new Host();
        for (int run = 1; run <= 3; run++) {
            RigVm.run(program, memory, program.entry("Run"), host);
            float[] expected = new float[10];
            Arrays.fill(expected, run);
            assertArrayEquals(expected, floats(host.variables.get(LAYOUT.index("Numbers"))), EPS, "run " + run);
        }
    }

    /** Steps that put a value on the end of the numbers: the first of them, to be run, and the last, to go on from. */
    private static RigGraphBuilder.Node[] appended(RigGraphBuilder g, RigGraphBuilder.Pin value) {
        var add = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", g.getVariable("Numbers").out("value"))
                .in("element", value);
        var store = g.setVariable("Numbers").in("value", add.out("array"));
        add.then(store);
        return new RigGraphBuilder.Node[] {add, store};
    }

    private static float[] floats(RigArray array) {
        float[] values = new float[array.size()];
        for (int k = 0; k < values.length; k++) {
            values[k] = array.getFloat(k);
        }
        return values;
    }

    // ------------------------------------------------------------------------------------------------- state

    @Test
    void aNodeThatRemembersHasItsOwnMemoryWhereItStandsAndForEachInstance() {
        RigGraphBuilder g = new RigGraphBuilder();
        var first = g.unit("test.counter");
        var second = g.unit("test.counter");
        // a sequence, so that the first counter has nothing after it and the other event runs it alone
        var steps = g.sequence(4);
        g.event("Run").then(steps);
        steps.on("0", first);
        steps.on("1", g.unit("test.trace").in("value", first.out("runs")));
        steps.on("2", second);
        steps.on("3", g.unit("test.trace").in("value", second.out("runs")));
        g.event("Other").then(first);
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        RigVm.run(program, memory, program.entry("Other"), host);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 1, 3, 2), host.trace, "the first node ran three times, in either event");
        assertEquals(List.of(1, 1), run(program, "Run").trace, "another instance starts from nothing");
    }

    @Test
    void insideALoopANodeRemembersForEachTurnSeparately() {
        RigGraphBuilder g = new RigGraphBuilder();
        var outer = g.forLoop().set("count", 2);
        var inner = g.forLoop().set("count", 2);
        var counter = g.unit("test.counter");
        g.event("Run").then(outer);
        outer.on("body", inner);
        inner.on("body", counter).then(g.unit("test.trace").in("value", counter.out("runs")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 1, 1, 1), host.trace, "four turns, four memories");
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 1, 1, 1, 2, 2, 2, 2), host.trace, "each turn's own, kept from run to run");
    }

    // --------------------------------------------------------------------------------------------- functions

    @Test
    void aFunctionIsCompiledIntoEachCallWithMemoryOfItsOwn() {
        RigGraphBuilder g = new RigGraphBuilder();
        var count = g.function("count", false).output("runs", RigType.INT);
        var counter = count.body.unit("test.counter");
        count.entry.then(counter).then(count.result);
        count.result.in("runs", counter.out("runs"));
        count.end();
        var first = g.call("count");
        var second = g.call("count");
        var steps = g.sequence(4);
        g.event("Run").then(steps);
        steps.on("0", first);
        steps.on("1", g.unit("test.trace").in("value", first.out("runs")));
        steps.on("2", second);
        steps.on("3", g.unit("test.trace").in("value", second.out("runs")));
        g.event("Other").then(first);
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        RigVm.run(program, memory, program.entry("Other"), host);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 1, 3, 2), host.trace);
    }

    @Test
    void aFunctionThatOnlyWorksValuesOutTakesItsInputsFromEachCall() {
        RigGraphBuilder g = new RigGraphBuilder();
        var twice = g.function("twice", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var doubled = twice.body
                .unit("math.float.multiply")
                .in("a", twice.entry.out("value"))
                .set("b", 2f);
        twice.result.in("result", doubled.out("result"));
        twice.end();
        var four = g.call("twice").in("value", g.getVariable("In").out("value"));
        var typed = g.call("twice").set("value", 21f);
        var sum = g.unit("math.float.add").in("a", four.out("result")).in("b", typed.out("result"));
        g.event("Run").then(setOut(g, sum.out("result")));
        assertEquals(46f, run(compile(g), "Run").out(), EPS);
    }

    @Test
    void aFunctionMayNotReachItself() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.function("again", false);
        loop.entry.then(loop.body.call("again")).then(loop.result);
        loop.end();
        var call = g.call("again");
        g.event("Run").then(call);
        List<RigCompiler.Message> errors = errors(g);
        assertEquals(call.id(), errors.get(0).node());
        assertTrue(errors.get(0).text().contains("reaches itself"), errors.toString());
    }

    // ------------------------------------------------------------------------------------------------ arrays

    @Test
    void anArrayIsAValueAndANodeThatChangesOneChangesItsOwnCopy() {
        RigGraphBuilder g = new RigGraphBuilder();
        // an array made each run from a variable and a constant; two nodes each add to it
        var made = g.makeArray(RigType.FLOAT, 2)
                .in("0", g.getVariable("In").out("value"))
                .set("1", 5f);
        var add = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", made.out("array"))
                .set("element", 9f);
        var other = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", made.out("array"))
                .set("element", 7f);
        var last = g.unit(RigArrayUnits.GET, RigType.FLOAT)
                .in("array", add.out("array"))
                .set("index", -1);
        var size = g.unit(RigArrayUnits.NUM, RigType.FLOAT).in("array", add.out("array"));
        var otherSize = g.unit(RigArrayUnits.NUM, RigType.FLOAT).in("array", other.out("array"));
        var madeSize = g.unit(RigArrayUnits.NUM, RigType.FLOAT).in("array", made.out("array"));
        g.event("Run")
                .then(add)
                .then(other)
                .then(setOut(g, last.out("element")))
                .then(g.setVariable("Count").in("value", size.out("result")))
                .then(g.unit("test.trace").in("value", otherSize.out("result")))
                .then(g.unit("test.trace").in("value", madeSize.out("result")))
                .then(g.setVariable("Numbers").in("value", add.out("array")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        for (int i = 0; i < 3; i++) {
            host.trace.clear();
            RigVm.run(program, memory, program.entry("Run"), host);
            assertEquals(9f, host.out(), EPS);
            assertEquals(3, host.count(), "run " + i + ": its own copy with one more, not growing run to run");
            assertEquals(
                    List.of(3, 2),
                    host.trace,
                    "the other node's copy has its own one more, and the array both were handed is as it was");
        }
        RigArray kept = host.variables.get(LAYOUT.index("Numbers"));
        assertEquals(3, kept.size());
        assertEquals(2f, kept.getFloat(0), EPS);
        assertEquals(9f, kept.getFloat(2), EPS);
    }

    /**
     * A node that changes a value is reached down either side of a branch, and its result is read after: whichever
     * side ran, the reader has that side's result, because the node's result is in one place of its own.
     */
    @Test
    void aNodeReachedDownTwoPathsGivesItsResultInOnePlace() {
        RigGraphBuilder g = new RigGraphBuilder();
        var made = g.makeArray(RigType.FLOAT, 1).in("0", g.getVariable("In").out("value"));
        var add = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", made.out("array"))
                .in("element", g.getVariable("Sum").out("value"));
        var last = g.unit(RigArrayUnits.GET, RigType.FLOAT)
                .in("array", add.out("array"))
                .set("index", -1);
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run").then(branch);
        branch.on("true", g.setVariable("Sum").set("value", 10f)).then(add);
        branch.on("false", g.setVariable("Sum").set("value", 20f)).then(add);
        branch.on("completed", setOut(g, last.out("element")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(10f, host.out(), EPS);
        host.variables.setBool(LAYOUT.index("Flag"), false);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(20f, host.out(), EPS);
        host.variables.setBool(LAYOUT.index("Flag"), true);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(10f, host.out(), EPS, "and back: not what the other side left");
    }

    @Test
    void aConstantArrayChangedByANodeIsCopiedForItEachRun() {
        RigGraphBuilder g = new RigGraphBuilder();
        var constant = g.arrayOf(RigType.FLOAT, 1f, 2f);
        var add = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", constant.out("array"))
                .set("element", 3f);
        var size = g.unit(RigArrayUnits.NUM, RigType.FLOAT).in("array", add.out("array"));
        var untouched = g.unit(RigArrayUnits.NUM, RigType.FLOAT).in("array", constant.out("array"));
        g.event("Run")
                .then(add)
                .then(g.setVariable("Count").in("value", size.out("result")))
                .then(g.unit("test.trace").in("value", untouched.out("result")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(3, host.count(), "three each run: the constant itself is never added to");
        assertEquals(List.of(2, 2), host.trace);
    }

    // --------------------------------------------------------------------------------- what is wrong with a graph

    /**
     * A wire or a typed value that goes to a pin the node has not got would otherwise be dropped, and the node run
     * on the pin's default with nothing to say why.
     */
    @Test
    void aPinANodeHasNotGotIsSaidAndNotLetGo() {
        RigGraphBuilder g = new RigGraphBuilder();
        var sum = g.unit("math.float.add").in("a", g.getVariable("In").out("value"));
        var misnamed = g.unit("math.float.negate").in("number", sum.out("result"));
        g.event("Run").then(setOut(g, misnamed.out("result")));
        List<RigCompiler.Message> errors = errors(g);
        assertEquals(misnamed.id(), errors.get(0).node());
        assertTrue(errors.get(0).text().contains("number"), errors.toString());

        g = new RigGraphBuilder();
        var typed = g.unit("math.float.add").set("c", 2f);
        g.event("Run").then(setOut(g, typed.out("result")));
        errors = errors(g);
        assertEquals(typed.id(), errors.get(0).node());
        assertTrue(errors.get(0).text().contains("the pin c"), errors.toString());

        // and the nodes that are the graph's own: a loop has a count, not a number of turns
        g = new RigGraphBuilder();
        var loop = g.forLoop().set("turns", 3);
        g.event("Run").then(loop);
        assertEquals(loop.id(), errors(g).get(0).node());

        // an output is not a pin to wire to
        g = new RigGraphBuilder();
        var backwards =
                g.unit("math.float.add").in("result", g.getVariable("In").out("value"));
        g.event("Run").then(setOut(g, backwards.out("result")));
        assertEquals(backwards.id(), errors(g).get(0).node());
    }

    @Test
    void whatIsWrongWithAGraphIsSaidWithTheNodeItIsAbout() {
        RigGraphBuilder g = new RigGraphBuilder();
        var unknown = g.unit("no.such.node");
        g.event("Run").then(unknown);
        assertEquals(unknown.id(), errors(g).get(0).node());

        g = new RigGraphBuilder();
        var wrong = g.unit("math.float.add").in("a", g.unit("math.vector.make").out("result"));
        g.event("Run").then(setOut(g, wrong.out("result")));
        List<RigCompiler.Message> errors = errors(g);
        assertEquals(wrong.id(), errors.get(0).node());
        assertTrue(
                errors.get(0).text().contains("vector3") && errors.get(0).text().contains("float"), errors.toString());

        g = new RigGraphBuilder();
        var typed = g.unit("math.float.add").set("a", "not a number");
        g.event("Run").then(setOut(g, typed.out("result")));
        assertEquals(typed.id(), errors(g).get(0).node());

        g = new RigGraphBuilder();
        var stray = g.breakLoop();
        g.event("Run").then(stray);
        assertEquals(stray.id(), errors(g).get(0).node());

        g = new RigGraphBuilder();
        var missing = g.setVariable("Nowhere").set("value", 1f);
        g.event("Run").then(missing);
        assertEquals(missing.id(), errors(g).get(0).node());

        g = new RigGraphBuilder();
        var asStep = g.unit("math.float.add");
        g.event("Run").then(asStep);
        assertEquals(asStep.id(), errors(g).get(0).node(), "a node that only gives values is no step");

        g = new RigGraphBuilder();
        g.event("Run");
        g.event("Run");
        assertTrue(errors(g).get(0).text().contains("two events"));
    }

    @Test
    void aValueThatDependsOnItselfAndExecutionThatComesBackRoundAreRefused() {
        RigGraphBuilder g = new RigGraphBuilder();
        var a = g.unit("math.float.add");
        var b = g.unit("math.float.add").in("a", a.out("result"));
        a.in("a", b.out("result"));
        g.event("Run").then(setOut(g, a.out("result")));
        assertTrue(errors(g).get(0).text().contains("depends on itself"));

        g = new RigGraphBuilder();
        var first = trace(g, 1);
        var second = trace(g, 2);
        g.event("Run").then(first).then(second).then(first);
        assertTrue(errors(g).get(0).text().contains("comes back round"));
    }

    @Test
    void aStepNoEventReachesIsWarnedOfAndTheGraphStillCompiles() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event("Run").then(trace(g, 1));
        var stray = trace(g, 2);
        RigCompiler.Result result =
                RigCompiler.compile(g.build(), new RigCompiler.Settings(LAYOUT, Host.class, 10_000));
        assertTrue(result.ok());
        assertEquals(1, result.messages().size());
        assertEquals(stray.id(), result.messages().get(0).node());
        assertFalse(result.messages().get(0).error());
    }

    @Test
    void aGraphRunInNothingCanUseNoNodeThatAsksForSomething() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event("Run").then(trace(g, 1));
        RigCompiler.Result result = RigCompiler.compile(g.build(), RigCompiler.Settings.NONE);
        assertFalse(result.ok());
        assertTrue(
                result.errors().get(0).text().contains("Host"),
                result.messages().toString());
    }

    // ------------------------------------------------------------------------------------------ while it runs

    @Test
    void aLoopThatWouldNotEndIsStopped() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 2_000_000);
        g.event("Run").then(loop);
        loop.on("body", g.setVariable("Count").in("value", loop.out("index")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigVmException stopped = assertThrows(
                RigVmException.class, () -> RigVm.run(program, program.newMemory(), program.entry("Run"), host));
        assertEquals(loop.id(), program.instructionNode(stopped.instruction()), "and says which node's loop");
        assertEquals(10_000, host.count(), "after the ten thousand times round it was allowed");
    }

    @Test
    void whatANodeThrowsComesOutOfTheRunSayingWhichNode() {
        RigGraphBuilder g = new RigGraphBuilder();
        var failing = g.unit("test.fail");
        // inside an event another one runs: the node is still the one named
        g.event("Run").then(trace(g, 1)).then(g.invoke("Inner")).then(trace(g, 3));
        g.event("Inner").then(trace(g, 2)).then(failing);
        RigProgram program = compile(g);
        Host host = new Host();
        RigVmException stopped = assertThrows(
                RigVmException.class, () -> RigVm.run(program, program.newMemory(), program.entry("Run"), host));
        assertEquals(List.of(1, 2), host.trace);
        assertEquals(failing.id(), stopped.node());
        assertInstanceOf(IllegalStateException.class, stopped.getCause());
        assertTrue(stopped.getMessage().contains("test.fail")
                && stopped.getMessage().contains("on purpose"));
    }

    @Test
    void aWatchedRunCountsItsInstructionsAndStopsWhereItIsToldTo() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 3);
        var inside = g.unit("test.trace").in("value", loop.out("index"));
        g.event("Run").then(trace(g, 100)).then(loop);
        loop.on("body", inside);
        loop.on("completed", trace(g, 200));
        RigProgram program = compile(g);
        int at = -1;
        for (int pc = 0; pc < program.instructionCount(); pc++) {
            if (program.instructionNode(pc) == inside.id()
                    && program.instructionLabel(pc).equals("test.trace")) {
                at = pc;
            }
        }
        assertTrue(at >= 0, program.dump());

        RigVmDebug debug = new RigVmDebug(program);
        Host host = new Host();
        assertFalse(RigVm.runDebug(program, program.newMemory(), program.entry("Run"), host, debug));
        assertEquals(List.of(100, 0, 1, 2, 200), host.trace, "watched, a run does what it does unwatched");
        assertEquals(3, debug.visits[at]);

        // stop after the node has run for the second time: two turns done, the third not begun
        debug.haltAfter = at;
        debug.haltAfterVisits = 1;
        debug.beginFrame();
        host = new Host();
        assertTrue(RigVm.runDebug(program, program.newMemory(), program.entry("Run"), host, debug));
        assertEquals(List.of(100, 0, 1), host.trace);
        assertEquals(at, debug.haltedAfter());
        assertTrue(debug.nextInstruction() >= 0, "and it would have gone on");
        // and the next frame's run stops in the same place
        debug.beginFrame();
        host = new Host();
        assertTrue(RigVm.runDebug(program, program.newMemory(), program.entry("Run"), host, debug));
        assertEquals(List.of(100, 0, 1), host.trace);

        // by a count of instructions: one fewer is one instruction less far
        long ranTo = debug.executed();
        debug.haltAfter = -1;
        debug.haltAfterInstructions = ranTo - 1;
        debug.beginFrame();
        host = new Host();
        assertTrue(RigVm.runDebug(program, program.newMemory(), program.entry("Run"), host, debug));
        assertEquals(List.of(100, 0), host.trace, "the node's second run is the instruction not run");
        assertEquals(ranTo - 1, debug.executed());

        // on leaving a set of instructions: after the node's own, the first time
        debug.haltAfterInstructions = -1;
        boolean[] own = new boolean[program.instructionCount()];
        own[at] = true;
        debug.haltLeaving = own;
        debug.beginFrame();
        host = new Host();
        assertTrue(RigVm.runDebug(program, program.newMemory(), program.entry("Run"), host, debug));
        assertEquals(List.of(100, 0), host.trace);
        assertEquals(at, debug.haltedAfter());

        // after the event's last instruction: the run is over, and is stopped all the same, so that whoever runs
        // several events in a frame runs none after it
        int last = -1;
        for (int pc = 0; pc < program.instructionCount(); pc++) {
            if (program.isReturn(pc)) {
                last = pc;
            }
        }
        debug.haltLeaving = null;
        debug.haltAfter = last;
        debug.haltAfterVisits = 0;
        debug.beginFrame();
        host = new Host();
        assertTrue(RigVm.runDebug(program, program.newMemory(), program.entry("Run"), host, debug));
        assertEquals(List.of(100, 0, 1, 2, 200), host.trace, "all of it ran");
        assertEquals(-1, debug.nextInstruction(), "and there was nothing to go on to");
    }

    // ------------------------------------------------------------------------------------------------- cost

    /**
     * A graph of a size a rig's is: a loop over six, each turn a few dozen nodes of numbers, vectors and a node that
     * remembers. A run of it allocates nothing, and the time an instruction takes is printed for the record.
     */
    @Test
    void aRunAllocatesNothingAndAnInstructionTakesNanoseconds() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 6);
        g.event("Run").then(loop);
        var in = g.getVariable("In");
        var index = g.unit("math.int.to_float").in("value", loop.out("index"));
        RigGraphBuilder.Pin number = in.out("value");
        RigGraphBuilder.Pin vector = g.unit("math.vector.make")
                .in("x", number)
                .in("y", index.out("result"))
                .set("z", 1f)
                .out("result");
        for (int k = 0; k < 12; k++) {
            var scaled = g.unit("math.vector.scale").in("value", vector).in("factor", number);
            var added = g.unit("math.vector.add").in("a", scaled.out("result")).in("b", vector);
            var length = g.unit("math.vector.length").in("value", added.out("result"));
            var kept =
                    g.unit("math.float.clamp").in("value", length.out("result")).set("maximum", 3f);
            number = g.unit("math.float.lerp")
                    .in("a", number)
                    .in("b", kept.out("result"))
                    .set("t", 0.25f)
                    .out("result");
            vector = g.unit("math.vector.normalize")
                    .in("value", added.out("result"))
                    .out("result");
        }
        var eased = g.unit("test.ease").in("target", number);
        var sum = g.unit("math.float.add")
                .in("a", g.getVariable("Sum").out("value"))
                .in("b", eased.out("value"));
        loop.on("body", eased).then(g.setVariable("Sum").in("value", sum.out("result")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        int entry = program.entry("Run");

        RigVmDebug debug = new RigVmDebug(program);
        RigVm.runDebug(program, memory, entry, host, debug);
        long perRun = 0;
        for (long visits : debug.visits) {
            perRun += visits;
        }

        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        // Long enough for the loop to have been compiled as far as it will be: the thread is charged a few
        // kilobytes once, the first time some of it is, and run on its own this test comes to that inside the
        // runs that are measured.
        for (int i = 0; i < 4000; i++) {
            RigVm.run(program, memory, entry, host);
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 2000; i++) {
            RigVm.run(program, memory, entry, host);
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 4_000, "allocated " + allocated + " bytes over 2000 runs, once warmed up");

        for (int i = 0; i < 30_000; i++) {
            RigVm.run(program, memory, entry, host);
        }
        int runs = 50_000;
        long started = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            RigVm.run(program, memory, entry, host);
        }
        double nanos = (System.nanoTime() - started) / (double) runs;
        System.out.printf(
                "[rig vm] %d instructions a run, %.0f ns a run, %.2f ns an instruction%n",
                perRun, nanos, nanos / perRun);
        assertTrue(Float.isFinite(host.variables.getFloat(LAYOUT.index("Sum"))));
        assertTrue(nanos / perRun < 100, "an instruction took " + nanos / perRun + " ns");
    }

    // ----------------------------------------------------------------- what the review of this batch turned up

    @Test
    void anEventThatWouldRunItselfIsRefused() {
        RigGraphBuilder g = new RigGraphBuilder();
        var again = g.invoke("Run");
        g.event("Run").then(trace(g, 1)).then(again);
        List<RigCompiler.Message> errors = errors(g);
        assertEquals(again.id(), errors.get(0).node());
        assertTrue(errors.get(0).text().contains("inside itself"), errors.toString());

        // by way of another, and behind a branch that might never be taken: refused all the same
        g = new RigGraphBuilder();
        var branch = g.branch().in("condition", g.getVariable("Flag").out("value"));
        g.event("Run").then(branch);
        branch.on("true", g.invoke("Other"));
        g.event("Other").then(g.invoke("Run"));
        assertTrue(errors(g).get(0).text().contains("inside itself"));

        // one event run by two others, and one run twice, is nothing of the kind
        g = new RigGraphBuilder();
        g.event("Run").then(g.invoke("Shared")).then(g.invoke("Other")).then(g.invoke("Shared"));
        g.event("Other").then(g.invoke("Shared"));
        g.event("Shared").then(trace(g, 7));
        assertEquals(List.of(7, 7, 7), run(compile(g), "Run").trace);
    }

    /**
     * A function's body goes this way or that, and comes to its return down one side only: the step after the call
     * runs either way, and once.
     */
    @Test
    void whatFollowsACallRunsOnceHoweverTheFunctionsBodyWent() {
        RigGraphBuilder g = new RigGraphBuilder();
        var oneSide = g.function("one_side", false).input("flag", RigType.BOOL);
        var inside = oneSide.body.branch().in("condition", oneSide.entry.out("flag"));
        oneSide.entry.then(inside);
        inside.on("true", trace(oneSide.body, 1)).then(oneSide.result);
        // the other side does something and ends there, with no wire to the return
        inside.on("false", trace(oneSide.body, 2));
        oneSide.end();

        var bothSides = g.function("both", false);
        var steps = bothSides.body.sequence(2);
        bothSides.entry.then(steps);
        steps.on("0", trace(bothSides.body, 3)).then(bothSides.result);
        steps.on("1", trace(bothSides.body, 4)).then(bothSides.result);
        bothSides.end();

        var unwired = g.function("unwired", false);
        unwired.end();

        g.event("Run")
                .then(g.call("one_side").in("flag", g.getVariable("Flag").out("value")))
                .then(trace(g, 10))
                .then(g.call("both"))
                .then(trace(g, 20))
                .then(g.call("unwired"))
                .then(trace(g, 30));
        RigProgram program = compile(g);
        assertEquals(List.of(1, 10, 3, 4, 20, 30), run(program, "Run").trace);
        Host host = new Host();
        host.variables.setBool(LAYOUT.index("Flag"), false);
        RigVm.run(program, program.newMemory(), program.entry("Run"), host);
        assertEquals(List.of(2, 10, 3, 4, 20, 30), host.trace);
    }

    @Test
    void whatIsTypedOnAFunctionsReturnIsWhatItGives() {
        RigGraphBuilder g = new RigGraphBuilder();
        var fixed = g.function("fixed", true).output("number", RigType.FLOAT).output("ok", RigType.BOOL);
        fixed.result.set("number", 4.5f).set("ok", true);
        fixed.end();
        var call = g.call("fixed");
        var chosen = g.ifElse(RigType.FLOAT)
                .in("condition", call.out("ok"))
                .in("true", call.out("number"))
                .set("false", -1f);
        g.event("Run").then(setOut(g, chosen.out("result")));
        assertEquals(4.5f, run(compile(g), "Run").out(), EPS);
    }

    /**
     * A loop inside a loop whose count is another each time round, with a node inside that remembers: every turn of
     * the two has a memory of its own, and none is shared between two turns.
     */
    @Test
    void turnsOfALoopWhoseCountChangesInsideAnotherEachHaveTheirOwnMemory() {
        RigGraphBuilder g = new RigGraphBuilder();
        var outer = g.forLoop().set("count", 3);
        // five turns, then two, then four
        var turns = g.select(RigType.INT, 3)
                .in("index", outer.out("index"))
                .set("0", 5)
                .set("1", 2)
                .set("2", 4);
        var inner = g.forLoop().in("count", turns.out("result"));
        var counter = g.unit("test.counter");
        g.event("Run").then(outer);
        outer.on("body", inner);
        inner.on("body", counter).then(g.unit("test.trace").in("value", counter.out("runs")));
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(java.util.Collections.nCopies(11, 1), host.trace, "eleven turns, each its first");
        host.trace.clear();
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(java.util.Collections.nCopies(11, 2), host.trace, "and each its second, the next run");
    }

    @Test
    void aLoopLeftEarlyDoesNotLeaveTheTurnsAfterItSharingMemory() {
        RigGraphBuilder g = new RigGraphBuilder();
        var outer = g.forLoop().set("count", 3);
        var inner = g.forLoop().set("count", 1000);
        var counter = g.unit("test.counter");
        // each time round, the inner loop is left on its second turn
        var leave = g.branch()
                .in(
                        "condition",
                        g.unit(RigGenericUnits.EQUALS, RigType.INT)
                                .in("a", inner.out("index"))
                                .set("b", 1)
                                .out("result"));
        g.event("Run").then(outer);
        outer.on("body", inner);
        inner.on("body", counter)
                .then(g.unit("test.trace").in("value", counter.out("runs")))
                .then(leave);
        leave.on("true", g.breakLoop());
        RigProgram program = compile(g);
        Host host = new Host();
        RigMemory memory = program.newMemory();
        RigVm.run(program, memory, program.entry("Run"), host);
        RigVm.run(program, memory, program.entry("Run"), host);
        assertEquals(List.of(1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2), host.trace);
    }

    @Test
    void aGraphThatIsNotOneSaysSoAndDoesNotThrow() {
        java.util.ArrayList<RigGraph.Node> nodes = new java.util.ArrayList<>();
        nodes.add(new RigGraph.Node(0, "event", "Run", List.of(), 0, java.util.Map.of()));
        nodes.add(new RigGraph.Node(1, null, "", List.of(), 0, java.util.Map.of()));
        RigGraph graph = new RigGraph(nodes, List.of(new RigGraph.Link(0, "then", 1, "execute")), java.util.Map.of());
        RigCompiler.Result result = RigCompiler.compile(graph, new RigCompiler.Settings(LAYOUT, Host.class, 100));
        assertFalse(result.ok());
        assertTrue(
                result.errors().get(0).text().contains("could not be compiled"),
                result.messages().toString());

        // an enum named by a saved graph that is no enum at all: not a type, and the class is not so much as run
        assertNull(RigType.byId("enum:" + NotAnEnum.class.getName()));
        assertFalse(notAnEnumWasRun, "naming a class did not run it");
        assertNull(RigType.byId("enum:no.such.Class"));
    }

    /**
     * Something wrong inside a function is said of the node it is wrong at, in the function's own body, as well as
     * of the node of the graph that calls the function: an editor shows a function's body as a graph of its own,
     * and a complaint that only names the call leaves the author looking for it.
     */
    @Test
    void whatIsWrongInsideAFunctionIsSaidOfTheNodeInTheFunction() {
        RigGraphBuilder g = new RigGraphBuilder();
        var inner = g.function("inner", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var misnamed = inner.body.unit("math.float.negate").in("number", inner.entry.out("value"));
        inner.result.in("result", misnamed.out("result"));
        inner.end();
        var outer = g.function("outer", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        outer.result.in(
                "result",
                outer.body.call("inner").in("value", outer.entry.out("value")).out("result"));
        outer.end();
        var call = g.call("outer").in("value", g.getVariable("In").out("value"));
        g.event("Run").then(setOut(g, call.out("result")));

        RigCompiler.Message said = errors(g).get(0);
        assertTrue(said.text().contains("number"), said.toString());
        assertEquals(call.id(), said.node(), "of the node of the graph itself that leads to it");
        assertEquals("inner", said.function(), "and of the function it is in, the innermost");
        assertEquals(misnamed.id(), said.inner(), "at the node it is, in that function's body");

        // in the graph itself there is no function, and the two nodes are the one
        g = new RigGraphBuilder();
        var plain = g.unit("math.float.negate").in("number", g.getVariable("In").out("value"));
        g.event("Run").then(setOut(g, plain.out("result")));
        said = errors(g).get(0);
        assertEquals("", said.function());
        assertEquals(plain.id(), said.node());
        assertEquals(plain.id(), said.inner());
    }

    private static boolean notAnEnumWasRun;

    static final class NotAnEnum {
        static {
            notAnEnumWasRun = true;
        }
    }
}
