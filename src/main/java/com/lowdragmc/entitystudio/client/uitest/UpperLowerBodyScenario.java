package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.joml.Vector3f;

import java.util.List;

/**
 * What Animation Layers are FOR: a humanoid running with its legs while its arms swing a sword,
 * the two animations authored in separate layers and composed in the Main Anim Graph.
 *
 * <p>Runs against the Quaternius Universal Animation Library mannequin (CC0) — 46 animations on
 * one 53-joint rig, which is the first fixture in this project that can express the question at
 * all: the fox is a quadruped with three locomotion cycles, and the two Mixamo humanoids carry
 * exactly one animation each.
 *
 * <p><b>The assertion is per joint, not per pixel.</b> "The picture changed" would also be true if
 * the upper layer had simply replaced the lower one, which is the failure this feature is most
 * likely to have. So the scenario freezes time, dials the upper body's weight between 0 and 1, and
 * checks that every leg joint lands in <i>exactly</i> the same place while the arms move — which is
 * only possible if the two layers composed through the mask.
 */
@LDLRegisterClient(name = "es_body_split", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class UpperLowerBodyScenario implements UIScenario {

    private static final String LEGS_ONLY = "es.body_split.legs_only";
    private static final String COMBINED = "es.body_split.combined";
    /** Joint positions are in model space and the rig is roughly 2 units tall. */
    private static final float SAME = 1e-4f;
    private static final float MOVED = 1e-2f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "layers").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1200)
                .check("the mannequin's animation library imported", ctx -> {
                    boolean ok = EsFixtures.clipRef("Jog_Fwd_Loop") != null
                            && EsFixtures.clipRef("Sword_Attack") != null
                            && EsFixtures.clipRef("Spell_Simple_Shoot") != null;
                    ctx.log("Jog_Fwd_Loop=" + EsFixtures.clipRef("Jog_Fwd_Loop")
                            + " Sword_Attack=" + EsFixtures.clipRef("Sword_Attack"));
                    return ok;
                })
                .step("author LowerBody + UpperBody layers, chained in the Main Anim Graph",
                        EsFixtures::createAndOpenBodySplitBlueprint)
                .waitUntil("the preview compiled a live instance", ctx -> instance(ctx) != null)
                .waitUntil("and the humanoid rig is bound", ctx -> {
                    Skeleton skeleton = skeleton(ctx);
                    return skeleton != null && skeleton.indexOf(EsFixtures.UPPER_BODY_ROOT) >= 0;
                });

        s.group("both layers compiled and the graph composes them", g -> g
                .check("two layers, declared with the signatures the call sites expect", ctx -> {
                    var graph = instance(ctx).binding().graph();
                    ctx.log("layers = " + graph.layerNames());
                    return graph.layerNames().containsAll(List.of("LowerBody", "UpperBody"))
                            && graph.layerInputs("LowerBody").isEmpty()
                            && graph.layerInputs("UpperBody").equals(List.of("Base"));
                })
                .check("the branch filter resolved against the real skeleton", ctx -> {
                    // an unresolved bone name expands to an all-zero mask, which looks exactly like
                    // "the layer does nothing" from the viewport
                    var diagnostics = instance(ctx).binding().diagnostics();
                    ctx.log("binding diagnostics = " + diagnostics);
                    return diagnostics.stream().noneMatch(d -> d.contains("branch filter"));
                }));

        s.group("legs and arms really are driven by different layers", g -> g
                // let the attack get mid-swing, then stop the clock: with dt frozen at zero the
                // pose still recomputes, so the only thing that changes between the two captures
                // is the weight — no playback drift to explain away a difference
                .settleMs(1200)
                .step("freeze the clock", ctx -> driver(ctx).pause())
                .settleMs(300)
                .step("dial the upper body out and capture the pose",
                        ctx -> ctx.put(LEGS_ONLY, capture(ctx, 0f)))
                .settleMs(200)
                .step("dial it back in and capture again",
                        ctx -> ctx.put(COMBINED, capture(ctx, 1f)))
                .settleMs(200)
                .check("every LEG joint is in exactly the same place", ctx -> {
                    Vector3f[] legsOnly = ctx.get(LEGS_ONLY);
                    Vector3f[] combined = ctx.get(COMBINED);
                    Skeleton skeleton = skeleton(ctx);
                    float worst = 0f;
                    String worstJoint = "";
                    for (String joint : EsFixtures.LEG_JOINTS) {
                        int i = skeleton.indexOf(joint);
                        if (i < 0) {
                            ctx.log("missing joint " + joint);
                            return false;
                        }
                        float moved = legsOnly[i].distance(combined[i]);
                        if (moved > worst) {
                            worst = moved;
                            worstJoint = joint;
                        }
                    }
                    ctx.log("worst leg movement = " + worst + " at " + worstJoint);
                    return worst < SAME;
                })
                .check("and every ARM joint moved", ctx -> {
                    Vector3f[] legsOnly = ctx.get(LEGS_ONLY);
                    Vector3f[] combined = ctx.get(COMBINED);
                    Skeleton skeleton = skeleton(ctx);
                    float least = Float.MAX_VALUE;
                    String leastJoint = "";
                    for (String joint : EsFixtures.ARM_JOINTS) {
                        int i = skeleton.indexOf(joint);
                        if (i < 0) {
                            ctx.log("missing joint " + joint);
                            return false;
                        }
                        float moved = legsOnly[i].distance(combined[i]);
                        if (moved < least) {
                            least = moved;
                            leastJoint = joint;
                        }
                    }
                    ctx.log("least arm movement = " + least + " at " + leastJoint);
                    return least > MOVED;
                })
                .step("restart playback", ctx -> driver(ctx).play()));

        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        s.group("what it looks like", g -> g
                // a 22%-wide pane renders the character about 80px tall, which is not a look at
                // anything — maximise the viewport so the two poses can actually be compared
                .step("maximise the viewport", ctx -> EsUiTest.blueprintView(ctx).toggleMaximizedPreview())
                .settleMs(500)
                .step("upper body off — pure running", ctx -> setUpperAlpha(ctx, 0f))
                .settleMs(700)
                .screenshot("80_lower_body_only")
                .step("upper body on — running while attacking", ctx -> setUpperAlpha(ctx, 1f))
                .settleMs(700)
                .screenshot("81_upper_and_lower"));

        s.group("swapping the upper body layer for another blueprint's", g -> g
                .step("link the spell-casting blueprint", ctx ->
                        driver(ctx).setLayerRefs(List.of(EsFixtures.bodySplitOverlayRef())))
                .waitUntil("the link took",
                        ctx -> instance(ctx).linkedImplementation("UpperBody") != null)
                .settleMs(900)
                .check("the legs are still driven by OUR LowerBody layer", ctx -> {
                    // the overlay only implements UpperBody, so LowerBody must still be ours —
                    // if linking had replaced the whole graph the legs would have stopped running
                    return instance(ctx).linkedImplementation("LowerBody") == null;
                })
                .screenshot("82_upper_body_swapped"));
    }

    // ---- helpers

    private static AnimationBlueprintComponent driver(TestContext ctx) {
        return EsUiTest.previewDriver(ctx);
    }

    private static AnimGraphInstance instance(TestContext ctx) {
        AnimationBlueprintComponent driver = driver(ctx);
        return driver == null ? null : driver.instance();
    }

    private static Skeleton skeleton(TestContext ctx) {
        AnimationBlueprintComponent driver = driver(ctx);
        return driver == null ? null : driver.poseSkeleton();
    }

    private static void setUpperAlpha(TestContext ctx, float alpha) {
        AnimGraphInstance inst = instance(ctx);
        if (inst != null) {
            int slot = inst.paramIndex("UpperAlpha");
            if (slot >= 0) {
                inst.setFloat(slot, alpha);
            }
        }
    }

    /** Sets the weight, re-evaluates on the spot, and reads every joint's model-space position. */
    private static Vector3f[] capture(TestContext ctx, float alpha) {
        setUpperAlpha(ctx, alpha);
        // evaluate here rather than waiting for the next frame: the pose the frame produces is the
        // one this call makes, and reading it later would race the settle
        AnimationBlueprintComponent driver = driver(ctx);
        // both halves — updateFrame alone only prepares; see AnimationBlueprintComponent#advance
        driver.advance(0f);
        ModelPose pose = driver.modelPose();
        Vector3f[] positions = new Vector3f[pose.size()];
        for (int joint = 0; joint < pose.size(); joint++) {
            positions[joint] = pose.matrix(joint).getTranslation(new Vector3f());
        }
        return positions;
    }
}
