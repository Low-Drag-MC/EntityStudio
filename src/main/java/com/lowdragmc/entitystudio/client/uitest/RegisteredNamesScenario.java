package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredAssetDialog;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.ability.tasks.SpawnActorTask;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputModifiers;
import com.lowdragmc.entitystudio.runtime.input.InputTriggers;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.style.PropertyRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

/**
 * <b>A reference to something registered in Java is shown by its name</b>: Default Controls' bindings name their
 * action by the bare id the code wrote, {@code es_move}, and the row says Move — as it does for one picked from the
 * registered folder, which is stored the other way.
 *
 * <p>Read only, as a registered asset opens: the rows are inactive and never tick, and the name was once only ever
 * written by a tick, so these rows kept the id they were first drawn with.
 *
 * <p>And the move picker lists the built-in moves by name ("Jump To"), not by id ({@code es:jump_to}), and shows a
 * graph of the author's by its name ({@code my_hop}, not {@code my_hop.move_graph}); a movement graph's Preferred Mode
 * reads as the mode's name ("Falling"), not its id.
 *
 * <p>And every option row a graph's Inspector draws has a name. The Inspector labels a row with its option's name,
 * so an option named nothing showed a bare value there.
 */
@LDLRegisterClient(
        name = "es_registered_names",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RegisteredNamesScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "input")
                .guiScale(2)
                .scenarioTimeoutMs(60_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("open the registered Default Controls", RegisteredNamesScenario::openDefaultControls)
                .timeoutMs(10_000)
                .waitUntil("its tab", ctx -> view(ctx) != null)
                .step("every group open", ctx -> openAll(view(ctx)))
                .settleMs(300)
                .timeoutMs(5_000)
                .waitUntil("each binding's action is named, not spelled by its id", ctx -> {
                    List<String> shown = actionRows(ctx);
                    ctx.log("action rows: " + shown);
                    String move = Component.translatable("es.registered." + BuiltinInputs.MOVE)
                            .getString();
                    return !shown.isEmpty()
                            && shown.contains(move)
                            && shown.stream().noneMatch(text -> text.startsWith("es_"));
                })
                // a registered action written by its bare id resolves: only a reference that finds nothing is red.
                // Looked at as the row was built (a read-only row's label is drawn once), so every one was checked
                .check("and none of them is marked as finding nothing", ctx -> {
                    List<String> red = new ArrayList<>();
                    int checked = 0;
                    for (var found :
                            ctx.query().type(AssetRefConfigurator.class).list()) {
                        if (!inside(found.element(), view(ctx))) {
                            continue;
                        }
                        String value = ((AssetRefConfigurator<?>) found.element()).getValue();
                        if (value != null && !value.isEmpty()) {
                            checked += value.equals(ctx.getField(found.element(), "checkedRef")) ? 1 : 0;
                            if (Boolean.TRUE.equals(ctx.getField(found.element(), "missing"))) {
                                red.add(value);
                            }
                        }
                    }
                    ctx.log("rows checked " + checked + ", marked missing: " + red);
                    return checked > 0 && red.isEmpty();
                })
                .check("a row of the same kind pointing at a file that is gone is", ctx -> {
                    AssetRefConfigurator<?> any = null;
                    for (var found :
                            ctx.query().type(AssetRefConfigurator.class).list()) {
                        if (inside(found.element(), view(ctx))) {
                            any = (AssetRefConfigurator<?>) found.element();
                            break;
                        }
                    }
                    if (any == null) {
                        return false;
                    }
                    Resource<Object> resource = ctx.getField(any, "assetResource");
                    Class<Object> type = ctx.getField(any, "assetClass");
                    var gone = new AssetRefConfigurator<>(
                            "",
                            () -> "file(./ldlib2/assets/nowhere/es_test_gone.es_input_action.nbt)",
                            value -> {},
                            resource,
                            type,
                            ref -> IGuiTexture.EMPTY);
                    return Boolean.TRUE.equals(ctx.getField(gone, "missing"));
                })
                .step("close the tab", ctx -> view(ctx).removeSelf());

        // the moves' registered folder, as the panel and the picker list it: by name, as the node shows one once picked
        s.check("the built-in moves are listed by name", ctx -> {
            for (var entry : MoveGraphResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                if (entry.provider() instanceof RegisteredFolders.Folder<?>) {
                    var container = MoveGraphResource.INSTANCE.createResourceProviderContainer(entry.provider());
                    container.reloadResourceContainer();
                    String text = EsUiTest.textOf(container);
                    ctx.log("registered moves: " + text);
                    String jumpTo =
                            Component.translatable("es.registered.es.jump_to").getString();
                    return text.contains(jumpTo) && !text.contains(MoveGraphs.JUMP_TO.toString());
                }
            }
            return false;
        });

        // a registered move is code, listed as a stand-in: a row naming it, by its id or as the picker writes it, finds
        // it, as the runtime does through its registry
        s.check("a row naming a registered move is not marked as finding nothing", ctx -> {
            String id = MoveGraphs.JUMP_TO.toString();
            boolean standIn = false;
            for (var entry : MoveGraphResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                if (entry.provider() instanceof RegisteredFolders.Folder<?> folder
                        && id.equals(entry.getResourceName())) {
                    standIn = folder.isStandIn(entry.path());
                }
            }
            ctx.require("the registered move is listed as a stand-in", standIn);
            List<String> red = new ArrayList<>();
            for (String ref : List.of(id, RegistryRefs.pickerRef(id))) {
                var row = new AssetRefConfigurator<>(
                        "",
                        () -> ref,
                        value -> {},
                        MoveGraphResource.INSTANCE,
                        CompoundTag.class,
                        r -> IGuiTexture.EMPTY);
                if (Boolean.TRUE.equals(ctx.getField(row, "missing"))) {
                    red.add(ref);
                }
            }
            ctx.log("marked missing: " + red);
            return red.isEmpty();
        });

        // the row the node and the Inspector both build for the option
        s.check("a movement graph's Preferred Mode reads as the mode's name", ctx -> {
            ConfiguratorGroup row = new ConfiguratorGroup("", false);
            for (var node : new MoveGraph().graphModel.getNodeModels()) {
                if (node instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof MoveResultEditorNodes.Proposed
                        && node instanceof NodeModel proposed) {
                    GraphAuthoring.setOption(proposed, "mode", MovementModes.FALLING);
                    for (NodeOption option : proposed.getNodeOptions()) {
                        if (option.id.equals("mode")) {
                            option.portModel.buildConfigurator(row);
                        }
                    }
                }
            }
            String text = EsUiTest.textOf(row);
            ctx.log("Preferred Mode row: " + text);
            String falling = Component.translatable(MovementModes.labelKey(MovementModes.FALLING))
                    .getString();
            return text.contains(falling) && !text.contains(MovementModes.FALLING);
        });

        // a context's rows as its Inspector builds them: a binding titled by its key and its action (they all said
        // "Binding"), a chord picking its action from the library (it was a text box), the kind menus by name
        s.check("an input binding row says its key and its action, and its chord picks an action", ctx -> {
            ChordTrigger chord = new ChordTrigger();
            chord.chordAction = AssetRef.of(BuiltinInputs.SPRINT);
            InputMappingDef mapping = new InputMappingDef(BuiltinInputs.JUMP).trigger(chord);
            mapping.modifiers().add(new NegateModifier());
            InputContextDef context =
                    new InputContextDef().bind(new InputBinding(KeySpec.vanilla("key.jump"), mapping));
            ConfiguratorGroup rows = new ConfiguratorGroup("", false);
            context.buildConfigurator(rows);
            openAll(rows);

            String title = ctx.mc().options.keyJump.getTranslatedKeyMessage().getString() + " → "
                    + Component.translatable("es.registered." + BuiltinInputs.JUMP)
                            .getString();
            List<String> groups = new ArrayList<>();
            List<String> chordRows = new ArrayList<>();
            List<List<String>> menus = new ArrayList<>();
            walk(rows, element -> {
                if (element instanceof ConfiguratorGroup group) {
                    groups.add(group.getLabel().getString());
                }
                if (element instanceof AssetRefConfigurator<?> picker
                        && picker.getLabel()
                                .getString()
                                .equals(Component.translatable("es.input.chord_action")
                                        .getString())) {
                    picker.selectId("es_asset_pick")
                            .findFirst()
                            .ifPresent(
                                    pick -> chordRows.add(EsUiTest.textOf(pick).trim()));
                }
                if (element instanceof ConfiguratorSelectorConfigurator<?> menu
                        && (menu.selector.getCandidates().contains(PressedTrigger.ID)
                                || menu.selector.getCandidates().contains(NegateModifier.ID))) {
                    List<String> shown = new ArrayList<>();
                    for (Object id : menu.selector.getCandidates()) {
                        String key = menu.selector.getCandidates().contains(PressedTrigger.ID)
                                ? InputTriggers.labelKey((String) id)
                                : InputModifiers.labelKey((String) id);
                        shown.add(Component.translatable(key).getString());
                    }
                    menus.add(shown);
                }
            });
            ctx.log("groups: " + groups + "; chord rows: " + chordRows + "; kind menus: " + menus);
            boolean byName = menus.size() == 2
                    && menus.stream().allMatch(shown -> {
                        List<String> sorted = new ArrayList<>(shown);
                        sorted.sort(String.CASE_INSENSITIVE_ORDER);
                        return sorted.equals(shown);
                    });
            return groups.contains(title)
                    && chordRows.equals(List.of(Component.translatable("es.registered." + BuiltinInputs.SPRINT)
                            .getString()))
                    && byName;
        });

        s.check("a move graph of the author's reads by its name", ctx -> {
            String ref = "file(./ldlib2/assets/es/move_graph/my_hop.move_graph.nbt)";
            var row = AssetPickers.row("", ESAssetKinds.MOVE_GRAPH, () -> ref, picked -> {});
            // the picker's own text, not the buttons beside it
            String text = row.selectId("es_asset_pick")
                    .findFirst()
                    .map(pick -> EsUiTest.textOf(pick).trim())
                    .orElse("");
            ctx.log("move row: " + text);
            return text.equals("my_hop");
        });

        s.check("every option row a graph's Inspector draws has a name", ctx -> {
            List<String> unnamed = new ArrayList<>();
            // KilaGraph's Set Var and Multi Line Text name theirs nothing too: KilaGraph's to fix, logged only
            List<String> unnamedUpstream = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            List<String> unplaced = new ArrayList<>();
            for (Graph graph :
                    List.of(new EsScriptGraph(), new AnimGraph(), new TransitionRuleGraph(), new MoveGraph())) {
                for (var nodeClass : graph.getSupportNodes()) {
                    NodeModel node;
                    try {
                        node = GraphAuthoring.addNode(graph.graphModel, nodeClass);
                    } catch (RuntimeException e) {
                        unplaced.add(nodeClass.getSimpleName() + ": " + e);
                        continue;
                    }
                    boolean ours = nodeClass.getName().startsWith("com.lowdragmc.entitystudio.");
                    unnamedRows(nodeClass.getSimpleName(), node, ours ? unnamed : unnamedUpstream, seen);
                }
            }
            // and the options a function's parameter becomes
            var script = new EsScriptGraph().graphModel;
            unnamedRows(
                    "spawnActor",
                    GraphAuthoring.addFunction(script, SpawnActorTask.class, "spawnActor", new Vector2f()),
                    unnamed,
                    seen);
            unnamedRows(
                    "queueInstantMovementEffect",
                    GraphAuthoring.addFunction(
                            script, MovementComponent.class, "queueInstantMovementEffect", new Vector2f()),
                    unnamed,
                    seen);
            ctx.log("option rows checked: " + seen.size() + "; nodes that could not be placed: " + unplaced);
            ctx.log("option rows with no name: " + unnamed + "; upstream: " + unnamedUpstream);
            return unnamed.isEmpty()
                    && seen.containsAll(List.of(
                            "LayeredBlendPerBoneEditorNode.blendMode",
                            "RuleResultEditorNode.blendProfile",
                            "spawnActor.prefabClass",
                            "queueInstantMovementEffect.instantMovementEffect"));
        });

        // a built-in effect: by name where it is picked, and described on its registered folder page
        s.check("a built-in effect is picked by name and its page describes it", ctx -> {
            var row = AssetPickers.row(
                    "", ESAssetKinds.EFFECT, () -> RegistryRefs.pickerRef(StandardEffects.STUN), picked -> {});
            String text = row.selectId("es_asset_pick")
                    .findFirst()
                    .map(pick -> EsUiTest.textOf(pick).trim())
                    .orElse("");
            String described = RegisteredAssetDialog.lines(ESAssetKinds.EFFECT, StandardEffects.STUN).stream()
                    .map(line -> line.text().getString())
                    .reduce("", (a, b) -> a + "\n" + b);
            ctx.log("stun row: " + text + "; page: " + described);
            return text.equals(Component.translatable("es.registered.es.stun").getString())
                    && described.contains(
                            Component.translatable("es.registered.es.stun.desc").getString());
        });

        // a built-in attribute: by name beside its id in the picker, and what it is for on hover — the closed field
        // is drawn with the same row as the list
        s.check("a built-in attribute is listed by name and says on hover what it is for", ctx -> {
            var picker = new AttributeConfigurator("", () -> AttributeSets.HEALTH, picked -> {}, true);
            UIElement preview = picker.searchComponent.preview;
            List<String> shown = new ArrayList<>();
            List<String> hovered = new ArrayList<>();
            walk(preview, element -> {
                if (element != preview) {
                    shown.add(EsUiTest.textOf(element).trim());
                    // as set: the computed value stays empty on a row no screen has laid out
                    element.getStyle()
                            .getValueImmediate(PropertyRegistry.TOOLTIPS)
                            .asList()
                            .forEach(tip -> hovered.add(tip.getString()));
                }
            });
            ctx.log("health row: " + shown + "; on hover: " + hovered);
            String name = Component.translatable(AttributeSets.nameKey(AttributeSets.HEALTH))
                    .getString();
            String description = Component.translatable(AttributeSets.nameKey(AttributeSets.HEALTH) + ".desc")
                    .getString();
            return shown.stream().anyMatch(text -> text.contains(name) && text.contains(AttributeSets.HEALTH))
                    && hovered.contains(description);
        });
    }

    /**
     * Each option's rows as the Inspector builds them ({@code NodeElement.buildOptionConfigurators}, which puts the
     * option's name on every row): a row is named when its option is, or when it is a group whose own rows all are.
     */
    private static void unnamedRows(String where, NodeModel node, List<String> unnamed, Set<String> seen) {
        for (NodeOption option : node.getNodeOptions()) {
            if (!option.visibility.showInInspector() || !option.portModel.isConfiguratorEnabled()) {
                continue;
            }
            seen.add(where + "." + option.id);
            if (!option.portModel.getDisplayName().getString().isEmpty()) {
                continue;
            }
            ConfiguratorGroup rows = new ConfiguratorGroup("", false);
            option.portModel.buildConfigurator(rows);
            for (Configurator row : rows.getConfigurators()) {
                if (!(row instanceof ConfiguratorGroup group) || !everyRowNamed(group)) {
                    unnamed.add(where + "." + option.id);
                }
            }
        }
    }

    private static boolean everyRowNamed(ConfiguratorGroup group) {
        for (Configurator row : group.getConfigurators()) {
            if (row.getLabel().getString().isEmpty()) {
                return false;
            }
        }
        return !group.getConfigurators().isEmpty();
    }

    private static void openDefaultControls(TestContext ctx) {
        for (var entry : InputContextResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (BuiltinInputs.DEFAULT_CONTROLS.equals(entry.getResourceName())) {
                var container = InputContextResource.INSTANCE.createResourceProviderContainer(entry.provider());
                container.setEditor(EsUiTest.editor(ctx));
                container.editResource(entry.path());
                return;
            }
        }
        throw new IllegalStateException("no registered " + BuiltinInputs.DEFAULT_CONTROLS);
    }

    /** What each action row of the open tab says. */
    private static List<String> actionRows(TestContext ctx) {
        List<String> shown = new ArrayList<>();
        for (var found : ctx.query().type(AssetRefConfigurator.class).list()) {
            if (inside(found.element(), view(ctx))) {
                // the picker's own text, not the row's label beside it
                found.element()
                        .selectId("es_asset_pick")
                        .findFirst()
                        .ifPresent(pick -> shown.add(EsUiTest.textOf(pick).trim()));
            }
        }
        return shown;
    }

    private static boolean inside(UIElement element, UIElement ancestor) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static void walk(UIElement element, Consumer<UIElement> visit) {
        visit.accept(element);
        for (UIElement child : element.getChildren()) {
            walk(child, visit);
        }
    }

    private static void openAll(UIElement element) {
        if (element instanceof ConfiguratorGroup group) {
            group.setCollapse(false);
        }
        for (UIElement child : element.getChildren()) {
            openAll(child);
        }
    }

    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var found : ctx.query().type(InputAssetEditorView.class).list()) {
            return (InputAssetEditorView<?>) found.element();
        }
        return null;
    }
}
