package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibrary;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.PortElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Script members in the node menu</b> (doc 47): every {@code @ScriptCallable} method and {@code @ScriptProperty}
 * field is an entry of the script editor's Add Node menu, and choosing one places a node with the member's pins,
 * title and description — nothing of it written for the node.
 *
 * <p>The game tests prove what the nodes do once placed; this is the half only the menu can show. That an author
 * typing finds the entries; that the panel beside the list is the method's javadoc; that choosing one places the
 * node it names; that a property offers a Get and — unless it is read-only — a Set; and that a wire dragged off an
 * object offers the members that can be called on it, and not one whose pin wants the component itself (Is
 * Component Enabled, a member of every component) and would refuse the wire.
 */
@LDLRegisterClient(name = "es_script_members", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ScriptMembersScenario implements UIScenario {

    /** The name this scenario writes its script under — removed again in teardown. */
    private static final String ASSET = "UiTestMembers";
    private static final String SET_COLLISION = "Set Collision Enabled";
    private static final String BREAK_HIT = "Break Hit Result";
    private static final String MATCHES_TAG = "Matches Tag";
    private static final String SET_GROUND_MODE = "Set Ground Movement Mode";
    private static final String SPAWN_FX = "Spawn FX";
    private static final String GET_FLOAT_ATTRIBUTE = "Get Float Attribute";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("collect the errors the game logs from here", ctx -> LoggedErrors.open());
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding a Get Owner", ctx ->
                        EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null && owner(ctx) != null)
                // ⚠️ the asset's name as the resource panel says it; the tab used to carry the file's type suffix
                .check("its tab is named after the asset", ctx -> {
                    String tab = EsUiTest.tabText(ctx, scriptView(ctx));
                    ctx.log("tab: '" + tab + "'");
                    return tab.equals(ASSET);
                })
                .check("with the script canvas, which is what adds the members to its menu",
                        ctx -> scriptView(ctx).getCurrentView() instanceof ScriptGraphView)
                // ⚠️ A task is held by the ability that runs it, so a character script's menu has none — the ability
                // editor's scenario places the same one from its own menu, which is what makes this absence mean it
                .check("but no ability task: Wait For Gameplay Effect Removed is not in a script's menu", ctx -> {
                    String title = MemberDocs.title(ScriptMembers.function(ScriptMembers.ref(
                            com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectRemovedTask.class,
                            "waitForGameplayEffectRemoved"))).getString();
                    TreeNode<ItemLibraryItem, Void> root = library(ctx).nodeTree.getRoot();
                    if (root == null) {
                        return false;
                    }
                    for (ITreeNode<ItemLibraryItem, Void> node : root.flatten()) {
                        if (node.getKey() != null && title.equals(node.getKey().getDisplayName().getString())) {
                            ctx.log("'" + title + "' is in a script's menu");
                            return false;
                        }
                    }
                    return true;
                });
        EsUiTest.collapseScene(s, ScriptMembersScenario::scriptView);
        // ⚠️ Into the visible canvas: a node at the graph's origin can sit under the Blackboard, whose panel then
        // takes the press aimed at the node's pin
        s.step("put the Get Owner low on the left of the visible canvas", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            owner(ctx).setPosition(view.getContentViewContainer().worldToLocalLayoutOffset(canvasPoint(ctx, 0.12f, 0.78f)));
        }).settleMs(400).step("let it move", ctx -> {});

        // ---- a function: found by typing, described by its javadoc, placed with its pins
        EsUiTest.rightClickPoint(s, "right-click the empty canvas", ctx -> toArray(canvasPoint(ctx, 0.45f, 0.3f)));
        EsUiTest.clickMenuLeaf(s, "Add Node", "Add Node");
        s.waitUntil("the node menu is open", ctx -> library(ctx).getParent() != null)
                .type("collision enabled")
                .waitUntil("typing finds Set Collision Enabled", ctx -> row(library(ctx).searchTree, SET_COLLISION) != null)
                .check("and Is Collision Enabled, the reading half", ctx -> row(library(ctx).searchTree,
                        "Is Collision Enabled") != null);
        EsUiTest.clickPoint(s, "select Set Collision Enabled",
                ctx -> centre(row(library(ctx).searchTree, SET_COLLISION)));
        s.waitUntil("the panel beside the list describes it", ctx -> !description(ctx).isEmpty())
                .check("with the method's own javadoc", ctx -> {
                    String said = description(ctx);
                    ctx.log("description: " + said);
                    return said.contains("Two states rather than Unreal's six") && said.contains("Do not gate it on authority");
                })
                .check("and says what the target means, naming the class as the menu does", ctx -> description(ctx)
                        .contains("the first " + MemberDocs.name(ColliderComponent.class).getString()));
        EsUiTest.doubleClick(s, "place Set Collision Enabled", ctx -> centre(row(library(ctx).searchTree, SET_COLLISION)));
        s.waitUntil("the menu closed and the node is in the graph", ctx -> library(ctx).getParent() == null
                        && placed(ctx, "setCollisionEnabled") != null)
                .check("titled with the method's name in words", ctx ->
                        SET_COLLISION.equals(placed(ctx, "setCollisionEnabled").getTitle().getString()))
                .check("with its signature for pins: in, the target, Enabled", ctx -> {
                    List<String> inputs = inputs(placed(ctx, "setCollisionEnabled"));
                    ctx.log("inputs " + inputs);
                    return inputs.equals(List.of(MemberNodes.TRIGGER, ScriptTargets.PORT, "enabled"));
                });

        // ---- a property: a Get, and a Set unless it is read-only
        EsUiTest.rightClickPoint(s, "right-click the canvas again", ctx -> toArray(canvasPoint(ctx, 0.45f, 0.6f)));
        EsUiTest.clickMenuLeaf(s, "Add Node again", "Add Node");
        s.waitUntil("the node menu is open again", ctx -> library(ctx).getParent() != null)
                .type("draw width")
                .waitUntil("typing finds Get Draw Width", ctx -> row(library(ctx).searchTree, "Get Draw Width") != null)
                .check("but no Set: the canvas's width is read-only to a script", ctx ->
                        row(library(ctx).searchTree, "Set Draw Width") == null)
                .typeInto(".__item-library_search-field__", "two sided")
                .waitUntil("a writable property has both", ctx -> row(library(ctx).searchTree, "Get Two Sided") != null
                        && row(library(ctx).searchTree, "Set Two Sided") != null);
        EsUiTest.doubleClick(s, "place Set Two Sided", ctx -> centre(row(library(ctx).searchTree, "Set Two Sided")));
        s.waitUntil("the Set node is in the graph", ctx -> placedOfType(ctx, MemberNodes.SetProperty.class) != null)
                .check("taking the value, and the target", ctx -> {
                    List<String> inputs = inputs(placedOfType(ctx, MemberNodes.SetProperty.class));
                    ctx.log("inputs " + inputs);
                    return inputs.equals(List.of(MemberNodes.TRIGGER, ScriptTargets.PORT, MemberNodes.VALUE));
                });

        // ---- a struct: one Break takes it apart, described by the struct's own javadoc. Top right, out of the way:
        // the node is tall, and the Get Owner below-left is where the wire is dragged from next
        EsUiTest.rightClickPoint(s, "right-click the canvas for a struct", ctx -> toArray(canvasPoint(ctx, 0.8f, 0.06f)));
        EsUiTest.clickMenuLeaf(s, "Add Node for a struct", "Add Node");
        s.waitUntil("the node menu is open for a struct", ctx -> library(ctx).getParent() != null)
                .type("break hit result")
                .waitUntil("typing finds Break Hit Result", ctx -> row(library(ctx).searchTree, BREAK_HIT) != null);
        EsUiTest.clickPoint(s, "select Break Hit Result", ctx -> centre(row(library(ctx).searchTree, BREAK_HIT)));
        s.waitUntil("the panel describes the struct", ctx -> description(ctx).contains("One thing a trace"));
        EsUiTest.doubleClick(s, "place Break Hit Result", ctx -> centre(row(library(ctx).searchTree, BREAK_HIT)));
        s.waitUntil("the Break is in the graph", ctx -> library(ctx).getParent() == null
                        && placedOfType(ctx, MemberNodes.BreakStruct.class) != null)
                .check("titled as Unreal's is", ctx ->
                        BREAK_HIT.equals(placedOfType(ctx, MemberNodes.BreakStruct.class).getTitle().getString()))
                .check("taking the hit in, and handing out what it says", ctx -> {
                    NodeModel node = placedOfType(ctx, MemberNodes.BreakStruct.class);
                    List<String> outputs = outputs(node);
                    ctx.log("inputs " + inputs(node) + ", outputs " + outputs);
                    return inputs(node).equals(List.of(MemberNodes.STRUCT)) && outputs.contains("actor")
                            && outputs.contains("impactPoint") && outputs.contains("surface");
                });

        // ---- a wire off an object offers what can be called on it
        EsUiTest.drag(s, "drag a wire off Get Owner onto empty canvas",
                ctx -> centre(ownerConnector(ctx)), ctx -> toArray(canvasPoint(ctx, 0.62f, 0.82f)));
        s.waitUntil("the menu opens for the wire", ctx -> library(ctx).getParent() != null)
                .check("offering the collider's functions, whose target takes an object", ctx -> {
                    List<String> offered = offered(library(ctx));
                    ctx.log(offered.size() + " offered, e.g. " + offered.subList(0, Math.min(12, offered.size())));
                    return offered.contains(SET_COLLISION) && offered.contains("Set Two Sided");
                })
                .check("and not Is Component Enabled, whose pin wants the component itself", ctx ->
                        !offered(library(ctx)).contains("Is Component Enabled"))
                .type("collision enabled")
                .waitUntil("typing narrows it", ctx -> row(library(ctx).searchTree, SET_COLLISION) != null);
        EsUiTest.doubleClick(s, "place it from the wire", ctx -> centre(row(library(ctx).searchTree, SET_COLLISION)));
        s.waitUntil("a second Set Collision Enabled is in the graph", ctx -> count(ctx, "setCollisionEnabled") == 2)
                .check("with the wire landed on its target", ctx -> {
                    for (NodeModel node : members(ctx, "setCollisionEnabled")) {
                        PortModel target = node.getInputsById().get(ScriptTargets.PORT);
                        for (WireModel wire : target.getConnectedWires()) {
                            if (wire.getFromPort() != null && wire.getFromPort().getNodeModel() == owner(ctx)) {
                                return true;
                            }
                        }
                    }
                    return false;
                });

        // ---- a library of static functions over values: no target, and its tag pins drawn with the tag picker
        EsUiTest.rightClickPoint(s, "right-click the canvas for a tag function", ctx -> toArray(canvasPoint(ctx, 0.3f, 0.42f)));
        EsUiTest.clickMenuLeaf(s, "Add Node for a tag function", "Add Node");
        s.waitUntil("the node menu is open for a tag function", ctx -> library(ctx).getParent() != null)
                .type("matches tag")
                .waitUntil("typing finds Matches Tag", ctx -> row(library(ctx).searchTree, MATCHES_TAG) != null);
        EsUiTest.doubleClick(s, "place Matches Tag", ctx -> centre(row(library(ctx).searchTree, MATCHES_TAG)));
        s.waitUntil("Matches Tag is in the graph", ctx -> library(ctx).getParent() == null
                        && placed(ctx, "matchesTag") != null)
                .check("a static function: no target, its parameters alone", ctx -> {
                    List<String> inputs = inputs(placed(ctx, "matchesTag"));
                    ctx.log("inputs " + inputs);
                    return inputs.equals(List.of("tagOne", "tagTwo", "exactMatch"));
                })
                // ⚠️ The pin's own editor on the node body, not the inspector's: a tag pin drawn as a text box would
                // take any typing and hand the member a tag nobody declared
                .check("its two tag pins drawn with the tag picker, on the node", ctx -> {
                    List<GameplayTagConfigurator> pickers = new ArrayList<>();
                    collect(scriptView(ctx).getCurrentView(), GameplayTagConfigurator.class, pickers);
                    long onPins = pickers.stream().filter(picker -> onAPin(ctx, picker)).count();
                    ctx.log(pickers.size() + " tag pickers, " + onPins + " on a pin");
                    return onPins == 2;
                });

        // ---- a mover's settings field: its Set node's value is a movement mode, picked from the modes movers have
        float[] free = new float[2];
        s.step("find canvas no node covers", ctx -> {
            Vector2f point = emptyCanvasPoint(ctx);
            free[0] = point.x;
            free[1] = point.y;
            ctx.log("empty canvas at " + point);
        });
        EsUiTest.rightClickPoint(s, "right-click it for a mover setting", ctx -> free);
        EsUiTest.clickMenuLeaf(s, "Add Node for a mover setting", "Add Node");
        s.waitUntil("the node menu is open for a mover setting", ctx -> library(ctx).getParent() != null)
                .type("ground movement mode")
                .waitUntil("typing finds Set Ground Movement Mode", ctx ->
                        row(library(ctx).searchTree, SET_GROUND_MODE) != null);
        EsUiTest.doubleClick(s, "place Set Ground Movement Mode",
                ctx -> centre(row(library(ctx).searchTree, SET_GROUND_MODE)));
        s.waitUntil("the Set node is in the graph", ctx -> library(ctx).getParent() == null
                        && groundModeSetter(ctx) != null)
                .check("aimed by the body it drives, taking the value", ctx -> {
                    List<String> inputs = inputs(groundModeSetter(ctx));
                    ctx.log("inputs " + inputs);
                    return inputs.equals(List.of(MemberNodes.TRIGGER, ScriptTargets.PORT, MemberNodes.VALUE));
                })
                // ⚠️ the mode list's picker on the pin itself: a text box would take any typing, and a mode id nobody has
                // does nothing, silently
                .check("its value pin draws the movement mode picker", ctx -> {
                    PortModel value = groundModeSetter(ctx).getInputsById().get(MemberNodes.VALUE);
                    List<PortElement> ports = new ArrayList<>();
                    collect(scriptView(ctx).getCurrentView(), PortElement.class, ports);
                    for (PortElement port : ports) {
                        if (port.getModel() == value) {
                            List<SearchComponentConfigurator> pickers = new ArrayList<>();
                            collect(port, SearchComponentConfigurator.class, pickers);
                            List<GameplayTagConfigurator> tagPickers = new ArrayList<>();
                            collect(port, GameplayTagConfigurator.class, tagPickers);
                            ctx.log(pickers.size() + " search pickers on the value pin, " + tagPickers.size()
                                    + " tag pickers");
                            return pickers.size() == 1 && tagPickers.isEmpty();
                        }
                    }
                    ctx.log("the value pin is not drawn");
                    return false;
                });

        // ---- an FX pin: the FX this client can see, searched — the picker is set by the client, which alone knows them
        float[] forFx = new float[2];
        s.step("find canvas no node covers, for Spawn FX", ctx -> {
            Vector2f point = emptyCanvasPoint(ctx);
            forFx[0] = point.x;
            forFx[1] = point.y;
        });
        EsUiTest.rightClickPoint(s, "right-click it for Spawn FX", ctx -> forFx);
        EsUiTest.clickMenuLeaf(s, "Add Node for Spawn FX", "Add Node");
        s.waitUntil("the node menu is open for Spawn FX", ctx -> library(ctx).getParent() != null)
                .type("spawn fx")
                .waitUntil("typing finds Spawn FX", ctx -> row(library(ctx).searchTree, SPAWN_FX) != null);
        EsUiTest.doubleClick(s, "place Spawn FX", ctx -> centre(row(library(ctx).searchTree, SPAWN_FX)));
        s.waitUntil("Spawn FX is in the graph", ctx -> library(ctx).getParent() == null
                        && placed(ctx, "spawnFX") != null)
                .check("its FX pin draws the FX search, not a text box", ctx -> {
                    PortModel fx = placed(ctx, "spawnFX").getInputsById().get("fx");
                    List<PortElement> ports = new ArrayList<>();
                    collect(scriptView(ctx).getCurrentView(), PortElement.class, ports);
                    for (PortElement port : ports) {
                        if (port.getModel() == fx) {
                            List<SearchComponentConfigurator> pickers = new ArrayList<>();
                            collect(port, SearchComponentConfigurator.class, pickers);
                            ctx.log(pickers.size() + " search pickers on the FX pin");
                            return pickers.size() == 1;
                        }
                    }
                    ctx.log("the FX pin is not drawn");
                    return false;
                });

        // ---- an attribute pin: every attribute Java registered and the library declares, searched
        float[] forAttribute = new float[2];
        s.step("find canvas no node covers, for Get Float Attribute", ctx -> {
            Vector2f point = emptyCanvasPoint(ctx);
            forAttribute[0] = point.x;
            forAttribute[1] = point.y;
        });
        EsUiTest.rightClickPoint(s, "right-click it for Get Float Attribute", ctx -> forAttribute);
        EsUiTest.clickMenuLeaf(s, "Add Node for Get Float Attribute", "Add Node");
        s.waitUntil("the node menu is open for Get Float Attribute", ctx -> library(ctx).getParent() != null)
                .type("get float attribute")
                .waitUntil("typing finds Get Float Attribute", ctx ->
                        row(library(ctx).searchTree, GET_FLOAT_ATTRIBUTE) != null);
        EsUiTest.doubleClick(s, "place Get Float Attribute",
                ctx -> centre(row(library(ctx).searchTree, GET_FLOAT_ATTRIBUTE)));
        s.waitUntil("Get Float Attribute is in the graph", ctx -> library(ctx).getParent() == null
                        && placed(ctx, "getFloatAttribute") != null)
                .check("its attribute pin draws the attribute search, not a text box", ctx -> {
                    PortModel attribute = placed(ctx, "getFloatAttribute").getInputsById().get("attribute");
                    List<PortElement> ports = new ArrayList<>();
                    collect(scriptView(ctx).getCurrentView(), PortElement.class, ports);
                    for (PortElement port : ports) {
                        if (port.getModel() == attribute) {
                            List<AttributeConfigurator> pickers = new ArrayList<>();
                            collect(port, AttributeConfigurator.class, pickers);
                            ctx.log(pickers.size() + " attribute pickers on the pin");
                            return pickers.size() == 1;
                        }
                    }
                    ctx.log("the attribute pin is not drawn");
                    return false;
                })
                .check("and nothing logged an error on the way", ctx -> {
                    List<String> errors = LoggedErrors.errors();
                    ctx.log("errors: " + errors);
                    return errors.isEmpty();
                });

        s.teardown("stop collecting errors", ctx -> LoggedErrors.close());
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the script this scenario wrote back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(ScriptResource.INSTANCE);
            if (provider == null) {
                ctx.log("no writable script provider to clean");
                return;
            }
            List<com.lowdragmc.lowdraglib2.editor.resource.IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            doomed.forEach(provider::removeResource);
        });
    }

    /** A script holding one Get Owner — an object to drag a wire off. */
    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addFunction(model, ScriptContext.class, "getOwner", new Vector2f(0, 0));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the editor ----

    @Nullable
    static GraphEditorView scriptView(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof GraphEditorView graph && graph.getGraph() instanceof EsScriptGraph) {
                return graph;
            }
        }
        return null;
    }

    static ItemLibrary library(TestContext ctx) {
        return scriptView(ctx).getCurrentView().itemLibrary;
    }

    /** A point on the canvas, as fractions of its width and height. */
    static Vector2f canvasPoint(TestContext ctx, float across, float down) {
        return canvasPoint(scriptView(ctx).getCurrentView(), across, down);
    }

    static Vector2f canvasPoint(GraphView view, float across, float down) {
        return new Vector2f(view.getPositionX() + view.getSizeWidth() * across,
                view.getPositionY() + view.getSizeHeight() * down);
    }

    static float[] toArray(Vector2f point) {
        return new float[]{point.x, point.y};
    }

    /**
     * A point of the visible canvas that no node, and none of the floating panels, covers — where a right-click opens
     * the canvas's own menu. Looked for rather than picked by hand: every section places a node where it clicked, and
     * a fixed point that was empty when written is a node's title bar two sections later.
     */
    private static Vector2f emptyCanvasPoint(TestContext ctx) {
        return emptyCanvasPoint(ctx, scriptView(ctx).getCurrentView());
    }

    /** {@link #emptyCanvasPoint(TestContext)} on any graph's canvas — an Animation Blueprint's Event Graph. */
    static Vector2f emptyCanvasPoint(TestContext ctx, GraphView view) {
        List<NodeElement> nodes = new ArrayList<>();
        collect(view, NodeElement.class, nodes);
        List<UIElement> covering = new ArrayList<>(nodes);
        covering.add(view.blackboard);
        covering.add(view.inspector);
        covering.add(view.preview);
        for (float down = 0.15f; down <= 0.85f; down += 0.05f) {
            for (float across = 0.15f; across <= 0.85f; across += 0.05f) {
                Vector2f point = canvasPoint(view, across, down);
                boolean clear = true;
                for (UIElement element : covering) {
                    if (element == null || !element.isDisplayed()) {
                        continue;
                    }
                    ElementBounds bounds = ElementBounds.of(element);
                    if (point.x > bounds.x() - 10 && point.x < bounds.right() + 10
                            && point.y > bounds.y() - 10 && point.y < bounds.bottom() + 10) {
                        clear = false;
                        break;
                    }
                }
                if (clear) {
                    return point;
                }
            }
        }
        ctx.require("some of the canvas is empty", false);
        throw new IllegalStateException();
    }

    /**
     * Where an element is drawn. ⚠️ Not {@code getPositionX()}: that is layout space, and the graph canvas is
     * scaled and panned — a press aimed at a pin's layout position lands in empty canvas.
     */
    static float[] centre(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[]{bounds.centerX(), bounds.centerY()};
    }

    // ---- the menu ----

    /** The drawn row of an entry titled {@code title}, or null while there is none. */
    @Nullable
    static UIElement row(TreeList<TreeNode<ItemLibraryItem, Void>> tree, String title) {
        for (var entry : tree.getNodeUIs().entrySet()) {
            ItemLibraryItem item = entry.getKey().getKey();
            if (item != null && title.equals(item.getDisplayName().getString())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** What the panel beside the list says. */
    static String description(TestContext ctx) {
        return EsUiTest.textOf(library(ctx).descriptionView);
    }

    /** Every entry the menu recommends for the dragged wire, by title — drawn or scrolled out of sight. */
    private static List<String> offered(ItemLibrary library) {
        List<String> titles = new ArrayList<>();
        TreeNode<ItemLibraryItem, Void> root = library.recommendationTree.getRoot();
        if (root != null) {
            for (ITreeNode<ItemLibraryItem, Void> node : root.flatten()) {
                if (node != root && node.getKey() != null) {
                    titles.add(node.getKey().getDisplayName().getString());
                }
            }
        }
        return titles;
    }

    // ---- the graph ----

    @Nullable
    private static NodeModel owner(TestContext ctx) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        String getOwner = ScriptMembers.ref(ScriptContext.class, "getOwner");
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.MemberNode<?> member
                    && getOwner.equals(member.memberRef()) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    /** The Get Owner's output dot — where a wire is dragged from. */
    private static UIElement ownerConnector(TestContext ctx) {
        PortModel port = owner(ctx).getOutputsById().get(MemberNodes.RESULT);
        List<PortElement> ports = new ArrayList<>();
        collect(scriptView(ctx).getCurrentView(), PortElement.class, ports);
        for (PortElement element : ports) {
            if (element.getModel() == port) {
                return element.getConnector().getWireDragParts().findFirst().orElseThrow();
            }
        }
        ctx.require("Get Owner's output is drawn", false);
        throw new IllegalStateException();
    }

    private static List<NodeModel> members(TestContext ctx, String member) {
        List<NodeModel> found = new ArrayList<>();
        for (var node : scriptView(ctx).getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.MemberNode<?> memberNode
                    && memberNode.memberRef().endsWith("#" + member) && node instanceof NodeModel model) {
                found.add(model);
            }
        }
        return found;
    }

    @Nullable
    private static NodeModel placed(TestContext ctx, String member) {
        List<NodeModel> found = members(ctx, member);
        return found.isEmpty() ? null : found.getFirst();
    }

    private static int count(TestContext ctx, String member) {
        return members(ctx, member).size();
    }

    /** The Set node placed for the character movement settings' ground mode, or null while there is none. */
    @Nullable
    private static NodeModel groundModeSetter(TestContext ctx) {
        String ref = ScriptMembers.ref(CharacterMovementSettings.class, "groundMovementMode");
        for (var node : scriptView(ctx).getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.SetProperty set
                    && ref.equals(set.memberRef()) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    @Nullable
    private static NodeModel placedOfType(TestContext ctx, Class<?> type) {
        for (var node : scriptView(ctx).getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && type.isInstance(custom.getNode())
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    private static List<String> inputs(NodeModel node) {
        List<String> ids = new ArrayList<>();
        for (PortModel port : node.getInputsByDisplayOrder()) {
            ids.add(port.getPortId());
        }
        return ids;
    }

    private static List<String> outputs(NodeModel node) {
        List<String> ids = new ArrayList<>();
        for (PortModel port : node.getOutputsByDisplayOrder()) {
            ids.add(port.getPortId());
        }
        return ids;
    }

    /** Whether {@code element} is a pin's own editor on a node's body — LDLib2 draws those in a {@code PortConstantEditorElement}. */
    private static boolean onAPin(TestContext ctx, UIElement element) {
        GraphView view = scriptView(ctx).getCurrentView();
        boolean onPin = false;
        for (UIElement up = element.getParent(); up != null; up = up.getParent()) {
            if (up == view.inspector) {
                return false;
            }
            onPin |= "PortConstantEditorElement".equals(up.getClass().getSimpleName());
        }
        return onPin;
    }

    static <T> void collect(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collect(child, type, out);
        }
    }
}
