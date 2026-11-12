package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInBlueprints;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * An Animation Blueprint <b>written in Java</b>, on a real entity, through the real component.
 *
 * <p>The pose graph was always a plain Java object tree; what was missing was a way to assemble one
 * ({@code AnimGraphBuilder}) and a way for a component to point at it ({@link AnimBlueprintSource}).
 * These tests cover the second half — the first is pinned at the graph level by
 * {@code AnimGraphBuilderTest}, including the frame-by-frame comparison against the same graph
 * compiled from a blueprint.
 *
 * <p>⚠️ <b>Through the component, not beside it.</b> A graph built and stepped by the test is a
 * graph nothing had to resolve, install, share or invalidate — and every one of those is a place
 * the Java path could differ from the asset path without anything reporting it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class JavaBlueprintGameTest {

    private static final float EPS = 1e-3f;
    private static final int SPINE = 1;
    /** {@code clipLibrary()} answers "a" with spine x=1 and anything else with x=3. */
    private static final ResourceLocation TEST_ID = ResourceLocation.fromNamespaceAndPath("entitystudio", "test_blend");

    private JavaBlueprintGameTest() {}

    /** {@code Blend(a, b, alpha=Alpha)} — the same shape the authored fixtures use. */
    private static CompiledAnimGraph blendGraph(@Nullable RootMotionMode override) {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        int alpha = builder.declareVariable("Alpha", VarType.FLOAT);
        if (override != null) {
            builder.rootMotionMode(override);
        }
        builder.mainRoot(new OutputPoseNode(
                new BlendNode(
                        new SequencePlayerNode(
                                builder.clipSlot("a"),
                                ValuePin.constant(1f),
                                LoopMode.LOOP,
                                0f,
                                builder.nextStateSlot()),
                        new SequencePlayerNode(
                                builder.clipSlot("b"),
                                ValuePin.constant(1f),
                                LoopMode.LOOP,
                                0f,
                                builder.nextStateSlot()),
                        ValuePin.param(alpha),
                        builder.nextStateSlot()),
                builder.nextStateSlot()));
        return builder.build();
    }

    private static AnimBlueprintSource blendSource() {
        return override -> blendGraph(override);
    }

    /** Swaps a fixture component off its live IR and onto a Java blueprint. */
    private static void useJava(AnimationBlueprintComponent abp, AnimBlueprintSource source) {
        abp.setLiveIr(null);
        abp.setLiveEventGraph(null);
        abp.setBlueprintSource(source);
        abp.resolveNow();
    }

    /**
     * A Java blueprint resolves, binds, and moves the pose the way its variable says.
     *
     * <p>⚠️ The alpha is swept rather than set once: a graph that ignored the pin and always
     * evaluated one side would satisfy any single reading of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaBlueprintResolvesAndPosesThroughTheComponent(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprintReading(pig, "Speed");
        assertTrue(helper, "the fixture resolved first", abp != null && abp.instance() != null);

        useJava(abp, blendSource());
        AnimGraphInstance instance = abp.instance();
        assertTrue(helper, "the Java blueprint produced an animator", instance != null);
        // the variable table is the Java one now, not the fixture's "Speed"
        assertTrue(helper, "its parameter table is the one the builder declared", instance.paramIndex("Alpha") >= 0);
        assertEq(helper, "and the fixture's own variable is gone", -1, instance.paramIndex("Speed"));

        int alpha = instance.paramIndex("Alpha");
        instance.setFloat(alpha, 0f);
        assertEq(helper, "alpha 0 plays clip a", 1f, spineOf(abp), EPS);
        instance.setFloat(alpha, 1f);
        assertEq(helper, "alpha 1 plays clip b", 3f, spineOf(abp), EPS);
        instance.setFloat(alpha, 0.5f);
        assertEq(helper, "and it blends in between", 2f, spineOf(abp), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Swapping one explicit source for another really swaps the graph.</b>
     *
     * <p>A binding is cached under {@code (blueprintRef, skeletonRef)} and {@code AnimBindingCache}
     * returns a hit <b>without calling the supplier</b>. A source handed over directly has nothing
     * to do with that ref — the montage preview's driver leaves it empty — so every such component
     * keys on {@code ("", skel)} and the second source would silently get the first one's graph.
     *
     * <p>That is not hypothetical: it is the montage editor changing its preview slot, where the
     * symptom is a montage playing into a slot nothing reads — indistinguishable from a montage
     * that did not play.
     *
     * <p>⚠️ The two sources here differ only in which clip they play, because a difference in
     * <i>shape</i> would be caught by things other than the cache. Same shape, same ref, same
     * skeleton is the case the cache cannot tell apart.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void asecondExplicitSourceIsNotServedTheFirstOnesBinding(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprintReading(pig, "Speed");
        assertTrue(helper, "the fixture resolved first", abp != null);
        assertEq(helper, "the driver's blueprint ref is empty, as a preview host's is", "", abp.blueprintRef());

        useJava(abp, singleClipSource("a"));
        assertEq(helper, "the first source plays clip a", 1f, spineOf(abp), EPS);

        useJava(abp, singleClipSource("b"));
        assertEq(helper, "and the second really replaces it", 3f, spineOf(abp), EPS);
        helper.succeed();
    }

    /** {@code SequencePlayer(clip) → Output} — two of these differ only in the clip they name. */
    private static AnimBlueprintSource singleClipSource(String clip) {
        return override -> {
            AnimGraphBuilder builder = new AnimGraphBuilder();
            if (override != null) {
                builder.rootMotionMode(override);
            }
            builder.mainRoot(new OutputPoseNode(
                    new SequencePlayerNode(
                            builder.clipSlot(clip), ValuePin.constant(1f), LoopMode.LOOP, 0f, builder.nextStateSlot()),
                    builder.nextStateSlot()));
            return builder.build();
        };
    }

    /**
     * The registry path: a blueprint named by reference, with no asset behind it.
     *
     * <p>This is the shape a mod uses — the component carries a string, and both sides resolve it
     * against a registry they both bootstrapped. ⚠️ It also pins that the lookup happens
     * <b>before</b> the asset library, which is what stops a file from quietly taking an id the
     * engine depends on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaBlueprintResolvesByReference(GameTestHelper helper) {
        BuiltInBlueprints.register(TEST_ID, blendSource());
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprintReading(pig, "Speed");
        assertTrue(helper, "the fixture resolved first", abp != null);

        abp.setLiveIr(null);
        abp.setLiveEventGraph(null);
        abp.setBlueprintRef(TEST_ID.toString());
        abp.resolveNow();

        AnimGraphInstance instance = abp.instance();
        assertTrue(helper, "a blueprint with no file behind it still resolved", instance != null);
        assertTrue(helper, "and it is the registered one", instance.paramIndex("Alpha") >= 0);
        instance.setFloat(instance.paramIndex("Alpha"), 1f);
        assertEq(helper, "and it poses", 3f, spineOf(abp), EPS);
        helper.succeed();
    }

    /**
     * A <b>subclass</b> that names its own blueprint — the shape a mod uses for a character whose
     * animation is not something the author picks.
     *
     * <p>⚠️ The point of answering with a <i>reference</i> rather than a source is the last
     * assertion: the binding is still <b>shared</b>. A source has no name, so it cannot be a cache
     * key and every entity compiles its own (see
     * {@link #asecondExplicitSourceIsNotServedTheFirstOnesBinding}); a reference keys on itself, so
     * a crowd of these compiles once. A subclass therefore gets identity — its component type id is
     * persisted and replicated already — without giving that up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSubclassCanNameItsOwnBlueprintAndStillShareTheBinding(GameTestHelper helper) {
        BuiltInBlueprints.register(TEST_ID, blendSource());
        SharedBindings.invalidateAll();

        AnimationBlueprintComponent first = adoptKnight(helper);
        assertTrue(helper, "a component that was never given a blueprint still resolved one", first.instance() != null);
        assertTrue(
                helper, "and it is the one the subclass named", first.instance().paramIndex("Alpha") >= 0);
        assertEq(helper, "the author set nothing", "", first.blueprintRef());
        int afterFirst = SharedBindings.size();
        assertTrue(helper, "it cached a shared binding (size=" + afterFirst + ")", afterFirst > 0);

        AnimationBlueprintComponent second = adoptKnight(helper);
        assertTrue(helper, "a second one resolved too", second.instance() != null);
        assertEq(
                helper,
                "and shared the first one's binding rather than compiling again",
                afterFirst,
                SharedBindings.size());
        assertTrue(
                helper,
                "they really are the same binding",
                first.instance().binding() == second.instance().binding());
        helper.succeed();
    }

    /** A component whose blueprint is its own identity — no asset, nothing for an author to pick. */
    public static class KnightAbp extends AnimationBlueprintComponent {
        @Override
        protected String defaultBlueprintRef() {
            return TEST_ID.toString();
        }
    }

    /** Puts a {@link KnightAbp} on a tree that can see the clip library, and resolves it. */
    private static AnimationBlueprintComponent adoptKnight(GameTestHelper helper) {
        var root = new ESObject();
        KnightAbp abp = new KnightAbp();
        abp.setSkeletonRef("s");
        root.addComponent(abp);
        PrefabInstance.in(clipLibrary()).adopt(root);
        abp.resolveNow();
        return abp;
    }

    /**
     * A Java Event Graph — the other half of a blueprint — derives the variable the pose graph
     * reads, <b>in the same update</b>.
     *
     * <p>Unreal's {@code NativeThreadSafeUpdateAnimation}: {@link EventGraphRunner} has been an
     * interface in {@code core} since the Event Graph became a KilaGraph blueprint, so a Java
     * implementation needed nothing new — but nothing had ever written one, which is exactly the
     * kind of extension point that turns out not to work.
     *
     * <p>⚠️ The assertion is on the <b>pose</b>, not on the parameter. A runner that writes the
     * block after the pose graph has read it leaves the parameter looking perfect and the character
     * one frame behind, which is the failure {@code EventGraphRunner}'s contract exists to prevent.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaEventGraphDrivesTheSameUpdatesPose(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprintReading(pig, "Speed");
        assertTrue(helper, "the fixture resolved first", abp != null);

        // a runner that ramps Alpha by 0.25 per update, so the value the pose uses is one this
        // update produced rather than one the test wrote
        useJava(abp, new AnimBlueprintSource() {
            @Override
            public CompiledAnimGraph compile(@Nullable RootMotionMode override) {
                return blendGraph(override);
            }

            @Override
            public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
                int alpha = graph.params().slotOf("Alpha");
                return (instance, deltaSeconds) ->
                        instance.setParamRaw(alpha, Math.min(1f, instance.getParam(alpha) + 0.25f));
            }
        });
        AnimGraphInstance instance = abp.instance();
        assertTrue(helper, "the Java blueprint produced an animator", instance != null);
        assertEq(helper, "nothing has run yet", 0f, instance.getParam(instance.paramIndex("Alpha")), EPS);

        // 0.25 of the way from clip a (x=1) to clip b (x=3) is 1.5 — and it is the FIRST evaluation
        // that shows it, which is the whole point of running the Event Graph inside the update
        assertEq(helper, "the first update's pose already uses the value that update derived", 1.5f, spineOf(abp), EPS);
        assertEq(helper, "and again on the next", 2f, spineOf(abp), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ A root-motion override has to reach a Java source, because the host uses it to decide
     * whether the binding may be <b>shared with the whole crowd</b>. A source that ignored it would
     * hand every other entity playing this blueprint a graph in the wrong mode.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRootMotionOverrideReachesTheJavaSource(GameTestHelper helper) {
        RootMotionMode[] seen = new RootMotionMode[1];
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AnimationBlueprintComponent abp = giveBlueprintReading(pig, "Speed");
        assertTrue(helper, "the fixture resolved first", abp != null);

        abp.setPreviewInPlace(true); // what the viewport's Process Root Motion toggle drives
        useJava(abp, override -> {
            seen[0] = override;
            return blendGraph(override);
        });
        assertTrue(helper, "the source was asked with an override, got " + seen[0], seen[0] != null);
        assertEq(
                helper,
                "and the graph came back in that mode",
                seen[0],
                abp.instance().binding().graph().rootMotionMode());
        helper.succeed();
    }

    /** Update + evaluate one frame, then read the spine's translation-x. */
    private static float spineOf(AnimationBlueprintComponent abp) {
        abp.advance(1f / 20f);
        var pose = new LocalPose(abp.instance().binding().skeleton().jointCount());
        abp.instance().evaluate(pose);
        return pose.tx(SPINE);
    }
}
