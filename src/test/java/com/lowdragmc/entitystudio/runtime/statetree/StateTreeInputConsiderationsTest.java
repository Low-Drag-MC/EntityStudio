package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.EnumInput;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConsiderationBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval;
import com.lowdragmc.entitystudio.core.statetree.StateTreeInstanceData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Unreal's Float Input and Enum Input considerations</b> ({@code StateTreeCommonConsiderations.cpp}), scored in a tree that
 * picks the child of highest utility. A score is read exactly by racing it against a Constant: the scored state is first, so
 * it wins a tie — it scores {@code s} when it beats a rival of {@code s} and loses to the next float up.
 */
class StateTreeInputConsiderationsTest {

    private static final String TREE = "estest:scored";
    private static final String CURVE = "estest:response";

    enum Stance {
        IDLE,
        GUARD,
        ATTACK
    }

    enum Weather {
        SUN,
        RAIN
    }

    /** A schema of nothing but the defaults, with a name a file can carry. */
    public static class Schema extends StateTreeSchema {
    }

    @BeforeAll
    static void setUp() {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
        StateTreeSchemas.register("estest:input_considerations", Schema.class, Schema::new);
    }

    /**
     * Root ⟨param In⟩, picking the child of highest utility → Scored ⟨the consideration, its Input bound to In through the
     * editor⟩, Rival ⟨Constant {@code rival}⟩.
     */
    private static <N extends StateTreeConsiderationBase> StateTreeEditorData scoring(N consideration, Class<?> inType,
                                                                                     Object in, float rival,
                                                                                     Consumer<StateTreeEditorNode<N>> setUp) {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new Schema();
        data.rootParameters.add("In", inType);
        data.rootParameters.set("In", in);
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        StateTreeEditorState scored = root.addChildState("Scored");
        scored.addTask(new StateTreeDelayTask());
        StateTreeEditorNode<N> node = scored.addConsideration(consideration);
        StateTreeEditorBindings.bind(data, PropertyBindingPath.parse(data.rootParametersId, "In"),
                PropertyBindingPath.parse(node.id, "input"));
        setUp.accept(node);
        StateTreeEditorState other = root.addChildState("Rival");
        other.addTask(new StateTreeDelayTask());
        other.addConsideration(new Constant()).<Constant.Data>getInstanceData().constant = rival;
        return data;
    }

    private static StateTree compile(StateTreeEditorData data) {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = new StateTreeCompiler(log).compile(data);
        assertNotNull(tree, log.toString());
        return tree;
    }

    private static String picked(StateTree tree) {
        StateTreeExecutionContext context = new StateTreeExecutionContext(new Object(), tree, new StateTreeInstanceData());
        context.start();
        List<String> active = context.getActiveStateNames();
        context.stop();
        return active.getLast();
    }

    /** That the consideration scores exactly {@code expected}: it beats {@code expected}, and loses to the next float up. */
    private static <N extends StateTreeConsiderationBase> void assertScore(float expected, N consideration, Class<?> inType,
                                                                           Object in, Consumer<StateTreeEditorNode<N>> setUp) {
        assertEquals("Scored", picked(compile(scoring(consideration, inType, in, expected, setUp))),
                "scores at least " + expected);
        if (expected < 1.0f) {
            // a fresh node: a tree compiles a copy, but the editor's node is the one the binding hook changed
            N again = newLike(consideration);
            assertEquals("Rival", picked(compile(scoring(again, inType, in, Math.nextUp(expected), setUp))),
                    "scores less than " + Math.nextUp(expected));
        }
    }

    @SuppressWarnings("unchecked")
    private static <N extends StateTreeConsiderationBase> N newLike(N consideration) {
        try {
            return (N) consideration.getClass().getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void floatScore(float expected, float in, Consumer<StateTreeFloatInputConsideration> setUp) {
        assertScore(expected, new StateTreeFloatInputConsideration(), float.class, in, node -> setUp.accept(node.getNode()));
    }

    private static void floatScore(float expected, float in, StateTreeFloatInterval interval,
                                   Consumer<StateTreeFloatInputConsideration> setUp) {
        assertScore(expected, new StateTreeFloatInputConsideration(), float.class, in, node -> {
            node.<StateTreeFloatInputConsideration.Data>getInstanceData().interval = interval;
            setUp.accept(node.getNode());
        });
    }

    // ------------------------------------------------------------------------------------------------------ Float Input

    /** No keys: the input placed in its range is the score, clamped to it. */
    @Test
    void anEmptyCurveScoresTheInputPlacedInItsRange() {
        floatScore(0.3f, 0.3f, curve -> {
        });
        floatScore(1.0f, 1.5f, curve -> {
        });
        floatScore(0.0f, -2.0f, curve -> {
        });
        // (15 - 10) / (20 - 10)
        floatScore(0.5f, 15.0f, new StateTreeFloatInterval(10.0f, 20.0f), curve -> {
        });
    }

    /** Unreal's {@code GetRangePct}: bounds about the same give 1 at or past them, 0 before; a range not valid gives 0. */
    @Test
    void aRangeWithNoWidthIsAStepAndAnInvalidOneScoresNothing() {
        floatScore(1.0f, 5.0f, new StateTreeFloatInterval(5.0f, 5.0f), curve -> {
        });
        floatScore(0.0f, 4.9f, new StateTreeFloatInterval(5.0f, 5.0f), curve -> {
        });
        // 5e-9 apart is about the same: halfway is before the upper bound, not 0.5
        floatScore(0.0f, 2.5e-9f, new StateTreeFloatInterval(0.0f, 5.0e-9f), curve -> {
        });
        // not valid: halfway from 2 down to 1 is 0, not 0.5
        floatScore(0.0f, 1.5f, new StateTreeFloatInterval(2.0f, 1.0f), curve -> {
        });
    }

    /**
     * The placed input is clamped to 0–1 before the curve is read: past the range the curve's end, not its extrapolation —
     * (0, 1) to (1, 0.5) carried on linearly is 0 at 2 — and not a number placed is 1, so the end too.
     */
    @Test
    void thePlacedInputIsClampedBeforeTheCurve() {
        Consumer<StateTreeFloatInputConsideration> falling = curve -> {
            var keys = curve.responseCurve.curveInfo.editorCurveData;
            keys.addKey(0.0f, 1.0f).interpMode = RichCurveInterpMode.LINEAR;
            keys.addKey(1.0f, 0.5f).interpMode = RichCurveInterpMode.LINEAR;
            keys.postInfinityExtrap = RichCurveExtrapolation.LINEAR;
        };
        floatScore(0.5f, 2.0f, falling);
        floatScore(0.5f, Float.NaN, falling);
    }

    /** Not a number placed in the range is not a number, which Unreal's clamp makes 1. */
    @Test
    void notANumberScoresOne() {
        floatScore(1.0f, Float.NaN, curve -> {
        });
    }

    /** The placed input is read through the curve: (0, 1) to (1, 0) turns 0.25 into 0.75. */
    @Test
    void theCurveTurnsThePlacedInputIntoTheScore() {
        floatScore(0.75f, 0.25f, curve -> {
            curve.responseCurve.curveInfo.editorCurveData.addKey(0.0f, 1.0f);
            curve.responseCurve.curveInfo.editorCurveData.addKey(1.0f, 0.0f);
        });
        // one key: its value, whatever the input
        floatScore(0.4f, 0.9f, curve -> curve.responseCurve.curveInfo.editorCurveData.addKey(0.0f, 0.4f));
        // a curve past 1 is clamped by the consideration's base
        floatScore(1.0f, 0.5f, curve -> curve.responseCurve.curveInfo.editorCurveData.addKey(0.0f, 2.0f));
        // a step: Constant from (0, 0.2) to (0.5, 0.9) — 0.2 just before, 0.9 right at it
        floatScore(0.2f, 0.49f, curve -> {
            curve.responseCurve.curveInfo.editorCurveData.addKey(0.0f, 0.2f).interpMode = RichCurveInterpMode.CONSTANT;
            curve.responseCurve.curveInfo.editorCurveData.addKey(0.5f, 0.9f);
        });
    }

    /** Only keys count: a default value on a curve with none leaves the input as the score. */
    @Test
    void aCurvesDefaultValueIsNeverRead() {
        floatScore(0.3f, 0.3f, curve -> curve.responseCurve.curveInfo.editorCurveData.defaultValue = 0.9f);
    }

    /**
     * The curve asset, named, is read instead of the drawn curve — from the library the tree was compiled from, as it is when
     * the score is asked: saved over, the next pick reads the new one without the tree compiling again. With no keys the
     * input is the score, even if the drawn curve has some; not found, the drawn curve is read. Against a rival of 0.5, the
     * drawn 0.9 and the input 0.3 each pick otherwise than the reading that is right.
     */
    @Test
    void aNamedCurveAssetIsReadAsItIsNow() {
        Map<String, CurveFloat> curves = new ConcurrentHashMap<>();
        CurveFloat low = new CurveFloat();
        low.floatCurve.addKey(0.0f, 0.2f);
        curves.put(CURVE, low);
        StateTreeEditorData data = scoring(new StateTreeFloatInputConsideration(), float.class, 0.3f, 0.5f, node -> {
            node.getNode().responseCurve.curveInfo.editorCurveData.addKey(0.0f, 0.9f);
            node.getNode().responseCurve.curveInfo.externalCurve = AssetRef.of(CURVE);
        });
        CompoundTag asset = StateTreeCodec.write(data);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> TREE.equals(ref) ? asset : null))
                .source(AssetSource.of(ESAssetKinds.CURVE, curves::get)).build();
        StateTree tree = assets.get(ESAssetKinds.COMPILED_STATE_TREE, TREE);
        assertNotNull(tree, "compiled in the library");
        assertEquals("Rival", picked(tree), "the asset's 0.2, not the drawn 0.9");

        CurveFloat high = new CurveFloat();
        high.floatCurve.addKey(0.0f, 0.8f);
        curves.put(CURVE, high);
        assertEquals("Scored", picked(tree), "saved over: its 0.8 now, not the 0.2 read before");

        curves.put(CURVE, new CurveFloat());
        assertEquals("Rival", picked(tree), "no keys: the input's 0.3, not the drawn 0.9");

        curves.remove(CURVE);
        assertEquals("Scored", picked(tree), "not found: the drawn curve's 0.9, not the input's 0.3");
        assertTrue(assets.get(ESAssetKinds.COMPILED_STATE_TREE, TREE) == tree, "the same tree throughout");
    }

    // ------------------------------------------------------------------------------------------------------ Enum Input

    private static void enumScore(float expected, Stance in, Consumer<EnumInput> pairs) {
        assertScore(expected, new EnumInput(), Stance.class, in, node -> pairs.accept(node.getNode()));
    }

    /** The first pair holding the input's value gives the score; none, 0. */
    @Test
    void anEnumInputScoresTheFirstPairOfItsValue() {
        enumScore(0.7f, Stance.GUARD, input -> {
            input.enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.IDLE, 0.1f));
            input.enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.GUARD, 0.7f));
        });
        enumScore(0.0f, Stance.ATTACK, input -> {
            input.enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.GUARD, 0.7f));
        });
    }

    /** Binding the input to an enum makes it that enum's first constant and keeps the pairs to it. */
    @Test
    void bindingTheInputKeepsTheScoresToItsEnum() {
        EnumInput input = new EnumInput();
        StateTreeEditorData data = scoring(input, Stance.class, Stance.IDLE, 0.0f, node -> {
        });
        StateTreeEditorNode<?> node = data.subTrees.getFirst().children.getFirst().considerations.getFirst();
        EnumInput.Data instance = node.getInstanceData();
        assertEquals(Stance.IDLE, instance.input.value, "the bound enum's first constant");
        assertEquals(Stance.class, input.enumValueScorePairs.enumType());
        input.enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.GUARD, 0.5f));

        // bound again to the same enum: kept
        StateTreeEditorBindings.bind(data, PropertyBindingPath.parse(data.rootParametersId, "In"),
                PropertyBindingPath.parse(node.id, "input"));
        assertEquals(1, input.enumValueScorePairs.data.size(), "the same enum: the scores stay");

        // bound to another enum: the input starts at its first constant, the scores go
        data.rootParameters.add("Other", Weather.class);
        StateTreeEditorBindings.bind(data, PropertyBindingPath.parse(data.rootParametersId, "Other"),
                PropertyBindingPath.parse(node.id, "input"));
        assertEquals(Weather.SUN, instance.input.value);
        assertEquals(Weather.class, input.enumValueScorePairs.enumType());
        assertTrue(input.enumValueScorePairs.data.isEmpty(), "another enum: the scores go");

        // unbound: no enum, no scores
        input.enumValueScorePairs.data.add(input.enumValueScorePairs.newPair());
        assertEquals(Weather.SUN, input.enumValueScorePairs.data.getFirst().enumValue.value, "a new pair: the first constant");
        StateTreeEditorBindings.unbind(data, PropertyBindingPath.parse(node.id, "input"));
        assertNull(instance.input.value);
        assertNull(input.enumValueScorePairs.enumType());
        assertTrue(input.enumValueScorePairs.data.isEmpty());
    }

    /** Unreal's compile: two pairs of one value refused; scores for another enum than the input's — Unreal's assert — too. */
    @Test
    void anEnumInputRefusesTwoScoresForOneValueAndScoresOfAnotherEnum() {
        StateTreeEditorData twice = scoring(new EnumInput(), Stance.class, Stance.IDLE, 0.0f, node -> {
            node.getNode().enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.GUARD, 0.5f));
            node.getNode().enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.GUARD, 0.6f));
        });
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(new StateTreeCompiler(log).compile(twice));
        assertTrue(log.toString().contains("Duplicate Enum Values found."), log.toString());

        StateTreeEditorData other = scoring(new EnumInput(), Stance.class, Stance.IDLE, 0.0f,
                node -> node.getNode().enumValueScorePairs.initialize(Weather.class));
        log = new StateTreeCompilerLog();
        assertNull(new StateTreeCompiler(log).compile(other));
        assertTrue(log.toString().contains("another enum"), log.toString());
    }

    /**
     * An input saved as a constant its enum no longer has is still of that enum, as Unreal's is: the tree compiles with the
     * scores for that enum rather than refusing them as another enum's, and scores what the binding brings in.
     */
    @Test
    void anInputOfAConstantGoneIsStillOfItsEnum() {
        StateTreeEditorData data = scoring(new EnumInput(), Stance.class, Stance.GUARD, 0.5f, node -> {
            node.<EnumInput.Data>getInstanceData().input = StateTreeAnyEnum.parse(Stance.class.getName() + "#GONE");
            node.getNode().enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.GUARD, 0.7f));
        });
        assertEquals("Scored", picked(compile(data)), "compiled, and the bound GUARD's 0.7 beats 0.5");
    }

    /** The scores go through a save: the enum, each pair's constant and score, in order. */
    @Test
    void theScoresAreSavedWithTheirEnum() {
        StateTreeEditorData data = scoring(new EnumInput(), Stance.class, Stance.IDLE, 0.0f, node -> {
            node.getNode().enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.ATTACK, 0.9f));
            node.getNode().enumValueScorePairs.data.add(StateTreeEnumValueScorePairs.Pair.of(Stance.IDLE, 0.2f));
        });
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(data));
        EnumInput input = (EnumInput) read.subTrees.getFirst().children.getFirst().considerations.getFirst().getNode();
        assertEquals(Stance.class, input.enumValueScorePairs.enumType());
        assertEquals(2, input.enumValueScorePairs.data.size());
        assertTrue(input.enumValueScorePairs.data.get(0).isSame(StateTreeEnumValueScorePairs.Pair.of(Stance.ATTACK, 0.9f)));
        assertTrue(input.enumValueScorePairs.data.get(1).isSame(StateTreeEnumValueScorePairs.Pair.of(Stance.IDLE, 0.2f)));
    }

    /** A Float Input's curve goes through a save: its keys, extrapolation and the asset it names. */
    @Test
    void theResponseCurveIsSavedWithTheNode() {
        StateTreeEditorData data = scoring(new StateTreeFloatInputConsideration(), float.class, 0.0f, 0.0f, node -> {
            var curve = node.getNode().responseCurve.curveInfo;
            curve.editorCurveData.addKey(0.0f, 0.2f).interpMode = RichCurveInterpMode.CUBIC;
            curve.editorCurveData.addKey(1.0f, 0.9f);
            curve.editorCurveData.postInfinityExtrap = RichCurveExtrapolation.CYCLE;
            curve.externalCurve = AssetRef.of(CURVE);
        });
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(data));
        StateTreeFloatInputConsideration input = (StateTreeFloatInputConsideration) read.subTrees.getFirst().children
                .getFirst().considerations.getFirst().getNode();
        var curve = input.responseCurve.curveInfo;
        assertEquals(2, curve.editorCurveData.numKeys());
        assertEquals(RichCurveInterpMode.CUBIC, curve.editorCurveData.key(0).interpMode);
        assertEquals(0.9f, curve.editorCurveData.key(1).value);
        assertEquals(RichCurveExtrapolation.CYCLE, curve.editorCurveData.postInfinityExtrap);
        assertEquals(CURVE, curve.externalCurve.ref());
    }

    /** A node copied — as a tree compiles one — has a curve of its own. */
    @Test
    void aCopiedNodeHasItsOwnCurve() {
        StateTreeFloatInputConsideration node = new StateTreeFloatInputConsideration();
        node.responseCurve.curveInfo.editorCurveData.addKey(0.0f, 0.5f);
        StateTreeFloatInputConsideration copy = com.lowdragmc.entitystudio.core.statetree.StateTreeStructs.copy(node);
        copy.responseCurve.curveInfo.editorCurveData.key(0).value = 0.9f;
        assertEquals(0.5f, node.responseCurve.curveInfo.editorCurveData.key(0).value);
        assertFalse(node.responseCurve == copy.responseCurve);
    }
}
