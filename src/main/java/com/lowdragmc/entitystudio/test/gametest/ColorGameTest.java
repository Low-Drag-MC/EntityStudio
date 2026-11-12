package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.rpc.EsRpcArgTypes;
import com.lowdragmc.entitystudio.runtime.rpc.RpcArgHandles;
import com.lowdragmc.entitystudio.runtime.script.ColorLibrary;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinTypes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * <b>A script's colour is Unreal's {@code FLinearColor}</b> (doc 49): its own pin on LDLib2's colour handle, the colour
 * maths of {@code Math|Color} on it, the conversion nodes a wire gets when a vector or a number meets a colour, and the
 * colour as a variable, a saved constant and an rpc argument.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ColorGameTest {

    private ColorGameTest() {}

    private static final float EPS = 1e-5f;

    private static void assertChannels(
            GameTestHelper helper, String label, float r, float g, float b, float a, HDRColor actual) {
        Vector4f c = actual.toVector4f();
        assertTrue(
                helper,
                label + ": expected " + r + ", " + g + ", " + b + ", " + a + " got " + c,
                Math.abs(c.x - r) < 1e-4f
                        && Math.abs(c.y - g) < 1e-4f
                        && Math.abs(c.z - b) < 1e-4f
                        && Math.abs(c.w - a) < 1e-4f);
    }

    /** ⭐ Made and taken apart as FLinearColor's four floats — past 1 included, which the HDR colour keeps. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aColourIsItsFourFloatsPastOneIncluded(GameTestHelper helper) {
        HDRColor bright = ColorLibrary.makeColor(2f, 1f, 0.5f, 0.75f);
        ColorLibrary.ColorChannels channels = ColorLibrary.breakColor(bright);
        assertEq(helper, "red past 1 comes back", 2f, channels.r(), EPS);
        assertEq(helper, "green", 1f, channels.g(), EPS);
        assertEq(helper, "blue", 0.5f, channels.b(), EPS);
        assertEq(helper, "alpha", 0.75f, channels.a(), EPS);
        assertChannels(helper, "white", 1f, 1f, 1f, 1f, ColorLibrary.linearColorWhite());
        assertChannels(helper, "transparent", 0f, 0f, 0f, 0f, ColorLibrary.linearColorTransparent());
        assertChannels(
                helper,
                "LinearColor * Float scales alpha too, as Unreal's does",
                1f,
                0.5f,
                0.25f,
                0.375f,
                ColorLibrary.multiplyLinearColorFloat(bright, 0.5f));
        helper.succeed();
    }

    /** ⭐ HSV both ways, on Unreal's formulas: the hue wraps, and Lerp Using HSV goes round the short way. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void hsvGoesBothWaysAndRoundTheShortWay(GameTestHelper helper) {
        assertChannels(helper, "120 degrees is green", 0f, 1f, 0f, 1f, ColorLibrary.hsvToRgb(120f, 1f, 1f, 1f));
        assertChannels(helper, "-120 wraps to 240, blue", 0f, 0f, 1f, 1f, ColorLibrary.hsvToRgb(-120f, 1f, 1f, 1f));
        HDRColor orange = ColorLibrary.hsvToRgb(30f, 0.5f, 0.8f, 1f);
        assertChannels(helper, "30 degrees, half saturated, 0.8 bright", 0.8f, 0.6f, 0.4f, 1f, orange);
        ColorLibrary.HsvChannels hsv = ColorLibrary.rgbToHsv(orange);
        assertEq(helper, "and back: the hue", 30f, hsv.h(), 1e-3f);
        assertEq(helper, "the saturation", 0.5f, hsv.s(), 1e-4f);
        assertEq(helper, "the value", 0.8f, hsv.v(), 1e-4f);
        // red is 0, blue 240: straight across is 120 through green, the short way is 300 through magenta
        assertChannels(
                helper,
                "halfway from red to blue round the wheel is magenta",
                1f,
                0f,
                1f,
                1f,
                ColorLibrary.linearColorLerpUsingHSV(
                        ColorLibrary.linearColorRed(), ColorLibrary.linearColorBlue(), 0.5f));
        assertChannels(
                helper,
                "and straight, purple",
                0.5f,
                0f,
                0.5f,
                1f,
                ColorLibrary.linearColorLerp(ColorLibrary.linearColorRed(), ColorLibrary.linearColorBlue(), 0.5f));
        helper.succeed();
    }

    /** Desaturate and Luminance weigh by the working colour space's factors; Desaturate takes the alpha with it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void luminanceIsWeightedAndDesaturateTakesTheAlpha(GameTestHelper helper) {
        assertEq(
                helper,
                "green's weight",
                0.7151686788f,
                ColorLibrary.linearColorGetLuminance(ColorLibrary.linearColorGreen()),
                EPS);
        assertChannels(
                helper,
                "red all the way to grey, alpha to 0 as Unreal's Lerp to (L, L, L, 0)",
                0.2126390059f,
                0.2126390059f,
                0.2126390059f,
                0f,
                ColorLibrary.linearColorDesaturated(ColorLibrary.linearColorRed(), 1f));
        helper.succeed();
    }

    /** As text both ways — Unreal's {@code (R=…)}, read back any case, R G B required and A not — and as hex. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aColourGoesToTextAndBack(GameTestHelper helper) {
        HDRColor color = ColorLibrary.makeColor(0.25f, 0.5f, 0.75f, 1f);
        String text = ColorLibrary.convColorToString(color);
        assertEq(helper, "Unreal's text", "(R=0.250000,G=0.500000,B=0.750000,A=1.000000)", text);
        ColorLibrary.ColorFromString back = ColorLibrary.convStringToColor(text);
        assertTrue(helper, "read back", back.outIsValid());
        assertChannels(helper, "as it was", 0.25f, 0.5f, 0.75f, 1f, back.outConvertedColor());
        assertTrue(
                helper,
                "any case, alpha left out is 1",
                ColorLibrary.convStringToColor("r=1 g=0 b=0").outIsValid());
        assertTrue(
                helper,
                "but not without its blue",
                !ColorLibrary.convStringToColor("R=1,G=0").outIsValid());
        assertEq(
                helper,
                "hex rounds as the picker does — RRGGBBAA",
                "FF8000FF",
                ColorLibrary.toHexLinearColor(ColorLibrary.makeColor(1f, 0.5f, 0f, 1f)));
        helper.succeed();
    }

    /** Interpolate (LinearColor): part of the way, alpha included, and close enough is there. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void interpolateLinearColorEasesEveryChannel(GameTestHelper helper) {
        HDRColor clear = ColorLibrary.makeColor(1f, 1f, 1f, 0f);
        assertChannels(
                helper,
                "half the way, alpha too",
                1f,
                1f,
                1f,
                0.5f,
                MathLibrary.cInterpTo(clear, ColorLibrary.linearColorWhite(), 0.05f, 10f));
        assertChannels(
                helper,
                "toward a colour past 1",
                2f,
                2f,
                2f,
                1f,
                MathLibrary.cInterpTo(
                        ColorLibrary.linearColorBlack(), ColorLibrary.makeColor(4f, 4f, 4f, 1f), 0.05f, 10f));
        assertChannels(
                helper,
                "a speed of nothing jumps",
                1f,
                1f,
                1f,
                1f,
                MathLibrary.cInterpTo(clear, ColorLibrary.linearColorWhite(), 0.05f, 0f));
        helper.succeed();
    }

    /**
     * ⭐ A colour's pin is LDLib2's colour handle whatever the Java side keeps it as — an HDRColor, four floats, an ARGB
     * int — and a colour default is written one way for all three.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyColourParameterIsAColourPin(GameTestHelper helper) {
        var lerp = ScriptMembers.of(ColorLibrary.class).function("linearColorLerp");
        assertEq(
                helper,
                "an HDRColor",
                TypeHandles.HDR_COLOR,
                lerp.params().get(0).pin().handle());
        var material = ScriptMembers.of(MeshRendererBase.class).function("setColorParameterValueOnMaterials");
        assertEq(
                helper,
                "a Vector4f marked a colour — Set Color Parameter Value On Materials",
                TypeHandles.HDR_COLOR,
                material.params().get(1).pin().handle());
        assertEq(
                helper,
                "it lands as its four floats, the intensity folded in",
                new Vector4f(2f, 1f, 0f, 1f),
                material.params().get(1).pin().java(ColorLibrary.makeColor(2f, 1f, 0f, 1f)));
        var trace = ScriptMembers.of(com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary.class)
                .function("lineTraceByChannel");
        var traceColor = trace.params().stream()
                .filter(p -> p.name().equals("traceColor"))
                .findFirst()
                .orElseThrow();
        assertEq(
                helper,
                "an ARGB int marked a colour",
                TypeHandles.HDR_COLOR,
                traceColor.pin().handle());
        assertEq(
                helper,
                "lands as the int it rounds to",
                0x80FF8000,
                traceColor.pin().java(ColorLibrary.makeColor(1f, 0.5f, 0f, 0.5f)));
        assertEq(
                helper,
                "and anything a saved constant held before still reads as a colour",
                new HDRColor(1f, 0f, 0f, 1f, 1f),
                PinTypes.colorOf(new Vector4f(1f, 0f, 0f, 1f)));
        helper.succeed();
    }

    /**
     * ⭐⭐ Unreal's three colour autocasts, as KilaGraph reads a number into any number: a vector or a number wires
     * straight into a colour, a colour straight into a vector — in a script and in an ABP event graph — and a colour
     * does not wire into a number.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVectorOrANumberWiresStraightIntoAColour(GameTestHelper helper) {
        for (CustomGraphModelImpl model : java.util.List.of(
                new EsScriptGraph().graphModel,
                new com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph().graphModel)) {
            String graph = model.getClass().getSimpleName();
            NodeModel vector = GraphAuthoring.addFunction(model, MathLibrary.class, "vInterpTo", new Vector2f(0, 0));
            NodeModel number = GraphAuthoring.addFunction(model, MathLibrary.class, "fInterpTo", new Vector2f(0, 300));
            NodeModel lerp =
                    GraphAuthoring.addFunction(model, ColorLibrary.class, "linearColorLerp", new Vector2f(600, 0));
            NodeModel white =
                    GraphAuthoring.addFunction(model, ColorLibrary.class, "linearColorWhite", new Vector2f(0, 600));
            var colourOut = white.getOutputsById().get(MemberNodes.RESULT);
            assertTrue(
                    helper,
                    graph + ": a vector into a colour",
                    model.canAssignTo(
                            lerp.getInputsById().get("a"),
                            vector.getOutputsById().get(MemberNodes.RESULT)));
            assertTrue(
                    helper,
                    graph + ": a number into a colour",
                    model.canAssignTo(
                            lerp.getInputsById().get("b"),
                            number.getOutputsById().get(MemberNodes.RESULT)));
            assertTrue(
                    helper,
                    graph + ": a colour into a vector",
                    model.canAssignTo(vector.getInputsById().get("current"), colourOut));
            assertTrue(
                    helper,
                    graph + ": but not a colour into a number",
                    !model.canAssignTo(number.getInputsById().get("current"), colourOut));
        }
        helper.succeed();
    }

    /** ⭐ And read on arrival as Unreal's conversions read them: a script running the three wires. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWiredVectorNumberOrColourIsReadAsTheConversionReadsIt(GameTestHelper helper) {
        CompoundTag script = ScriptMembersGameTest.script(chain -> {
            // VInterp To at speed 0 hands back its target: a vector, straight into a colour
            NodeModel vector =
                    GraphAuthoring.addFunction(chain.model, MathLibrary.class, "vInterpTo", new Vector2f(0, 300));
            GraphAuthoring.setInputConstant(vector, "targetValue", new Vector3f(0.25f, 2f, 0f));
            NodeModel channels =
                    GraphAuthoring.addFunction(chain.model, ColorLibrary.class, "breakColor", new Vector2f(300, 300));
            GraphAuthoring.wire(chain.model, vector, MemberNodes.RESULT, channels, "inColor");
            chain.keep("r", channels, "r");
            chain.keep("g", channels, "g");
            chain.keep("a", channels, "a");
            // a number, straight into a colour: a grey that bright
            NodeModel number =
                    GraphAuthoring.addFunction(chain.model, MathLibrary.class, "fInterpTo", new Vector2f(0, 600));
            GraphAuthoring.setInputConstant(number, "targetValue", 0.5f);
            NodeModel max = GraphAuthoring.addFunction(
                    chain.model, ColorLibrary.class, "linearColorGetMin", new Vector2f(300, 600));
            GraphAuthoring.wire(chain.model, number, MemberNodes.RESULT, max, "inColor");
            chain.keep("grey", max, MemberNodes.RESULT);
            // a colour, straight into KilaGraph's own vector node: its red green blue
            NodeModel red =
                    GraphAuthoring.addFunction(chain.model, ColorLibrary.class, "linearColorRed", new Vector2f(0, 900));
            NodeModel length = GraphAuthoring.addNode(
                    chain.model,
                    com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                    new Vector2f(300, 900));
            GraphAuthoring.wire(chain.model, red, MemberNodes.RESULT, length, "in");
            chain.keep("length", length, "out");
        });
        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script);
        assertEq(helper, "a vector's x as red", 0.25f, ((Number) run.read("r")).floatValue(), EPS);
        assertEq(helper, "its y as green, past 1 kept", 2f, ((Number) run.read("g")).floatValue(), EPS);
        assertEq(helper, "alpha 1", 1f, ((Number) run.read("a")).floatValue(), EPS);
        assertEq(helper, "a number is a grey that bright", 0.5f, ((Number) run.read("grey")).floatValue(), EPS);
        assertEq(
                helper,
                "red is the vector (1, 0, 0) to KilaGraph's Length",
                1f,
                ((Number) run.read("length")).floatValue(),
                EPS);
        helper.succeed();
    }

    /** A colour is a variable a script can declare, a constant a saved script keeps, and an rpc argument. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aColourIsAVariableASavedConstantAndAnRpcArgument(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        assertTrue(
                helper,
                "offered as a variable's type",
                model.getVariableSupportTypes().contains(TypeHandles.HDR_COLOR));

        NodeModel lerp = GraphAuthoring.addFunction(model, ColorLibrary.class, "linearColorLerp", new Vector2f());
        GraphAuthoring.setInputConstant(lerp, "b", new HDRColor(1f, 0.5f, 0.25f, 0.75f, 3f));
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());
        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), saved);
        NodeModel back = loaded.graphModel.getNodeModels().stream()
                .filter(NodeModel.class::isInstance)
                .map(NodeModel.class::cast)
                .filter(n -> n.getInputsById().containsKey("b"))
                .findFirst()
                .orElseThrow();
        assertEq(
                helper,
                "the constant kept, intensity and all",
                new HDRColor(1f, 0.5f, 0.25f, 0.75f, 3f),
                ScriptMembersGameTest.constant(back, "b"));

        assertEq(
                helper,
                "an rpc argument's pin is the colour pin",
                TypeHandles.HDR_COLOR,
                RpcArgHandles.handleOf(EsRpcArgTypes.COLOR));
        RpcArgs args = RpcArgs.of(EsRpcArgTypes.COLOR);
        ESStateBytes out = new ESStateBytes();
        args.write(out, new Object[] {new HDRColor(1f, 0.5f, 0.25f, 0.75f, 3f)});
        assertEq(
                helper,
                "and it travels whole",
                new HDRColor(1f, 0.5f, 0.25f, 0.75f, 3f),
                args.read(ESStateBytes.reading(out.toByteArray()))[0]);
        helper.succeed();
    }

    /** The colour conversions as they run: a vector's x y z as red green blue with alpha 1, and back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theConversionsCarryTheChannelsAcross(GameTestHelper helper) {
        assertChannels(
                helper,
                "a vector, alpha 1",
                0.25f,
                2f,
                0f,
                1f,
                ColorLibrary.convVectorToLinearColor(new Vector3f(0.25f, 2f, 0f)));
        assertChannels(helper, "a number, a grey that bright", 3f, 3f, 3f, 1f, ColorLibrary.convFloatToLinearColor(3f));
        assertEq(
                helper,
                "and a colour's red green blue as a vector",
                new Vector3f(2f, 1f, 0f),
                ColorLibrary.convLinearColorToVector(ColorLibrary.makeColor(2f, 1f, 0f, 0.5f)));
        helper.succeed();
    }
}
