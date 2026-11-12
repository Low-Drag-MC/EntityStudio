package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.constant;
import static com.lowdragmc.entitystudio.test.gametest.ScriptMembersGameTest.inputs;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.IOptionBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>A parameter drawn as more than one pin</b> (doc 47 §13.3, {@link PinExpansion}) — through the member nodes every
 * function is placed as, on a type of this test's own, so what is asserted is the framework and nothing a gameplay type
 * adds: where the pins stand, what a new choice redraws, what a save keeps, and what the call is handed.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PinExpansionGameTest {

    private PinExpansionGameTest() {}

    /** What the test's expansion puts together: the choice and each pin's value, in words. */
    public record Sized(String text) {}

    /** Whether the expansion can read a choice here — off, as a class that has not loaded on this side. */
    private static volatile boolean readable = true;

    /** {@code box} is a width and a height, {@code ball} a radius, anything else nothing. */
    private static List<String> namesOf(@Nullable Object choice) {
        return switch (String.valueOf(choice)) {
            case "box" -> List.of("width", "height");
            case "ball" -> List.of("radius");
            default -> List.of();
        };
    }

    private static final PinExpansion<Sized> SIZED = new PinExpansion<>() {
        @Override
        public TypeHandle optionType() {
            return TypeHandles.STRING;
        }

        @Override
        public void defineOption(IOptionBuilder<?> option, MemberParam param, Component label) {
            option.withDefaultValue("box");
        }

        @Override
        @Nullable
        public List<Pin> pins(@Nullable Object choice) {
            if (!readable) {
                return null;
            }
            return namesOf(choice).stream()
                    .map(name -> new Pin(name, TypeHandles.FLOAT, Component.literal(name.toUpperCase()), null, 1f))
                    .toList();
        }

        @Override
        public Sized assemble(@Nullable Object choice, Values values) {
            StringBuilder text = new StringBuilder(String.valueOf(choice));
            for (String name : namesOf(choice)) {
                text.append(' ')
                        .append(name)
                        .append('=')
                        .append(values.get(name))
                        .append(values.isWired(name) ? "*" : "");
            }
            return new Sized(text.toString());
        }
    };

    static {
        PinExpansions.register(Sized.class, SIZED);
    }

    /** Two expanding parameters between plain ones. */
    @ScriptClass(category = "es_test")
    public static final class Shapes {

        private Shapes() {}

        /**
         * Its arguments, joined in order.
         *
         * @param before the first word
         * @param first  a size
         * @param middle a number between the two
         * @param second another size
         * @param after  the last word
         */
        @ScriptCallable
        public static String describe(String before, Sized first, int middle, Sized second, String after) {
            return before + "|" + (first == null ? "null" : first.text()) + "|" + middle + "|"
                    + (second == null ? "null" : second.text()) + "|" + after;
        }

        /** Three — something to wire in. */
        @ScriptCallable(pure = true)
        public static float three() {
            return 3f;
        }

        /**
         * A size, and a height of its own — a name a box's expansion has too.
         *
         * @param shape  a size
         * @param height a height
         */
        @ScriptCallable
        public static String sizedWithHeight(Sized shape, float height) {
            return (shape == null ? "null" : shape.text()) + "|" + height;
        }
    }

    /**
     * ⭐ <b>An expanded pin named as one of the function's own parameters is left out</b> — Unreal's
     * {@code CreatePinsForClass} skips a property whose name the node already has a pin of — and what it would have
     * carried is what the expansion has no pin for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExpandedPinNamedAsTheFunctionsOwnParameterIsLeftOut(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel node = GraphAuthoring.addFunction(model, Shapes.class, "sizedWithHeight", new Vector2f());
        List<String> pins = new ArrayList<>();
        for (var port : node.getInputsByDisplayOrder()) {
            pins.add(port.getPortId());
        }
        assertEq(
                helper,
                "the box's width, and the function's own height alone",
                List.of("trigger", PinExpansions.pinId("shape", "width"), "height"),
                pins);
        helper.succeed();
    }

    private static final String DESCRIBE = ScriptMembers.ref(Shapes.class, "describe");

    private static NodeModel describe(CustomGraphModelImpl model) {
        return GraphAuthoring.addFunction(model, Shapes.class, "describe", new Vector2f());
    }

    private static NodeOption optionOf(NodeModel node, String id) {
        for (NodeOption option : node.getNodeOptions()) {
            if (option.id.equals(id)) {
                return option;
            }
        }
        throw new IllegalArgumentException("no option " + id);
    }

    @Nullable
    private static Object option(NodeModel node, String id) {
        return node.getInputConstantsById()
                .get(optionOf(node, id).portModel.getUniqueName())
                .getValue();
    }

    /**
     * ⭐ An expanding parameter is drawn as the pins its choice gives, where it stands — between the plain parameters
     * either side, each pin under the parameter's name — with its choice as an option named for it, and two of them
     * each keep their own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExpandingParameterIsDrawnWhereItStands(GameTestHelper helper) {
        NodeModel node = describe(new EsScriptGraph().graphModel);
        GraphAuthoring.setOption(node, "second", "ball");
        assertEq(
                helper,
                "each expansion's pins where its parameter stands",
                List.of("trigger", "before", "first/width", "first/height", "middle", "second/radius", "after"),
                inputs(node));
        assertEq(
                helper,
                "the choice is an option named for the parameter, starting where the expansion says",
                "box",
                option(node, "first"));
        assertEq(
                helper,
                "labelled as the parameter is",
                "First",
                optionOf(node, "first").portModel.getTitle().getString());
        assertEq(
                helper,
                "a pin is labelled as the expansion says, without the parameter's name",
                "WIDTH",
                GraphAuthoring.port(node, "first/width", true).getTitle().getString());
        assertEq(helper, "and starts where it says", 1f, constant(node, "first/width"));
        helper.succeed();
    }

    /** ⭐ A new choice redraws its own parameter's pins and leaves the other's, and what was typed into them. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNewChoiceRedrawsOnlyItsOwnPins(GameTestHelper helper) {
        NodeModel node = describe(new EsScriptGraph().graphModel);
        GraphAuthoring.setOption(node, "second", "ball");
        GraphAuthoring.setInputConstant(node, "second/radius", 2f);
        GraphAuthoring.setOption(node, "first", "ball");
        assertEq(
                helper,
                "the first is a radius now",
                List.of("trigger", "before", "first/radius", "middle", "second/radius", "after"),
                inputs(node));
        assertEq(helper, "the second kept what was typed into it", 2f, constant(node, "second/radius"));
        GraphAuthoring.setOption(node, "first", "nothing");
        assertEq(
                helper,
                "a choice with no pins leaves none",
                List.of("trigger", "before", "middle", "second/radius", "after"),
                inputs(node));
        helper.succeed();
    }

    /** A script that describes a box 4 wide and 3 high — the height wired — and a ball of radius 2, and keeps it. */
    private static CompoundTag describing() {
        return ScriptMembersGameTest.script(chain -> {
            NodeModel node =
                    chain.then(GraphAuthoring.addFunction(chain.model, Shapes.class, "describe", chain.next()));
            GraphAuthoring.setOption(node, "second", "ball");
            GraphAuthoring.setInputConstant(node, "before", "a");
            GraphAuthoring.setInputConstant(node, "first/width", 4f);
            GraphAuthoring.wire(
                    chain.model, chain.pure(Shapes.class, "three"), MemberNodes.RESULT, node, "first/height");
            GraphAuthoring.setInputConstant(node, "middle", 7);
            GraphAuthoring.setInputConstant(node, "second/radius", 2f);
            GraphAuthoring.setInputConstant(node, "after", "z");
            chain.keep("text", node, MemberNodes.RESULT);
        });
    }

    private static final String DESCRIBED = "a|box width=4.0 height=3.0*|7|ball radius=2.0|z";

    /** ⭐ The call is handed what the expansion puts together from the choice and the pins — wired or typed in. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExpandedArgumentIsPutTogetherFromItsPins(GameTestHelper helper) {
        var run = ScriptMembersGameTest.run(helper, describing());
        assertEq(helper, "every argument, in order", DESCRIBED, run.read("text"));
        helper.succeed();
    }

    /** ⭐ A saved node comes back with its choices, the pins they gave, what was typed into them and the wire. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedNodeComesBackWithItsChoices(GameTestHelper helper) {
        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), describing());
        NodeModel node = GraphAuthoring.require(loaded.graphModel, MemberNodes.CallFunction.class);
        assertEq(helper, "the choices", List.of("box", "ball"), List.of(option(node, "first"), option(node, "second")));
        assertEq(
                helper,
                "the pins they gave",
                List.of("trigger", "before", "first/width", "first/height", "middle", "second/radius", "after"),
                inputs(node));
        assertEq(
                helper,
                "what was typed in",
                List.of(4f, 2f),
                List.of(constant(node, "first/width"), constant(node, "second/radius")));
        assertTrue(
                helper,
                "and the wire",
                !GraphAuthoring.port(node, "first/height", true)
                        .getConnectedWires()
                        .isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ A choice that cannot be read where the graph loads — what it names has not loaded on this side — keeps the pins it
     * was saved with, their values and wires, writes them down again when saved, and the call is still put together.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChoiceThatCannotBeReadKeepsItsSavedPins(GameTestHelper helper) {
        CompoundTag script = describing();
        readable = false;
        try {
            EsScriptGraph loaded = new EsScriptGraph();
            loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script);
            NodeModel node = GraphAuthoring.require(loaded.graphModel, MemberNodes.CallFunction.class);
            assertEq(
                    helper,
                    "the pins it was saved with",
                    List.of("trigger", "before", "first/width", "first/height", "middle", "second/radius", "after"),
                    inputs(node));
            assertEq(helper, "with what was typed in", 4f, constant(node, "first/width"));
            assertTrue(
                    helper,
                    "and the wire",
                    !GraphAuthoring.port(node, "first/height", true)
                            .getConnectedWires()
                            .isEmpty());

            EsScriptGraph again = new EsScriptGraph();
            again.graphModel.deserializeNBT(
                    Platform.getFrozenRegistry(), loaded.graphModel.serializeNBT(Platform.getFrozenRegistry()));
            assertEq(
                    helper,
                    "saved again, they are written down again",
                    inputs(node),
                    inputs(GraphAuthoring.require(again.graphModel, MemberNodes.CallFunction.class)));

            var run = ScriptMembersGameTest.run(helper, script);
            assertEq(helper, "the call is put together all the same", DESCRIBED, run.read("text"));
        } finally {
            readable = true;
        }
        helper.succeed();
    }

    /** ⭐ A node whose function is gone keeps its choices with its pins, ready to be pointed at another. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMissingFunctionKeepsItsChoices(GameTestHelper helper) {
        CompoundTag script = describing();
        ScriptMembersGameTest.rename(script, DESCRIBE, ScriptMembers.ref(Shapes.class, "vanished"));
        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script);
        NodeModel node = GraphAuthoring.require(loaded.graphModel, MemberNodes.CallFunction.class);
        assertEq(
                helper,
                "its pins",
                List.of("trigger", "before", "first/width", "first/height", "middle", "second/radius", "after"),
                inputs(node));
        assertEq(
                helper,
                "and its choices",
                List.of("box", "ball"),
                List.of(option(node, "first"), option(node, "second")));

        EsScriptGraph again = new EsScriptGraph();
        again.graphModel.deserializeNBT(
                Platform.getFrozenRegistry(), loaded.graphModel.serializeNBT(Platform.getFrozenRegistry()));
        NodeModel reloaded = GraphAuthoring.require(again.graphModel, MemberNodes.CallFunction.class);
        assertEq(
                helper,
                "saved again, still",
                List.of("box", "ball"),
                List.of(option(reloaded, "first"), option(reloaded, "second")));
        helper.succeed();
    }
}
