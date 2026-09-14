package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import java.util.List;

/**
 * S3 Animation Layers end to end, in a real client: a layer authored as a document-level graph,
 * opened as its own tab, and then <b>overridden at runtime by a second blueprint</b> — the whole
 * chain of asset lookup, compile, bind and link that JUnit can only stub.
 *
 * <p>What JUnit already proves is the semantics (the base does not restart, the signature has to
 * match). What only this can prove is that the editor really produces that document, that it
 * survives the asset round trip, and that pointing the running component at another blueprint
 * changes the pose on screen.
 */
@LDLRegisterClient(name = "es_anim_layers", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AnimationLayerScenario implements UIScenario {

    private static final String SELF_POSE = "es.layer_self_pose";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "layers").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1200).step("author a blueprint that calls an animation layer",
                        EsFixtures::createAndOpenLayerBlueprint)
                .waitUntil("the preview compiled a live instance", ctx -> instance(ctx) != null);

        s.group("the layer survived the round trip as a document", g -> g
                .check("the blueprint declares UpperBody(Base)", ctx -> {
                    AbpLayer layer = layer(ctx);
                    ctx.log("layers = " + EsUiTest.blueprintView(ctx).blueprint().layers().size());
                    return layer != null && layer.inputs().equals(List.of("Base"));
                })
                .check("its body came back with its nodes and wires", ctx -> {
                    var body = layer(ctx).graph().graphModel;
                    ctx.log("layer body nodes = " + body.getNodeModels().size()
                            + ", wires = " + body.getWireModels().size());
                    return body.getNodeModels().size() >= 4 && body.getWireModels().size() >= 3;
                })
                .check("and it compiled into a linkable root", ctx ->
                        instance(ctx).binding().graph().layerNames().contains("UpperBody")));

        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        s.group("the outliner opens it as its own tab", g -> g
                .step("double click the UpperBody row", ctx -> {
                    var bounds = ctx.el(EsUiTest.row("layer_UpperBody")).bounds();
                    for (int i = 0; i < 2; i++) {
                        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), 0);
                        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), 0);
                    }
                })
                .settleMs(400)
                .check("a layer tab is in front", ctx -> {
                    var editor = layerEditor(ctx);
                    var container = editor == null ? null : editor.getViewContainer();
                    return container != null && container.isViewSelected(editor);
                })
                .check("and it is showing a layer graph, not the Main Anim Graph", ctx ->
                        layerEditor(ctx).getCurrentView().getGraph() instanceof AnimLayerGraph)
                .step("frame the graph", ctx -> layerEditor(ctx).getCurrentView().fitGraphChildren(40f))
                .settleMs(250)
                .screenshot("70_animation_layer"));

        s.group("another blueprint takes the layer over at runtime", g -> g
                .check("nothing is linked to begin with", ctx ->
                        instance(ctx).linkedImplementation("UpperBody") == null)
                // frozen for the whole group, so "the pose came back" can be an equality rather
                // than a hand-wave: with the clock running every capture differs from every other
                .step("freeze the clock", ctx -> driver(ctx).pause())
                .settleMs(300)
                .step("remember the pose the blueprint's own implementation produces",
                        ctx -> ctx.put(SELF_POSE, fingerprint(ctx)))
                .step("link the sword blueprint's UpperBody", ctx ->
                        driver(ctx).setLayerRefs(List.of(EsFixtures.layerOverlayRef())))
                .waitUntil("the link took", ctx -> instance(ctx).linkedImplementation("UpperBody") != null)
                .settleMs(600)
                .check("and the pose on screen changed", ctx -> {
                    float before = ctx.get(SELF_POSE);
                    float after = fingerprint(ctx);
                    ctx.log("self = " + before + ", linked = " + after);
                    return Math.abs(after - before) > 1e-4f;
                })
                .screenshot("71_layer_linked")
                .step("unlink it again", ctx -> driver(ctx).setLayerRefs(List.of()))
                .waitUntil("the call site is back on Self",
                        ctx -> instance(ctx).linkedImplementation("UpperBody") == null)
                .settleMs(600)
                // the POSE has to come back too. Asserting "the graph still declares UpperBody"
                // here would be asserting a compile-time constant: true before the link, during it
                // and after, so it could not fail if unlinking did nothing at all.
                .check("and the pose went back to what Self produces", ctx -> {
                    float self = ctx.get(SELF_POSE);
                    float now = fingerprint(ctx);
                    ctx.log("self = " + self + ", after unlink = " + now);
                    return Math.abs(now - self) < 1e-3f;
                })
                .step("restart playback", ctx -> driver(ctx).play()));
    }

    private static AnimationBlueprintComponent driver(TestContext ctx) {
        return EsUiTest.previewDriver(ctx);
    }

    private static AnimGraphInstance instance(TestContext ctx) {
        AnimationBlueprintComponent driver = driver(ctx);
        return driver == null ? null : driver.instance();
    }

    private static AbpLayer layer(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        return view == null ? null : view.blueprint().layer("UpperBody");
    }

    private static com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpGraphEditorView layerEditor(
            TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        AbpLayer layer = layer(ctx);
        return view == null || layer == null ? null : view.layerEditors().get(layer);
    }

    /** A cheap number that moves when the pose does — the same trick the other scenarios use. */
    private static float fingerprint(TestContext ctx) {
        AnimationBlueprintComponent driver = driver(ctx);
        var pose = driver == null ? null : driver.modelPose();
        if (pose == null) {
            return Float.NaN;
        }
        float sum = 0f;
        for (int joint = 0; joint < pose.size(); joint++) {
            var matrix = pose.matrix(joint);
            // weighted so two joints swapping translations cannot cancel out to the same number
            sum += matrix.m30() * 3f + matrix.m31() * 5f + matrix.m32() * 7f;
        }
        return sum;
    }
}
