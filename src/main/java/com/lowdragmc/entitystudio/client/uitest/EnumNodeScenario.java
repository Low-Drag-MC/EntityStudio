package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.EnumNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.EqualsNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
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
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Picking an enum value in a script graph: KilaGraph's Enum finds the enum by a search over the ones script functions
 * use, then offers its values; Equals given the same enum's type turns its unwired input into that enum's dropdown,
 * starting at the value the dropdown shows.
 *
 * <p>What the nodes give is {@code AnimationBlueprintMembersGameTest}'s and KilaGraph's own; this is whether the enums
 * can be found and picked at all.
 */
@LDLRegisterClient(
        name = "es_enum_node",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EnumNodeScenario implements UIScenario {

    private static final String ASSET = "UiTestEnumNode";
    private static final String USE = ItemUseAnimation.class.getName();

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
                        "create and open a script holding an Enum and an Equals",
                        ctx -> EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil(
                        "the graph editor is open on it",
                        ctx -> scriptView(ctx) != null
                                && node(ctx, EnumNode.class) != null
                                && node(ctx, EqualsNode.class) != null)
                .step(
                        "bring its tab to the front",
                        ctx -> scriptView(ctx).getViewContainer().selectView(scriptView(ctx)));
        EsUiTest.collapseScene(s, EnumNodeScenario::scriptView);
        // into the visible canvas, clear of the panels in its corners — see AINodesScenario
        s.step("bring the nodes into the visible canvas", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    var container = view.getContentViewContainer();
                    node(ctx, EnumNode.class)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 190f, view.getPositionY() + 80f)));
                    node(ctx, EqualsNode.class)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 520f, view.getPositionY() + 80f)));
                    view.clearAllSelected();
                })
                .settleMs(500);

        s.timeoutMs(5_000)
                .waitUntil("the Enum's enum is a search", ctx -> enumSearch(ctx) != null)
                .check("found by its name, among the enums script functions use", ctx -> {
                    List<String> found = found(enumSearch(ctx), "ItemUse");
                    ctx.log("'ItemUse' finds " + found);
                    return found.contains(USE);
                })
                .check("and Equals' type: any type first, then the same enum", ctx -> {
                    var search = typeSearch(ctx);
                    ctx.require("Equals has a type search", search != null);
                    List<String> all = found(search, "");
                    List<String> use = found(search, "ItemUse");
                    ctx.log("Equals' type search offers " + all.size() + ", first " + all.getFirst());
                    return all.getFirst().equals(TypeHandles.UNKNOWN.getIdentification()) && use.contains(USE);
                });
        s.step("open the Enum's search and type 'ItemUse'", ctx -> {
                    var search = enumSearch(ctx).searchComponent;
                    search.show();
                    search.textField.setText("ItemUse", true);
                })
                .settleMs(800)
                .screenshot("ec_01_enum_search");
        s.step("pick the item use animation on both", ctx -> {
            var search = enumSearch(ctx).searchComponent;
            search.hide();
            search.setSelected(TypeHandle.create(USE), true);
            typeSearch(ctx).searchComponent.setSelected(TypeHandle.create(USE), true);
        });
        s.timeoutMs(5_000)
                .waitUntil("the Enum: its values to pick, and its pin the enum's", ctx -> {
                    NodeModel node = node(ctx, EnumNode.class);
                    PortModel out = node.getOutputsById().get("out");
                    ctx.log("Enum type " + option(node, EnumNode.TYPE) + ", value " + option(node, EnumNode.VALUE)
                            + ", pin " + (out == null ? null : out.getDataType()));
                    return USE.equals(option(node, EnumNode.TYPE))
                            && ItemUseAnimation.NONE.equals(option(node, EnumNode.VALUE))
                            && out != null
                            && out.getDataType() == ItemUseAnimation.class
                            && valueSelectors(ctx) >= 1;
                })
                .waitUntil("and Equals: its second input the enum's dropdown, holding what it shows", ctx -> {
                    NodeModel node = node(ctx, EqualsNode.class);
                    PortModel in2 = node.getInputsById().get("in2");
                    Object held = in2 == null || in2.getEmbeddedValue() == null
                            ? null
                            : in2.getEmbeddedValue().getValue();
                    ctx.log("Equals in2 " + (in2 == null ? null : in2.getDataType()) + " holding " + held);
                    return in2 != null
                            && in2.getDataType() == ItemUseAnimation.class
                            && ItemUseAnimation.NONE.equals(held)
                            && valueSelectors(ctx) >= 2;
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
        GraphAuthoring.addNode(model, EnumNode.class, new Vector2f(0, 0));
        GraphAuthoring.addNode(model, EqualsNode.class, new Vector2f(300, 0));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static List<String> found(SearchComponentConfigurator<TypeHandle> search, String word) {
        List<String> found = new ArrayList<>();
        search.search(word, handle -> found.add(handle.getIdentification()));
        return found;
    }

    /** The Enum's: a type search that does not offer "any type". */
    @Nullable
    private static SearchComponentConfigurator<TypeHandle> enumSearch(TestContext ctx) {
        return typeSearchOffering(ctx, false);
    }

    /** Equals': the one that offers "any type". */
    @Nullable
    private static SearchComponentConfigurator<TypeHandle> typeSearch(TestContext ctx) {
        return typeSearchOffering(ctx, true);
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<TypeHandle> typeSearchOffering(TestContext ctx, boolean any) {
        List<SearchComponentConfigurator<?>> searches = collect(scriptView(ctx), SearchComponentConfigurator.class);
        for (SearchComponentConfigurator<?> candidate : searches) {
            if (!(candidate.searchComponent.getValue() instanceof TypeHandle)) {
                continue;
            }
            var search = (SearchComponentConfigurator<TypeHandle>) candidate;
            List<String> all = found(search, "");
            if (all.contains(USE) && all.contains(TypeHandles.UNKNOWN.getIdentification()) == any) {
                return search;
            }
        }
        return null;
    }

    /** The dropdowns offering the item use animation's values: the Enum's value, and Equals' unwired input. */
    private static int valueSelectors(TestContext ctx) {
        int count = 0;
        List<SelectorConfigurator<?>> rows = collect(scriptView(ctx), SelectorConfigurator.class);
        for (SelectorConfigurator<?> row : rows) {
            if (row.selector.getCandidates().contains(ItemUseAnimation.BOW) && shown(row)) {
                count++;
            }
        }
        return count;
    }

    /** Drawn: it and everything holding it displayed. */
    private static boolean shown(@Nullable UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return element != null;
    }

    @Nullable
    private static NodeModel node(TestContext ctx, Class<?> type) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && type.isInstance(custom.getNode())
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
