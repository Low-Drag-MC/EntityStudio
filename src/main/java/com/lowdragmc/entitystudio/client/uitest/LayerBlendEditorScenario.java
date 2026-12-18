package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.find;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.DeadBlendingNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LayeredBlendPerBoneNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.InertialBlendEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SplitView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphInspector;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/**
 * Where an author sets a layer's fades and the two transition nodes' settings (design doc 92). A layer's Details: a
 * fade-in and a fade-out time, each off until switched on (off is "the other side decides", not a number to type),
 * and a blend profile each; a time switched on starts at 0.2 s, can be typed, and is saved with the blueprint. The
 * Inertialization and Dead Blending nodes' Details in their categories, and the Layered Blend per Bone's new settings,
 * which reach the running preview and are saved.
 */
@LDLRegisterClient(
        name = "es_layer_blend_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LayerBlendEditorScenario implements UIScenario {

    private static final String ASSET = "es_uitest_layer_blend";
    private static final String OWN_LAYER = "es.lbe_own_layer";
    private static final String REF = "es.lbe_ref";
    private static final String IN_SET = "#es_abp_layer_blend_in_set";
    private static final String OUT_SET = "#es_abp_layer_blend_out_set";
    private static final String IN_TIME = "#es_abp_layer_blend_in_time";
    private static final String OUT_TIME = "#es_abp_layer_blend_out_time";
    private static final String MESH_SPACE = "es.layered_blend.mesh_space_rotation_blend";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);
        s.step("open a blueprint implementing the player's layers, with a layer of its own", ctx -> {
            AnimationBlueprint blueprint = fixture();
            ctx.put(OWN_LAYER, blueprint.layers().getLast().name());
            var path = EsUiTest.addAndOpen(
                    ctx,
                    AnimationBlueprintResource.INSTANCE,
                    ASSET,
                    AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
            ctx.put(REF, path.getPathWithType());
        });
        s.timeoutMs(20_000).waitUntil("its preview runs both transition nodes and the layered blend", ctx -> {
            AnimGraphInstance preview = view(ctx) == null ? null : view(ctx).debugInstance();
            return preview != null
                    && preview.nodesOf(InertializationNode.class).size() == 1
                    && preview.nodesOf(DeadBlendingNode.class).size() == 1
                    && preview.nodesOf(LayeredBlendPerBoneNode.class).size() == 1;
        });

        // ---- a layer's fades
        EsUiTest.clickPoint(s, "select the Idle layer", EsUiTest.at("#" + layerRow(PlayerAnimLayers.IDLE)));
        s.timeoutMs(5_000).waitUntil("its Details have the fade rows", ctx -> ctx.exists(IN_SET));
        s.check("⭐ four rows: a time and a profile for each side", ctx -> {
            ConfiguratorGroup group = group(ctx, "es.abp.layer.blend");
            int rows = group == null ? -1 : group.getConfigurators().size();
            ctx.log("rows " + rows);
            return rows == 4 && ctx.exists(OUT_SET);
        });
        s.check(
                "⭐ both times off, and no number shown for either: the other side decides",
                ctx -> !on(ctx, IN_SET) && !on(ctx, OUT_SET) && !shown(ctx, IN_TIME) && !shown(ctx, OUT_TIME));
        s.check("⭐ which the row says in full at the pane's default width", ctx -> {
            Label words = follow(ctx.el(IN_SET).element());
            float needed = words == null ? -1f : ctx.mc().font.width(words.getText());
            float has = words == null ? 0f : ElementBounds.of(words).width();
            ctx.log("the words need " + needed + ", have " + has);
            return words != null && needed > 0f && needed <= has;
        });
        s.screenshot("layer_blend_unset");

        EsUiTest.clickPoint(s, "switch the fade-in time on", EsUiTest.at(IN_SET));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ it starts at 0.2 s and shows it",
                        ctx -> idle(ctx).blend().blendInTime() == 0.2f
                                && shown(ctx, IN_TIME)
                                && text(ctx, IN_TIME).startsWith("0.2"));
        s.check("the fade-out is still off", ctx -> idle(ctx).blend().blendOutTime() < 0f && !shown(ctx, OUT_TIME));
        EsUiTest.clickPoint(s, "click the time", EsUiTest.at(IN_TIME));
        s.key(GLFW.GLFW_KEY_A, Keys.MOD_CONTROL);
        s.key(Keys.BACKSPACE);
        s.type("0.35");
        s.key(Keys.ENTER);
        s.timeoutMs(5_000).waitUntil("⭐ typed: 0.35 s", ctx -> idle(ctx).blend().blendInTime() == 0.35f);
        s.settleMs(300).screenshot("layer_blend_in_set");

        // ---- the two transition nodes' Details
        s.step("select the Inertialization node", ctx -> select(ctx, InertialBlendEditorNodes.Inertialization.class));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ its Details: the blend profile, filter and blending categories",
                        ctx -> group(ctx, InertialBlendEditorNodes.Inertialization.PROFILE_CATEGORY) != null
                                && group(ctx, InertialBlendEditorNodes.Inertialization.FILTER_CATEGORY) != null
                                && group(ctx, InertialBlendEditorNodes.Inertialization.BLENDING_CATEGORY) != null);
        s.settleMs(300).screenshot("inertialization_details");
        s.step("select the Dead Blending node", ctx -> select(ctx, InertialBlendEditorNodes.DeadBlending.class));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ its Details: the blending, filter and extrapolation categories",
                        ctx -> group(ctx, InertialBlendEditorNodes.DeadBlending.BLENDING_CATEGORY) != null
                                && group(ctx, InertialBlendEditorNodes.DeadBlending.FILTER_CATEGORY) != null
                                && group(ctx, InertialBlendEditorNodes.DeadBlending.EXTRAPOLATION_CATEGORY) != null);
        s.settleMs(300).screenshot("dead_blending_details");

        // ---- the layered blend's settings
        s.step("select the Layered Blend per Bone", ctx -> select(ctx, LayeredBlendPerBoneEditorNode.class));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its Settings category, Mesh Space Rotation Blend off",
                        ctx -> group(ctx, LayeredBlendPerBoneEditorNode.SETTINGS_CATEGORY) != null
                                && row(ctx, MESH_SPACE) instanceof BooleanConfigurator box
                                && !box.toggle.isOn());
        s.settleMs(300).screenshot("layered_blend_settings");
        EsUiTest.clickPoint(s, "tick Mesh Space Rotation Blend", ctx -> {
            var bounds = ElementBounds.of(((BooleanConfigurator) row(ctx, MESH_SPACE)).toggle);
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.timeoutMs(10_000).waitUntil("⭐ the running preview's node blends in mesh space", ctx -> {
            AnimGraphInstance preview = view(ctx).debugInstance();
            var nodes = preview == null
                    ? List.<LayeredBlendPerBoneNode>of()
                    : preview.nodesOf(LayeredBlendPerBoneNode.class);
            return nodes.size() == 1 && nodes.getFirst().settings().meshSpaceRotationBlend;
        });

        // ---- saved, and read back
        s.step("save", ctx -> ctx.require("saved", view(ctx).saveDocument()));
        s.check("⭐ read back: Idle fades in over 0.35 s, its fade-out left to the other side", ctx -> {
            IRLayerBlend blend = savedLayer(ctx, PlayerAnimLayers.IDLE);
            ctx.log("saved Idle " + blend);
            return blend != null
                    && blend.blendInTime() == 0.35f
                    && blend.blendOutTime() < 0f
                    && blend.blendInProfile().isEmpty();
        });
        s.check("⭐ and the layered blend in mesh space", ctx -> {
            IRNode layered = savedNode(ctx, NodeTypeIds.LAYERED_BLEND_PER_BONE);
            ctx.log("saved layered blend " + (layered == null ? null : layered.options()));
            return layered != null && Boolean.TRUE.equals(layered.options().get("meshSpaceRotationBlend"));
        });

        EsUiTest.clickPoint(s, "select Idle again", EsUiTest.at("#" + layerRow(PlayerAnimLayers.IDLE)));
        s.timeoutMs(5_000).waitUntil("its fade-in is on, at 0.35 s", ctx -> on(ctx, IN_SET) && shown(ctx, IN_TIME));
        EsUiTest.clickPoint(s, "switch it off", EsUiTest.at(IN_SET));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ off: unset again, and its number hidden",
                        ctx -> idle(ctx).blend().blendInTime() < 0f && !shown(ctx, IN_TIME));

        EsUiTest.clickPoint(
                s, "select the blueprint's own layer", ctx -> EsUiTest.at("#" + layerRow(ctx.get(OWN_LAYER)))
                        .apply(ctx));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ its own layer has the same four rows, under its name and inputs",
                        ctx -> group(ctx, "es.abp.layer.blend") != null
                                && group(ctx, "es.abp.layer.blend")
                                                .getConfigurators()
                                                .size()
                                        == 4
                                && ctx.exists(IN_SET)
                                && !on(ctx, IN_SET));
        s.settleMs(300).screenshot("own_layer_blend");

        // the words that stand in for an unset time are the row's longest: narrowed, they stay one line between the
        // name and the switch, rolling on hover as the outliner's names do, rather than running under the switch
        EsUiTest.drag(
                s,
                "drag the Details pane's left edge right",
                ctx -> {
                    ElementBounds pane = ElementBounds.of(detailsPane(ctx).second);
                    return new float[] {pane.x() - 1f, pane.centerY()};
                },
                ctx -> {
                    ElementBounds pane = ElementBounds.of(detailsPane(ctx).second);
                    return new float[] {pane.right() - 150f, pane.centerY()};
                });
        s.timeoutMs(3_000).waitUntil("the pane is narrow", ctx -> {
            float width = ElementBounds.of(detailsPane(ctx).second).width();
            ctx.log("pane width " + width);
            return width < 170f;
        });
        s.settleMs(300).check("⭐ the unset time's words: one line between the name and the switch", ctx -> {
            UIElement toggle = ctx.el(IN_SET).element();
            Label words = follow(toggle);
            if (words == null) {
                return false;
            }
            ElementBounds text = ElementBounds.of(words);
            ElementBounds box = ElementBounds.of(toggle);
            ElementBounds pane = ElementBounds.of(detailsPane(ctx).second);
            ctx.log("words " + text + ", switch " + box + ", pane " + pane);
            // the box alone is not enough: a label draws its whole line past its box unless told to clip it
            return text.right() <= box.x() + 0.5f
                    && text.x() >= pane.x()
                    && text.height() <= 14.5f
                    && !words.getStyle().overflowVisible();
        });
        s.screenshot("layer_blend_narrow");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown(
                "take the blueprint back out of the library",
                ctx -> EsFixtures.removeAsset(ctx, AnimationBlueprintResource.INSTANCE, ASSET));
    }

    /**
     * Idle plays the sneaking idle; the main graph lays a clip over another, then the two transition nodes in a row
     * before the output, so the preview runs all three.
     */
    private static AnimationBlueprint fixture() {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        blueprint.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        var idle = blueprint.layer(PlayerAnimLayers.IDLE).graph().graphModel;
        wire(idle, clip(idle, "sneak_idle", -300f), "pose", require(idle, OutputPoseEditorNode.class), "result");
        blueprint.addLayer();

        var model = main.graphModel;
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class, new Vector2f(-600f, 0f));
        wire(model, clip(model, "idle", -900f), "pose", layered, "base");
        NodeModel over = clip(model, "sneak_idle", -900f);
        over.setPosition(new Vector2f(-900f, 160f));
        wire(model, over, "pose", layered, "blend0");
        NodeModel inertialization =
                addNode(model, InertialBlendEditorNodes.Inertialization.class, new Vector2f(-350f, 0f));
        wire(model, layered, "pose", inertialization, "source");
        NodeModel deadBlending = addNode(model, InertialBlendEditorNodes.DeadBlending.class, new Vector2f(-150f, 0f));
        wire(model, inertialization, "pose", deadBlending, "source");
        wire(model, deadBlending, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    private static NodeModel clip(CustomGraphModelImpl model, String name, float x) {
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(x, 0f));
        setOption(player, "clip", PlayerModelAssets.clipRef(name));
        setOption(player, "loop", SequencePlayerEditorNode.LOOP_FORCED);
        return player;
    }

    private static String layerRow(String layer) {
        return "es_row_layer_" + layer.replaceAll("[^A-Za-z0-9_]", "_");
    }

    @Nullable
    private static ABPEditorView view(TestContext ctx) {
        return EsUiTest.blueprintView(ctx);
    }

    private static AbpLayer idle(TestContext ctx) {
        return view(ctx).blueprint().layer(PlayerAnimLayers.IDLE);
    }

    private static boolean on(TestContext ctx, String selector) {
        return ctx.exists(selector) && ctx.el(selector).element() instanceof Toggle toggle && toggle.isOn();
    }

    /** Whether the element and every element it sits in are laid out. */
    private static boolean shown(TestContext ctx, String selector) {
        if (!ctx.exists(selector)) {
            return false;
        }
        for (UIElement at = ctx.el(selector).element(); at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    private static String text(TestContext ctx, String selector) {
        return ctx.el(selector).element() instanceof TextField field ? field.getValue() : "";
    }

    private static void select(TestContext ctx, Class<?> nodeClass) {
        if (!(view(ctx).graphEditor().getCurrentView() instanceof ESAnimGraphView graph) || graph.getGraph() == null) {
            throw new IllegalStateException("no graph in front");
        }
        graph.clearAllSelected();
        NodeModel node = find((CustomGraphModelImpl) graph.getGraph().graphModel, nodeClass);
        if (node == null) {
            throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in the graph in front");
        }
        graph.addSelected(node);
    }

    /** The split whose right side holds the layer's Details. */
    private static SplitView.Horizontal detailsPane(TestContext ctx) {
        UIElement child = group(ctx, "es.abp.layer.blend");
        for (UIElement at = child == null ? null : child.getParent(); at != null; at = at.getParent()) {
            if (at instanceof SplitView.Horizontal split && contains(split.second, child)) {
                return split;
            }
        }
        throw new IllegalStateException("the layer's Details are in no split");
    }

    private static boolean contains(UIElement ancestor, UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** The words beside the time's switch, in the same row. */
    @Nullable
    private static Label follow(UIElement toggle) {
        UIElement line = toggle.getParent();
        for (UIElement child : line == null ? List.<UIElement>of() : line.getChildren()) {
            if (child instanceof Label label
                    && child.isDisplayed()
                    && label.getText().getContents() instanceof TranslatableContents words
                    && words.getKey().equals("es.abp.layer.blend_follow")) {
                return label;
            }
        }
        return null;
    }

    /** The Details group labelled {@code key}, in whichever panel shows one. */
    @Nullable
    private static ConfiguratorGroup group(TestContext ctx, String key) {
        return ctx.query("*").type(ConfiguratorGroup.class).list().stream()
                .map(found -> (ConfiguratorGroup) found.element())
                .filter(group -> key.equals(labelKey(group)))
                .findFirst()
                .orElse(null);
    }

    /** The node Details row labelled {@code key}. */
    @Nullable
    private static Configurator row(TestContext ctx, String key) {
        for (var panel : ctx.query("*").type(GraphInspector.class).list()) {
            List<Configurator> rows = new ArrayList<>();
            collect(panel.element(), rows);
            for (Configurator row : rows) {
                if (key.equals(labelKey(row))) {
                    return row;
                }
            }
        }
        return null;
    }

    private static void collect(UIElement element, List<Configurator> into) {
        for (UIElement child : element.getChildren()) {
            if (child instanceof Configurator row) {
                into.add(row);
            }
            collect(child, into);
        }
    }

    @Nullable
    private static String labelKey(Configurator row) {
        return row.getLabel() != null && row.getLabel().getContents() instanceof TranslatableContents label
                ? label.getKey()
                : null;
    }

    /** The saved asset, read from the library as a fresh document, translated as the game loads it. */
    @Nullable
    private static IRGraph saved(TestContext ctx) {
        var tag = AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, ctx.<String>get(REF));
        if (tag == null) {
            return null;
        }
        return AnimGraphFrontend.translate(AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag));
    }

    @Nullable
    private static IRLayerBlend savedLayer(TestContext ctx, String name) {
        IRGraph graph = saved(ctx);
        if (graph == null) {
            ctx.log("nothing saved under " + ASSET);
            return null;
        }
        for (IRLayer layer : graph.layers()) {
            if (layer.name().equals(name)) {
                return layer.blend();
            }
        }
        return null;
    }

    @Nullable
    private static IRNode savedNode(TestContext ctx, String type) {
        IRGraph graph = saved(ctx);
        if (graph == null) {
            return null;
        }
        for (IRNode node : graph.nodes()) {
            if (node.typeId().equals(type)) {
                return node;
            }
        }
        return null;
    }
}
