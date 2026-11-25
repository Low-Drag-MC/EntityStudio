package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.BuiltInUIs;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectParameter;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.example.JavaGasExample;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderExample;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderRigExample;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredAssetDialog;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.RegistryBuiltinProvider;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigs;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputActions;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphInspector;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.ImportExternalSubgraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The Control Rig node in the blueprint editor.</b> The rig spider's blueprint is opened and its Control Rig node
 * selected, for the node and its Details to be looked at: the rig row, how the pose crosses, the Pins rows the rig
 * offers with the two the example ticks, the curve lists and the event queue.
 *
 * <p>What is asserted is the little a screenshot cannot say: the blueprint's own preview runs the rig (a node that
 * was not handed its rig in a preview would draw the idle pose and look fine), and the node offers and holds the
 * pins the example gave it. What the rows look like is what the screenshots are for.
 */
@LDLRegisterClient(
        name = "es_control_rig_node",
        group = "entitystudio_editor",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlRigNodeScenario implements UIScenario {

    private static final String NAME = "SpiderRigUi";
    private static final String ADD_AT = "es.control_rig_node.add_at";
    private static final String FRESH = "es.control_rig_node.fresh";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "editor", "animation", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.timeoutMs(60_000).waitUntil("the library can see the spider's clips", ctx -> SpiderExample.clipsReady());
        s.check(
                "the example's rig written in Java is there to be picked before the example is built",
                ctx -> ControlRigs.ids().contains(SpiderRigExample.RIG.toString()));
        s.settleMs(1500)
                .step(
                        "build the spider whose legs a rig walks",
                        ctx -> ctx.log("prefab " + SpiderRigExample.install(NAME)));
        s.settleMs(1500)
                .step(
                        "open its blueprint",
                        ctx -> EsUiTest.openByRef(ctx, AnimationBlueprintResource.INSTANCE, NAME + "Rig"));
        s.timeoutMs(40_000).waitUntil("the preview binds a rig and runs the Control Rig node", ctx -> {
            ControlRig rig = previewRig(ctx);
            return rig != null && rig.logic() instanceof WalkingRig walking && walking.legCount() == 6;
        });
        s.settleMs(1500).screenshot("01_blueprint_open");
        s.step("select the Control Rig node", ctx -> {
            if (!select(ctx)) {
                throw new IllegalStateException("the blueprint has no Control Rig node to select");
            }
        });
        s.settleMs(1200).screenshot("02_node_selected");
        s.check("the node is called by the rig's name, not by its id", ctx -> {
            ControlRigEditorNode node = node(ctx);
            String title = node == null ? "" : node.getDisplayName().getString();
            ctx.log("title '" + title + "'");
            return title.endsWith(": spider_walk");
        });
        s.check("the node offers the rig's two variables and has both as pins", ctx -> {
            ControlRigEditorNode node = node(ctx);
            if (node == null) {
                return false;
            }
            ctx.log("offered " + node.offeredPins() + ", pins " + node.pins());
            return node.offeredPins().size() == 2 && node.pins().equals(node.offeredPins());
        });
        s.check("and the preview's rig has not complained", ctx -> {
            ControlRig rig = previewRig(ctx);
            if (rig == null) {
                return false;
            }
            ctx.log("messages " + rig.context().messages());
            return !rig.hasFailed() && rig.context().messages().isEmpty();
        });
        // The lists below the fold. A row is added with the button an author presses, which is also what shows
        // whether a row lands in the option the compiler reads rather than in a list nobody saves.
        pressAdd(s, "#es_control_rig_curve_in_add", "a curve read into a variable");
        s.settleMs(400).check("the row is in the node's option, not filled in yet", ctx -> {
            String option = option(ctx, ControlRigBindings.OPTION_CURVE_INPUTS);
            ctx.log("curve inputs = '" + option + "'");
            return ">".equals(option);
        });
        s.screenshot("03_curve_row");
        pressAdd(s, "#es_control_rig_event_add", "an event of the queue");
        s.settleMs(400).check("the queue holds the forwards solve a row starts as", ctx -> {
            String option = option(ctx, ControlRigBindings.OPTION_EVENT_QUEUE);
            ctx.log("event queue = '" + option + "'");
            return RigEvents.FORWARDS_SOLVE.equals(option);
        });
        s.timeoutMs(20_000).waitUntil("and the preview's rig runs on with a queue of the node's own", ctx -> {
            ControlRig rig = previewRig(ctx);
            return rig != null && !rig.hasFailed() && rig.context().messages().isEmpty();
        });
        s.screenshot("04_event_row");

        // The way a node is first set up: put down bare, then given its rig. Its Details were built when it was
        // selected, with no rig to offer anything, and have to follow the rig chosen after.
        s.step("put down a second Control Rig node", ctx -> {
            ESAnimGraphView graph = graphView(ctx);
            ctx.require("the blueprint's graph is open", graph != null);
            ctx.put(
                    FRESH,
                    GraphAuthoring.addNode(
                            graph.getGraph().graphModel, ControlRigEditorNode.class, new Vector2f(-200, 420)));
        });
        // selected a moment later, once the view has an element for it: one selected in the step that made it is
        // marked selected with nothing there yet to fill the Details from
        s.settleMs(600).step("select it", ctx -> {
            ESAnimGraphView graph = graphView(ctx);
            ctx.require("the blueprint's graph is open", graph != null);
            graph.clearAllSelected();
            graph.addSelected(ctx.<NodeModel>get(FRESH));
        });
        s.timeoutMs(10_000)
                .waitUntil("with no rig, its Details have nothing to make a pin of", ctx -> pinBoxes(ctx) == 0);
        s.step(
                "choose its rig",
                ctx -> GraphAuthoring.setOption(
                        ctx.<NodeModel>get(FRESH), ControlRigEditorNode.OPTION_RIG, SpiderRigExample.RIG.toString()));
        s.timeoutMs(10_000).waitUntil("the Details now offer the rig's two variables", ctx -> pinBoxes(ctx) == 2);
        s.step("tick the first", ctx -> {
            ControlRigEditorNode node = (ControlRigEditorNode) ((ICustomNodeModel) ctx.<NodeModel>get(FRESH)).getNode();
            node.setPin(node.offeredPins().getFirst(), true);
        });
        s.timeoutMs(10_000).waitUntil("and the node has a pin for it, at the variable's own value", ctx -> {
            NodeModel fresh = ctx.get(FRESH);
            ControlRigEditorNode node = (ControlRigEditorNode) ((ICustomNodeModel) fresh).getNode();
            String port = ControlRigBindings.pinPort(node.offeredPins().getFirst());
            for (var input : fresh.getInputPorts()) {
                if (port.equals(input.getPortId())) {
                    return true;
                }
            }
            return false;
        });
        s.settleMs(800).screenshot("05_a_new_node_given_its_rig");

        // A rig of the library dragged from the Resources panel onto the canvas: a node that runs it.
        s.step("write a rig into the library", ctx -> ctx.log("prefab " + SpiderRigExample.installGraph(NAME + "G")));
        s.step("arm a drag of it, as its tile in the Resources panel makes", ctx -> {
            String wanted = NAME + "G" + SpiderRigExample.RIG_ASSET_SUFFIX;
            for (var entry : AssetLookup.listEntries(ControlRigResource.INSTANCE)) {
                if (AssetLookup.displayName(entry.getKey()).equals(wanted)) {
                    ctx.put(DROPPED, entry.getKey().getPathWithType());
                    EsUiTest.armObjectDrag(ctx, new DraggedAsset(entry.getValue(), entry.getKey()), wanted);
                    return;
                }
            }
            ctx.require("the rig is in the library", false);
        });
        EsUiTest.drag(s, "drop it on the canvas", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
            ESAnimGraphView graph = graphView(ctx);
            ctx.require("the blueprint's graph is open", graph != null);
            ElementBounds bounds = ElementBounds.of(graph);
            return new float[] {bounds.x() + bounds.width() * 0.35f, bounds.y() + bounds.height() * 0.8f};
        });
        s.timeoutMs(5_000).waitUntil("a Control Rig node that runs that rig, called by its name", ctx -> {
            ESAnimGraphView graph = graphView(ctx);
            String ref = ctx.get(DROPPED);
            for (var model : graph.getGraph().graphModel.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof ControlRigEditorNode node
                        && node.rig().equals(ref)) {
                    String title = node.getDisplayName().getString();
                    ctx.log("dropped node '" + title + "'");
                    return title.endsWith(": " + NAME + "G" + SpiderRigExample.RIG_ASSET_SUFFIX);
                }
            }
            return false;
        });
        s.settleMs(800).screenshot("06_a_rig_dropped_on_the_canvas");

        // The rig written in Java, as every kind lists what Java registered: in its page's registered folder.
        s.check("the Java rig is in the Control Rigs page's registered folder, standing in for code", ctx -> {
            var entry = registeredRig();
            ctx.log("entry " + (entry == null ? null : entry.path()));
            return entry != null
                    && entry.provider() instanceof RegisteredFolders.Folder<?> folder
                    && folder.isStandIn(entry.path());
        });
        s.check("which no lookup hands over as a rig file, by either name", ctx -> {
            String id = SpiderRigExample.RIG.toString();
            return AssetLookup.findByRef(ControlRigResource.INSTANCE, id) == null
                    && AssetLookup.findByRef(ControlRigResource.INSTANCE, RegistryRefs.pickerRef(id)) == null;
        });
        s.check("and that cannot be copied: a copy would be an empty rig under its name", ctx -> {
            var entry = registeredRig();
            return entry != null && !entry.provider().canCopy(entry.path());
        });
        s.step("arm a drag of its tile", ctx -> {
            var entry = registeredRig();
            ctx.require("the rig is in the registered folder", entry != null);
            ctx.put(DROPPED, entry.path().getPathWithType());
            EsUiTest.armObjectDrag(ctx, new DraggedAsset(entry.getResource(), entry.path()), "spider_walk");
        });
        EsUiTest.drag(s, "drop it on the canvas", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
            ESAnimGraphView graph = graphView(ctx);
            ctx.require("the blueprint's graph is open", graph != null);
            ElementBounds bounds = ElementBounds.of(graph);
            return new float[] {bounds.x() + bounds.width() * 0.65f, bounds.y() + bounds.height() * 0.8f};
        });
        s.timeoutMs(5_000).waitUntil("a node that runs the Java rig, named and offering its variables", ctx -> {
            ESAnimGraphView graph = graphView(ctx);
            String ref = ctx.get(DROPPED);
            for (var model : graph.getGraph().graphModel.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof ControlRigEditorNode node
                        && node.rig().equals(ref)) {
                    String title = node.getDisplayName().getString();
                    ctx.log("dropped node '" + title + "', offered " + node.offeredPins());
                    // the variables come from the rig the panel's spelling resolves to, through the asset library
                    return title.endsWith(": spider_walk") && node.offeredPins().size() == 2;
                }
            }
            return false;
        });
        s.settleMs(800).screenshot("07_the_java_rig_dropped_on_the_canvas");
        s.step("double-click its tile", ctx -> {
            var entry = registeredRig();
            ctx.require("the rig is in the registered folder", entry != null);
            var container = ControlRigResource.INSTANCE.createResourceProviderContainer(entry.provider());
            container.setEditor(EsUiTest.editor(ctx));
            container.editResource(entry.path());
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "a page says what it is",
                        ctx -> ctx.query("#es_registered_asset").count() == 1);
        s.check("including the variables a node can set", ctx -> {
            String page = page(ESAssetKinds.CONTROL_RIG, SpiderRigExample.RIG.toString());
            ctx.log(page);
            ControlRigEditorNode node = node(ctx);
            return node != null && node.offeredPins().stream().allMatch(pin -> page.contains(pin.name()));
        });
        s.settleMs(800).screenshot("08_what_the_java_rig_is");
        s.step("close it", ctx -> ((Dialog) ctx.el("#es_registered_asset").element()).close());

        // the rule is every kind's, not the rig's: the built-in actions are a value, listed as one
        s.check("the built-in input actions are in their page's registered folder as values", ctx -> {
            for (var entry : InputActionResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                if (entry.provider() instanceof RegisteredFolders.Folder<?> folder
                        && BuiltinInputs.MOVE.equals(entry.getResourceName())) {
                    return !folder.isStandIn(entry.path())
                            && entry.getResource() == InputActions.get(BuiltinInputs.MOVE);
                }
            }
            return false;
        });
        s.step(
                "register an input action with the editor open",
                ctx -> InputActions.register(LATE_ACTION, new InputActionDef()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its page's registered folder lists it",
                        ctx -> registeredEntry(InputActionResource.INSTANCE, LATE_ACTION) != null);

        s.check("a Java move's page is under its own name and lists its pins", ctx -> {
            String id = MoveGraphs.LAUNCH.toString();
            String page = page(ESAssetKinds.MOVE_GRAPH, id);
            ctx.log(page);
            MoveGraphs.Entry move = MoveGraphs.get(id);
            return move != null
                    && !move.parameters().isEmpty()
                    && move.parameters().stream().allMatch(pin -> page.contains(pin.name()))
                    && !RegisteredAssetDialog.nameOf(ESAssetKinds.MOVE_GRAPH, id)
                            .equals(id);
        });
        s.check("a Java formula's page lists what it reads", ctx -> {
            String page = page(ESAssetKinds.CALCULATION, DamageExecution.ID);
            ctx.log(page);
            List<EffectParameter> reads = Executions.parametersOf(DamageExecution.ID);
            return !reads.isEmpty()
                    && reads.stream()
                            .allMatch(read -> page.contains(read.whenMissing().getString()));
        });

        // a Java interface's entry is a page in a language: made again when the language changes, the old one let go
        s.step("hold a Java interface's entry, and change the language", ctx -> {
            var card = registeredEntry(UIResource.INSTANCE, BuiltInUIs.HEALTH_BAR.toString());
            ctx.require("the interface is in the registered folder", card != null);
            ctx.put(CARD, card.getResource());
            // read by path through the library too, which keeps what a path read
            ctx.require(
                    "the library hands out the same entry",
                    UIResource.INSTANCE.getResourceInstance().getResource(card.path()) == card.getResource());
            Language was = Language.getInstance();
            ctx.put(LANGUAGE, was);
            Language.inject(new SameLanguage(was));
        });
        s.timeoutMs(5_000).waitUntil("its entry is made again, and the old one is no longer a stand-in", ctx -> {
            var card = registeredEntry(UIResource.INSTANCE, BuiltInUIs.HEALTH_BAR.toString());
            Object was = ctx.get(CARD);
            return card != null
                    && card.getResource() != was
                    && RegisteredFolders.isStandIn(card.getResource())
                    && !RegisteredFolders.isStandIn(was);
        });
        s.check("and the library hands out the new one by path, not the one it kept", ctx -> {
            var card = registeredEntry(UIResource.INSTANCE, BuiltInUIs.HEALTH_BAR.toString());
            return UIResource.INSTANCE.getResourceInstance().getResource(card.path()) == card.getResource();
        });
        s.step("put the language back", ctx -> Language.inject(ctx.<Language>get(LANGUAGE)));

        s.check(
                "a folder makes an entry when read, outlives one it cannot make, asks again once the ids change",
                ctx -> {
                    List<String> ids = new ArrayList<>(List.of("estest:broken", "estest:fine"));
                    AtomicInteger asked = new AtomicInteger();
                    AtomicInteger version = new AtomicInteger();
                    InputActionDef fine = new InputActionDef();
                    var folder = new RegistryBuiltinProvider<>(
                            "estest",
                            InputActionResource.INSTANCE.getResourceInstance(),
                            () -> List.copyOf(ids),
                            id -> {
                                if (id.equals("estest:broken")) {
                                    asked.incrementAndGet();
                                    throw new IllegalStateException("estest: an entry that cannot be listed");
                                }
                                return fine;
                            },
                            version::get);
                    var broken = folder.createSubPath("estest:broken");
                    boolean unread = asked.get() == 0 && folder.hasResource(broken);
                    boolean listed = folder.getResource(folder.createSubPath("estest:fine")) == fine
                            && folder.getResource(broken) == null
                            && !folder.hasResource(broken)
                            && asked.get() == 1;
                    boolean dropped = folder.checkAndUpdateResourceProvider()
                            && folder.iterator().next().getValue() == fine
                            && !folder.checkAndUpdateResourceProvider()
                            && asked.get() == 1;
                    ids.add("estest:more");
                    boolean grown = folder.checkAndUpdateResourceProvider()
                            && folder.getResource(broken) == null
                            && asked.get() == 2;
                    ids.clear();
                    version.incrementAndGet();
                    boolean emptied = folder.checkAndUpdateResourceProvider()
                            && !folder.iterator().hasNext();
                    ctx.log("unread " + unread + ", listed " + listed + ", dropped " + dropped + ", grown " + grown
                            + ", emptied " + emptied);
                    return unread && listed && dropped && grown && emptied;
                });
        s.step("register the Java ability example", ctx -> JavaGasExample.register());
        s.timeoutMs(5_000).waitUntil("its ability is listed, and cannot be copied: its logic is a class", ctx -> {
            var entry = registeredEntry(AbilityResource.INSTANCE, JavaGasExample.ABILITY);
            return entry != null
                    && !AbilityResource.INSTANCE
                            .createResourceProviderContainer(entry.provider())
                            .getCanCopy()
                            .test(entry.path());
        });
        s.check("a Java move dropped on a move graph's canvas is not imported into it", ctx -> {
            var entry = registeredEntry(MoveGraphResource.INSTANCE, MoveGraphs.LAUNCH.toString());
            return entry != null
                    && !new MoveGraph()
                            .canExecuteCommand(new ImportExternalSubgraphCommand(entry.path(), new Vector2f()));
        });
    }

    private static final String DROPPED = "dropped";
    private static final String CARD = "es.control_rig_node.card";
    private static final String LANGUAGE = "es.control_rig_node.language";
    private static final String LATE_ACTION = "estest:registered_late";

    /** The text of a registered entry's description page. */
    private static String page(ESAssetKind<?> kind, String id) {
        return RegisteredAssetDialog.lines(kind, id).stream()
                .map(line -> line.text().getString())
                .reduce("", (a, b) -> a + "\n" + b);
    }

    /** {@code id}'s entry in {@code resource}'s registered folder, or null. */
    @Nullable
    private static <R> ResourceInstance.ResourceEntry<R> registeredEntry(Resource<R> resource, String id) {
        for (var entry : AssetLookup.listResourceEntries(resource)) {
            if (entry.provider() instanceof RegisteredFolders.Folder<?> && id.equals(entry.getResourceName())) {
                return entry;
            }
        }
        return null;
    }

    /** The language it wraps, as a different instance: what a reload of the languages hands the game. */
    private static final class SameLanguage extends Language {
        private final Language language;

        SameLanguage(Language language) {
            this.language = language;
        }

        @Override
        public String getOrDefault(String key, String defaultValue) {
            return language.getOrDefault(key, defaultValue);
        }

        @Override
        public boolean has(String id) {
            return language.has(id);
        }

        @Override
        public boolean isDefaultRightToLeft() {
            return language.isDefaultRightToLeft();
        }

        @Override
        public FormattedCharSequence getVisualOrder(FormattedText text) {
            return language.getVisualOrder(text);
        }
    }

    /** The Java rig's entry in the Control Rigs page's registered folder, or null. */
    @Nullable
    private static ResourceInstance.ResourceEntry<CompoundTag> registeredRig() {
        return registeredEntry(ControlRigResource.INSTANCE, SpiderRigExample.RIG.toString());
    }

    @Nullable
    private static ESAnimGraphView graphView(TestContext ctx) {
        var view = EsUiTest.blueprintView(ctx);
        return view != null
                        && view.graphEditor().getCurrentView() instanceof ESAnimGraphView graph
                        && graph.getGraph() != null
                ? graph
                : null;
    }

    /** How many tick boxes the Pins rows of the Details have; -1 while there are no Pins rows at all. */
    private static int pinBoxes(TestContext ctx) {
        for (var panel : ctx.query("*").type(GraphInspector.class).list()) {
            ConfiguratorGroup pins = pinsGroup(panel.element());
            if (pins != null) {
                int boxes = 0;
                for (Configurator row : pins.getConfigurators()) {
                    if (row instanceof BooleanConfigurator) {
                        boxes++;
                    }
                }
                return boxes;
            }
        }
        return -1;
    }

    @Nullable
    private static ConfiguratorGroup pinsGroup(UIElement element) {
        for (UIElement child : element.getChildren()) {
            if (child instanceof ConfiguratorGroup group
                    && group.getLabel().getContents() instanceof TranslatableContents label
                    && label.getKey().equals("es.control_rig_node.category.pins")) {
                return group;
            }
            ConfiguratorGroup below = pinsGroup(child);
            if (below != null) {
                return below;
            }
        }
        return null;
    }

    private static void pressAdd(ScenarioBuilder s, String button, String what) {
        s.timeoutMs(10_000)
                .waitUntil("the + for " + what + " is scrolled into view", ctx -> scrolledIntoView(ctx, button));
        // Pressed at coordinates taken once, not through click(selector): the row is added on the press, the panel
        // lays itself out again, and the button is somewhere else by the time the release looks for it by name.
        s.settleMs(200).step("press it", ctx -> {
            var bounds = ctx.el(button).bounds();
            float[] at = {bounds.centerX(), bounds.centerY()};
            ctx.put(ADD_AT, at);
            ctx.input().moveTo(at[0], at[1]);
            ctx.input().mouseDown(at[0], at[1], 0);
        });
        s.settleMs(100).step("and let go", ctx -> {
            float[] at = ctx.get(ADD_AT);
            ctx.input().mouseUp(at[0], at[1], 0);
        });
    }

    /** Scrolls the panel an element sits in until the element is inside it: one notch a call, so it is polled. */
    private static boolean scrolledIntoView(TestContext ctx, String selector) {
        if (ctx.query(selector).count() == 0) {
            return false;
        }
        UIElement control = ctx.query(selector).one().element();
        UIElement clip = null;
        for (var up = control.getParent(); up != null; up = up.getParent()) {
            if (!up.getStyle().overflowVisible()) {
                clip = up;
                break;
            }
        }
        if (clip == null) {
            return true;
        }
        float top = control.getPositionY();
        float bottom = top + control.getSizeHeight();
        float viewTop = clip.getContentY();
        float viewBottom = viewTop + clip.getContentHeight();
        if (top >= viewTop && bottom <= viewBottom) {
            return true;
        }
        ctx.input()
                .scroll(
                        clip.getContentX() + clip.getContentWidth() / 2f,
                        clip.getContentY() + clip.getContentHeight() / 2f,
                        bottom > viewBottom ? -1 : 1);
        return false;
    }

    private static String option(TestContext ctx, String id) {
        ControlRigEditorNode node = node(ctx);
        return node == null ? "" : node.readStringOption(id, "");
    }

    @Nullable
    private static ControlRig previewRig(TestContext ctx) {
        AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
        AnimGraphInstance instance = driver == null ? null : driver.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(ControlRigNode.class);
        return nodes.isEmpty() || !nodes.getFirst().hasEvaluated(instance)
                ? null
                : nodes.getFirst().rig(instance);
    }

    @Nullable
    private static ControlRigEditorNode node(TestContext ctx) {
        var view = EsUiTest.blueprintView(ctx);
        if (view == null
                || !(view.graphEditor().getCurrentView() instanceof ESAnimGraphView graph)
                || graph.getGraph() == null) {
            return null;
        }
        for (var model : graph.getGraph().graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof ControlRigEditorNode node) {
                return node;
            }
        }
        return null;
    }

    private static boolean select(TestContext ctx) {
        var view = EsUiTest.blueprintView(ctx);
        if (view == null
                || !(view.graphEditor().getCurrentView() instanceof ESAnimGraphView graph)
                || graph.getGraph() == null) {
            return false;
        }
        graph.clearAllSelected();
        for (var model : graph.getGraph().graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof ControlRigEditorNode) {
                graph.addSelected(model);
                return true;
            }
        }
        return false;
    }
}
