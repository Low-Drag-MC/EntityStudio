package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.InputOutputPortsNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.HumanoidArm;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The Enum Constant node as an author meets it: which enum is a search over every enum a function takes or gives back,
 * found by its name or by what one of its values is called; picking one lists its values and types the pin.
 *
 * <p>What the node gives is {@code AnimationBlueprintMembersGameTest}'s; this is whether the dozens of enums can be
 * found at all.
 */
@LDLRegisterClient(
        name = "es_enum_constant",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EnumConstantScenario implements UIScenario {

    private static final String ASSET = "UiTestEnumConstant";
    private static final String USE = ItemUseAnimation.class.getName();
    private static final String ARM = HumanoidArm.class.getName();

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "create and open a script holding an Enum Constant",
                        ctx -> EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null && node(ctx) != null)
                .step(
                        "bring its tab to the front",
                        ctx -> scriptView(ctx).getViewContainer().selectView(scriptView(ctx)));
        EsUiTest.collapseScene(s, EnumConstantScenario::scriptView);
        // into the visible canvas, clear of the panels in its corners — see AINodesScenario
        s.step("bring the node into the visible canvas", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    node(ctx)
                            .setPosition(view.getContentViewContainer()
                                    .worldToLocalLayoutOffset(
                                            new Vector2f(view.getPositionX() + 190f, view.getPositionY() + 80f)));
                    view.clearAllSelected();
                })
                .settleMs(500);

        s.timeoutMs(5_000)
                .waitUntil("which enum is a search", ctx -> enumSearch(ctx) != null)
                .check("found by a value's name: 'bow' finds the item use animation, not the arm", ctx -> {
                    List<String> found = found(ctx, "bow");
                    ctx.log("'bow' finds " + found);
                    return found.contains(USE) && !found.contains(ARM);
                })
                .check("and by the enum's own: 'humanoid' finds the arm", ctx -> {
                    List<String> found = found(ctx, "humanoid");
                    ctx.log("'humanoid' finds " + found);
                    return found.contains(ARM) && !found.contains(USE);
                });
        s.step("open it and type 'bow'", ctx -> {
                    var search = enumSearch(ctx).searchComponent;
                    search.show();
                    search.textField.setText("bow", true);
                })
                .settleMs(800)
                .screenshot("ec_01_search_bow");
        s.step("pick the item use animation", ctx -> {
            var search = enumSearch(ctx).searchComponent;
            search.hide();
            search.setSelected(USE, true);
        });
        s.timeoutMs(5_000)
                .waitUntil("it is the node's enum, its values listed and its pin typed", ctx -> {
                    Object picked = option(node(ctx), EsScriptNodes.ENUM_OPTION);
                    PortModel out = node(ctx).getOutputsById().get("out");
                    ctx.log("enum " + picked + ", pin " + (out == null ? null : out.getDataType()));
                    return USE.equals(picked)
                            && out != null
                            && out.getDataType() == ItemUseAnimation.class
                            && shown(valueSelector(ctx));
                })
                .screenshot("ec_02_picked");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the script back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(ScriptResource.INSTANCE);
            if (provider == null) {
                return;
            }
            List<IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            doomed.forEach(provider::removeResource);
        });
    }

    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addNode(model, EsScriptNodes.EnumConstant.class, new Vector2f(0, 0));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static List<String> found(TestContext ctx, String word) {
        List<String> found = new ArrayList<>();
        enumSearch(ctx).search(word, found::add);
        return found;
    }

    /** The search offering the enums. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<String> enumSearch(TestContext ctx) {
        List<SearchComponentConfigurator<?>> searches = collect(scriptView(ctx), SearchComponentConfigurator.class);
        for (SearchComponentConfigurator<?> search : searches) {
            List<String> found = new ArrayList<>();
            ((SearchComponentConfigurator<String>) search).search("", found::add);
            if (found.contains(USE)) {
                return (SearchComponentConfigurator<String>) search;
            }
        }
        return null;
    }

    /** Drawn: it and everything holding it displayed — the Value row's frame is hidden until an enum is chosen. */
    private static boolean shown(@Nullable UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return element != null;
    }

    /** The Value row once the item use animation is picked: its values to choose from. */
    @Nullable
    private static SelectorConfigurator<?> valueSelector(TestContext ctx) {
        List<SelectorConfigurator<?>> rows = collect(scriptView(ctx), SelectorConfigurator.class);
        for (SelectorConfigurator<?> row : rows) {
            if (row.selector.getCandidates().contains(ItemUseAnimation.BOW.name())) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static NodeModel node(TestContext ctx) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsScriptNodes.EnumConstant
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    @Nullable
    private static Object option(NodeModel node, String id) {
        if (node instanceof InputOutputPortsNodeModel io) {
            for (NodeOption option : io.getNodeOptions()) {
                if (id.equals(option.id) && option.portModel.getEmbeddedValue() != null) {
                    return option.portModel.getEmbeddedValue().getValue();
                }
            }
        }
        return null;
    }

    @Nullable
    private static GraphEditorView scriptView(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof GraphEditorView graph && graph.getGraph() instanceof EsScriptGraph) {
                return graph;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> collect(@Nullable UIElement root, Class<?> type) {
        List<T> out = new ArrayList<>();
        if (root != null) {
            for (UIElement child : root.getChildren()) {
                if (type.isInstance(child)) {
                    out.add((T) child);
                }
                out.addAll(collect(child, type));
            }
        }
        return out;
    }
}
