package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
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
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>A reference to something registered in Java is shown by its name</b>: Default Controls' bindings name their
 * action by the bare id the code wrote, {@code es_move}, and the row says Move — as it does for one picked from the
 * registered folder, which is stored the other way.
 *
 * <p>Read only, as a registered asset opens: the rows are inactive and never tick, and the name was once only ever
 * written by a tick, so these rows kept the id they were first drawn with.
 *
 * <p>And the move picker lists the built-in moves by name ("Jump To"), not by id ({@code es:jump_to}); a movement
 * graph's Preferred Mode reads as the mode's name ("Falling"), not its id.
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
