package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.MontageFilter;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.blackboard.BlackboardVariableProperty;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A Custom Script Event's parameter list, pressed and typed into on the node</b> — Unreal's Inputs in
 * the event's Details (design doc 24 §14.6).
 *
 * <p>The game tests prove what a declaration does to the pins, the wires and the calls; not one of
 * them touches a control. What only a gesture can show is that the list's buttons exist and are
 * wired, that a row's name can be typed into one character at a time without the field being
 * rebuilt under the cursor (every keystroke writes the option, and writing an option re-defines
 * the node), that the caller across the graph follows each edit through the same path an author
 * takes, and that the type search on a row offers the script's types.
 *
 * <p>⚠️ The controls are drawn twice: on the node's own body, and again in the graph's floating
 * Inspector while the node is selected. Every selector here therefore matches two elements, and
 * every gesture and count is aimed at the body's copy — the one outside {@code GraphView.inspector}
 * — with {@code #es_param_name} picking a row by index among those.
 */
@LDLRegisterClient(name = "es_script_events", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ScriptEventParamsScenario implements UIScenario {

    /** The name this scenario writes its script under — removed again in teardown. */
    private static final String ASSET = "UiTestEvents";
    private static final String EVENT = "hit";
    /** The declared variable the Get/Set drag uses. */
    private static final String VARIABLE = "combo";
    /** The rpc the last section declares a parameter on. */
    private static final String RPC = "shove";
    /** How many wires the graph had once the event's pin was wired to the caller's. */
    private static final String WIRES = "es.events.wires";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding an event and a call to it", ctx ->
                        EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null
                        && eventModel(ctx) != null && callModel(ctx) != null);
        EsUiTest.collapseScene(s, ScriptEventParamsScenario::scriptView);

        // ⚠️ Into the visible canvas FIRST — a node at the graph's origin is drawn nowhere while its
        // controls still have bounds, and a click at those bounds lands on whatever is under them.
        // ⚠️ Clear of the Blackboard panel in the canvas's top-left corner and of the floating
        // Inspector in its top-right: a node under either is drawn under it, and its controls
        // still have bounds that a click resolves to — the panel takes the click.
        s.step("bring the event node into the visible canvas and select it", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            eventModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 420f, view.getPositionY() + 360f)));
            callModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + view.getSizeWidth() - 720f, view.getPositionY() + 640f)));
            // ⚠️ and the Play Montage out from under the event's parameter list: its pins are labelled (On Blended In,
            // Stop All Montages…), and a node that wide at its saved place covered the + a click is aimed at
            nodeOf(ctx, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallTask.class).setPosition(
                    container.worldToLocalLayoutOffset(new Vector2f(view.getPositionX() + 60f, view.getPositionY() + 520f)));
            // and the Create Event below everything a click is aimed at: nothing here clicks it, its pins are read
            createEventModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 420f, view.getPositionY() + 1000f)));
            view.clearAllSelected();
            view.addSelected(eventModel(ctx));
        }).settleMs(500)
                .step("where the controls are", ctx -> logControls(ctx, "#es_param_add"));

        /** How many target pins showed the owner hint before one of them was wired. */
        int[] ownerHints = new int[1];

        // ⚠️ Reported from a real session: the montage pin on the montage nodes drew a plain text
        // box, where a blackboard variable of the same type gets the library picker with its
        // dialog and drop target. The pin's type handle registers that picker; whether the pin
        // actually gets it is a question only the drawn control can answer.
        s.group("the montage pin offers the library picker, as a variable of that type does", g -> g
                .step("select the Play Montage node", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    view.clearAllSelected();
                    view.addSelected(nodeOf(ctx, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallTask.class));
                })
                .settleMs(400)
                // ⚠️ The pin's own editor on the node body (a PortConstantEditorElement), not an option
                // row: options are drawn by a different path and prove nothing about pins.
                .check("its montage pin is drawn with the asset picker, on the node", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    List<com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<?>> pickers = new ArrayList<>();
                    collect(view, com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator.class, pickers);
                    List<com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator> texts = new ArrayList<>();
                    collect(view, com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator.class, texts);
                    long pickerPins = pickers.stream().filter(p -> onAPin(ctx, p)).count();
                    long textPins = texts.stream().filter(t -> onAPin(ctx, t)).count();
                    ctx.log("pins of the selected node: " + pickerPins + " with the asset picker, " + textPins + " with a text box");
                    return pickerPins >= 1;
                })
                // ⚠️ Reported from a real session: the name was drawn twice — once by the port and
                // once by the picker, which took kind.nameKey() as its row label. A pin's inline
                // editor is unlabelled by construction on LDLib2's own path, and has to be here too.
                .check("and the picker on the pin carries no label of its own", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    List<com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<?>> pickers = new ArrayList<>();
                    collect(view, com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator.class, pickers);
                    List<String> labels = new ArrayList<>();
                    for (var picker : pickers) {
                        if (onAPin(ctx, picker)) {
                            labels.add(picker.getLabel().getString());
                        }
                    }
                    ctx.log("pin picker labels = " + labels + " (of " + pickers.size() + " pickers)");
                    return !labels.isEmpty() && labels.stream().allMatch(String::isEmpty);
                })
                // An unwired target means the owner, and used to say so nowhere on the node: the
                // type has no editor, so the pin drew a blank. It is a label and not a control —
                // there is nothing to type — and it goes when a wire answers the question instead.
                .check("an unwired target pin says it means the owner", ctx -> {
                    ownerHints[0] = ownerHintsOnPins(ctx);
                    ctx.log("Owner (Self) hints on pins = " + ownerHints[0]);
                    return ownerHints[0] > 0;
                })
                .step("select the notify entry, whose Which montage row is a dropdown", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    view.clearAllSelected();
                    view.addSelected(com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.findEvent(
                            (com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl)
                                    view.getGraph().graphModel,
                            com.lowdragmc.entitystudio.runtime.animation.MontageEvents.NOTIFY_BEGIN));
                })
                .settleMs(400)
                .check("it offers all four ways of naming a set of montages", ctx -> {
                    var row = montageFilterRow(ctx);
                    ctx.require("the Which montage dropdown is drawn", row != null);
                    ctx.log("candidates = " + row.selector.getCandidates());
                    return row.selector.getCandidates().size() == MontageFilter.Kind.values().length;
                })
                // ⚠️⚠️⚠️ THE bug this group exists for, reported from a real session: the dropdown
                // could not be moved off "Any montage". The pick really happened — the mode option
                // was written — and was undone on the very next frame, because the selector is built
                // with forceUpdate and re-reads its supplier every screen tick, and that supplier
                // answered with a kind captured when the row was built. So the assertion has to come
                // AFTER frames have passed: asked on the same frame as the pick it passes against
                // the broken build, which is exactly why nothing caught this.
                .step("pick By tag", ctx -> pickMontageFilter(ctx, MontageFilter.Kind.TAG))
                .settleMs(600)
                .check("and it is still By tag a moment later, not back on Any montage", ctx -> {
                    var row = montageFilterRow(ctx);
                    ctx.require("the dropdown is still drawn", row != null);
                    ctx.log("the row reads " + row.getValue());
                    return row.getValue() == MontageFilter.Kind.TAG;
                })
                .step("and pick This montage", ctx -> pickMontageFilter(ctx, MontageFilter.Kind.MONTAGE))
                .settleMs(600)
                .check("which sticks too — a second kind, so this is not one lucky default", ctx -> {
                    var row = montageFilterRow(ctx);
                    ctx.require("the dropdown is still drawn", row != null);
                    ctx.log("the row reads " + row.getValue());
                    return row.getValue() == MontageFilter.Kind.MONTAGE;
                })
                .step("select the event node again", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    view.clearAllSelected();
                    view.addSelected(eventModel(ctx));
                })
                .settleMs(400));

        // The other half of "it is a hint, not a value": a wire is the answer, so the hint goes.
        s.group("a wired target pin drops the hint", g -> g
                .step("wire Get Owner into the Play Montage target", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    NodeModel play = nodeOf(ctx, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallTask.class);
                    NodeModel owner = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                            graphModel(ctx), com.lowdragmc.entitystudio.runtime.script.ScriptContext.class, "getOwner",
                            new Vector2f(play.getPosition().x - 260f, play.getPosition().y + 60f));
                    com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(graphModel(ctx),
                            owner, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT, play,
                            "object");
                    view.clearAllSelected();
                    view.addSelected(play);
                })
                .settleMs(400)
                // ⚠️ One fewer, not none: the canvas has other nodes with a target pin of their own,
                // and theirs are still unwired. "No hint anywhere" would pass just as well with the
                // hint never drawn at all.
                .check("one hint fewer than before the wire", ctx -> {
                    int now = ownerHintsOnPins(ctx);
                    ctx.log("Owner (Self) hints after wiring = " + now + ", was " + ownerHints[0]);
                    return now == ownerHints[0] - 1;
                })
                .step("select the event node again", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    view.clearAllSelected();
                    view.addSelected(eventModel(ctx));
                })
                .settleMs(400));

        s.group("before anything is declared", g -> g
                .check("the event declares nothing", ctx -> event(ctx).params().isEmpty())
                .check("and the caller lists it in its event dropdown", ctx -> {
                    List<?> names = eventCandidates(ctx);
                    ctx.log("event candidates = " + names);
                    return names.contains(EVENT);
                })
                .check("and so does the Create Event's", ctx -> {
                    int dropdowns = eventDropdownsOnBodies(ctx);
                    ctx.log("event dropdowns on bodies = " + dropdowns);
                    return dropdowns == 2;
                })
                .check("which names the event", ctx -> EVENT.equals(((EsLatentNodes.CreateEvent)
                        ((ICustomNodeModel) createEventModel(ctx)).getNode()).eventName()))
                // ⚠️ On the node's BODY. The same controls are drawn a second time in the graph's
                // floating Inspector while the node is selected, so "exactly one" is asked of the
                // body's copies, and every gesture below is aimed at those.
                .check("the list's + button is on the node's body", ctx -> bodyCount(ctx, "#es_param_add") == 1));

        clickControl(s, "press + on the parameter list", "#es_param_add");
        s.settleMs(500)
                .group("a parameter arrived, and both nodes grew its pin", g -> g
                        .check("the event declares one, a float called 'param'", ctx -> {
                            List<EventParams.Param> params = event(ctx).params();
                            ctx.log("params = " + params + " rows=" + bodyCount(ctx, "#es_param_name"));
                            return params.size() == 1 && EventParams.NEW_PARAM.equals(params.get(0).name())
                                    && TypeHandles.FLOAT.equals(params.get(0).type());
                        })
                        // ⚠️ The pin, not just the option — and on the CALLER, which nothing re-defines
                        // unless the list does it: this is the path an author's edit takes.
                        .check("the event has an output p0", ctx -> eventModel(ctx).getOutputsById().containsKey("p0"))
                        .check("and the caller across the graph an input p0", ctx -> callModel(ctx).getInputsById().containsKey("p0"))
                        .check("and the Create Event one as well", ctx -> createEventModel(ctx).getInputsById().containsKey("p0"))
                        .check("and a row to type in", ctx -> bodyCount(ctx, "#es_param_name") == 1));

        s.step("wire the event's pin to the caller's, to see it survive a rename", ctx -> {
            ESGameTestHelpers.wire(graphModel(ctx), eventModel(ctx), "p0", callModel(ctx), "p0");
            ctx.put(WIRES, graphModel(ctx).getWireModels().size());
        });

        clickControl(s, "click into the parameter's name", "#es_param_name");
        s.settleMs(200)
                .check("the field took the keyboard", ctx -> bodyFocused(ctx, "#es_param_name"))
                // ⚠️ Between characters: asserting only the final value passes on a field replaced
                // six times.
                .step("type a name one character at a time", ctx ->
                        clearAndType(ctx, "damage", c -> ctx.require(
                                "the field still has the keyboard after '" + c + "'",
                                bodyFocused(ctx, "#es_param_name"))))
                // the field commits on Enter, as the Inspector's rows do
                .step("commit with Enter", ctx -> {
                    ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0);
                })
                .settleMs(300)
                .group("the name went to the declaration and to both pins, and the wire stayed", g -> g
                        .check("the event's parameter is called damage", ctx -> {
                            List<EventParams.Param> params = event(ctx).params();
                            ctx.log("params = " + params);
                            return params.size() == 1 && "damage".equals(params.get(0).name());
                        })
                        .check("its pin is labelled so", ctx ->
                                "damage".equals(eventModel(ctx).getOutputsById().get("p0").getDisplayName().getString()))
                        .check("the caller's pin too", ctx ->
                                "damage".equals(callModel(ctx).getInputsById().get("p0").getDisplayName().getString()))
                        .check("and the Create Event's", ctx -> "damage".equals(
                                createEventModel(ctx).getInputsById().get("p0").getDisplayName().getString()))
                        // the wire itself, by its ends — the list keeps a hole where a deleted wire was
                        .check("and the wire between them is still there", ctx -> {
                            var from = eventModel(ctx).getOutputsById().get("p0");
                            var to = callModel(ctx).getInputsById().get("p0");
                            boolean there = graphModel(ctx).getWireModels().stream()
                                    .anyMatch(w -> w != null && w.getFromPort() == from && w.getToPort() == to);
                            ctx.log("wires " + ctx.<Integer>get(WIRES) + " -> " + graphModel(ctx).getWireModels().size()
                                    + ", p0->p0 " + there);
                            return there;
                        }));

        s.group("the row's type search offers the script's types", g -> g
                .check("a string", ctx -> typeSearch(ctx, "string").contains(TypeHandles.STRING))
                .check("and an object of the tree", ctx -> typeSearch(ctx, "esobject").contains(EsScriptTypeHandles.OBJECT)))
                .screenshot("60_script_event_params");

        // the − button exists while a row is selected, and the click into the name selected it
        s.check("the − button is there for the selected row", ctx -> bodyCount(ctx, "#es_param_remove") == 1);
        clickControl(s, "press − to remove the parameter", "#es_param_remove");
        s.settleMs(500)
                .group("the parameter is gone from the declaration and from both nodes", g -> g
                        .check("the event declares nothing again", ctx -> event(ctx).params().isEmpty())
                        .check("its pin went", ctx -> !eventModel(ctx).getOutputsById().containsKey("p0"))
                        .check("and the caller's with it", ctx -> !callModel(ctx).getInputsById().containsKey("p0"))
                        .check("and the Create Event's", ctx -> !createEventModel(ctx).getInputsById().containsKey("p0")));

        // ⚠️ Reported from a real session as "still a text box": the montage pin's control has to be
        // USED, not merely identified — clicked on the node body, and a selector dialog has to come up.
        s.step("bring the Play Montage node into the canvas and select it", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            NodeModel play = nodeOf(ctx, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallTask.class);
            // clear of the event node, the notify entry below it and the canvas's bottom edge: the node is tall
            play.setPosition(view.getContentViewContainer().worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 700f, view.getPositionY() + 250f)));
            view.clearAllSelected();
            view.addSelected(play);
        }).settleMs(400);
        float[] pickAt = new float[2];
        s.step("slide the montage pin's picker box into the canvas", ctx ->
                        revealOnCanvas(ctx, "#es_asset_pick", pinIndex(ctx, "#es_asset_pick"),
                                nodeOf(ctx, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallTask.class)))
                .settleMs(250)
                .check("it is on the canvas", ctx -> onCanvas(ctx, "#es_asset_pick", pinIndex(ctx, "#es_asset_pick")))
                .step("hover it", ctx -> {
                    var bounds = ctx.query("#es_asset_pick").nth(pinIndex(ctx, "#es_asset_pick")).one().bounds();
                    pickAt[0] = bounds.centerX();
                    pickAt[1] = bounds.centerY();
                    ctx.input().moveTo(pickAt[0], pickAt[1]);
                })
                .settleMs(150)
                .check("the cursor reached it", ctx ->
                        ctx.query("#es_asset_pick").nth(pinIndex(ctx, "#es_asset_pick")).one().isHovered())
                .check("no selector dialog is open yet", ctx -> dialogs(ctx).isEmpty())
                .step("click the montage pin's picker box", ctx -> {
                    ctx.input().mouseDown(pickAt[0], pickAt[1], 0);
                    ctx.input().mouseUp(pickAt[0], pickAt[1], 0);
                })
                .settleMs(400)
                .check("the montage selector dialog opened", ctx -> {
                    var open = dialogs(ctx);
                    ctx.log("dialogs open after the click: " + open.size());
                    return !open.isEmpty();
                })
                .screenshot("61_montage_pin_picker")
                .step("close it", ctx -> dialogs(ctx).forEach(com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog::close));

        // ---- dragging a variable in asks which was meant, as Unreal's blueprint editor does.
        //
        // ⚠️ Only a gesture can show this one. The two arms are ordinary create-node commands and a
        // unit test could dispatch either; what is under test is that the DROP opens the choice at
        // all (a graph with no setter must go on dropping a getter silently), that the entry maps to
        // the arm it names, and that the node the Set arm spawns arrives pointed at the declaration
        // that was dragged — the whole reason it is a library item and not a bare node.
        s.group("dropping a variable on the canvas offers Get or Set", g -> {
            g.check("the fixture's variable has a row on the blackboard", ctx -> {
                ctx.log("blackboard rows: " + variableRows(ctx).size());
                return variableRow(ctx) != null;
            });
            EsUiTest.drag(s, "drag the variable onto empty canvas",
                    ScriptEventParamsScenario::variableRowPoint, ScriptEventParamsScenario::emptyCanvasPoint);
            g.settleMs(400)
                    .check("the choice opened, with both arms", ctx -> {
                        List<String> entries = menuEntries(ctx);
                        ctx.log("menu entries: " + entries);
                        return entries.contains(getLabel()) && entries.contains(setLabel());
                    })
                    .screenshot("70_variable_get_set_menu")
                    .check("and nothing was spawned by the drop itself", ctx -> setVarNodes(ctx).isEmpty())
                    .step("choose Set", ctx -> clickMenuEntry(ctx, setLabel()))
                    .settleMs(400)
                    // ⚠️ Pointed at the declaration, not merely named after it: a Set Var that only
                    // carried the name typed its value pin UNKNOWN, which is the bug the declaration
                    // reference was written to end.
                    .check("a Set Var arrived, pointed at that declaration", ctx -> {
                        List<NodeModel> spawned = setVarNodes(ctx);
                        ctx.log("Set Var nodes: " + spawned.size() + ", value pin type = "
                                + (spawned.isEmpty() ? "-" : valuePinType(spawned.getFirst())));
                        return spawned.size() == 1
                                && TypeHandles.INT.equals(valuePinType(spawned.getFirst()));
                    })
                    // ⚠️ The graph's own stack, not the editor's: a graph editor's commands go
                    // through GraphView's history and the shell's Ctrl+Z asks that one too
                    .step("undo it", ctx -> scriptView(ctx).getCurrentView().getHistoryStack().undo())
                    .settleMs(400)
                    .check("one undo takes it back out — both arms are ordinary commands", ctx ->
                            setVarNodes(ctx).isEmpty());
            EsUiTest.drag(s, "drag the same variable in again",
                    ScriptEventParamsScenario::variableRowPoint, ScriptEventParamsScenario::emptyCanvasPoint);
            g.settleMs(400)
                    .step("choose Get this time", ctx -> clickMenuEntry(ctx, getLabel()))
                    .settleMs(400)
                    .check("a getter arrived instead, and no setter", ctx -> {
                        ctx.log("getters = " + getterNodes(ctx).size() + ", setters = " + setVarNodes(ctx).size());
                        return getterNodes(ctx).size() == 1 && setVarNodes(ctx).isEmpty();
                    });
        });

        // ---- an rpc entry's parameter list, and the CALL node following it.
        //
        // ⚠️⚠️ Reported from a real session as "the rpc node still forces an nbt input", and it was
        // true: the list committed its rows with a plain option write, which re-defines the node
        // that owns the option and nothing else. The entry grew its pins; every Call node naming it
        // went on drawing the one `args` compound of the declaration it had last been defined from.
        // No game test could see it — they build a graph and load it, and a load defines both ends
        // from the same declaration. Only an edit made while both are on the canvas shows it.
        //
        // ⚠️ The event pair is deleted first, so that `#es_param_add` still names one list.
        s.step("swap the event pair for an rpc entry and a call to it", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var model = graphModel(ctx);
            view.clearAllSelected();
            model.deleteNodes(List.of(eventModel(ctx), callModel(ctx)), true, true);
            NodeModel entry = ESGameTestHelpers.addNode(model, EsScriptNodes.ServerRpc.class);
            ESGameTestHelpers.setOption(entry, "name", RPC);
            NodeModel call = ESGameTestHelpers.addNode(model, EsScriptNodes.CallServerRpc.class);
            ESGameTestHelpers.setOption(call, "name", RPC);
            var container = view.getContentViewContainer();
            entry.setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 420f, view.getPositionY() + 300f)));
            call.setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + view.getSizeWidth() - 720f, view.getPositionY() + 620f)));
            view.addSelected(entry);
        }).settleMs(500);

        s.group("before the rpc declares anything", g -> g
                // ⚠️ NOTHING, not one untyped compound. An rpc's arguments are exactly what its
                // entry declares; there is no fallback shape to fall into.
                .check("the entry carries no argument", ctx -> {
                    var outputs = rpcEntryModel(ctx).getOutputsById();
                    ctx.log("entry outputs = " + outputs.keySet());
                    return !outputs.containsKey("args") && !outputs.containsKey("p0");
                })
                .check("and neither does the call node", ctx -> {
                    var inputs = rpcCallModel(ctx).getInputsById();
                    ctx.log("call inputs = " + inputs.keySet());
                    return !inputs.containsKey("args") && !inputs.containsKey("p0");
                })
                // the list is drawn on an rpc entry at all — and it is the only one left
                .check("the list's + button is on the entry's body", ctx -> bodyCount(ctx, "#es_param_add") == 1));

        clickControl(s, "press + on the rpc's parameter list", "#es_param_add",
                ScriptEventParamsScenario::rpcEntryModel);
        s.settleMs(500)
                .group("the declaration reached both nodes", g -> g
                        .check("the entry declares one", ctx -> {
                            List<EventParams.Param> params = rpcParams(ctx);
                            ctx.log("rpc params = " + params);
                            return params.size() == 1;
                        })
                        .check("the entry's compound gave way to a pin", ctx ->
                                rpcEntryModel(ctx).getOutputsById().containsKey("p0")
                                        && !rpcEntryModel(ctx).getOutputsById().containsKey("args"))
                        // ⚠️ THE one. Nothing re-defines a call node unless the list does it.
                        .check("and so did the call node's, across the graph", ctx -> {
                            var inputs = rpcCallModel(ctx).getInputsById();
                            ctx.log("call inputs = " + inputs.keySet());
                            return inputs.containsKey("p0") && !inputs.containsKey("args");
                        }))
                .screenshot("71_rpc_params");

        // ⚠️ And the types offered are the NARROWER set: an rpc's arguments are bytes, so the row
        // offers what the registry can carry and not everything a blackboard variable may be.
        s.group("the row offers what an rpc can carry, and not what it cannot", g -> g
                .check("an object of the tree, which travels as a reference", ctx ->
                        typeSearch(ctx, "esobject").contains(EsScriptTypeHandles.OBJECT))
                .check("but not a Level, which a custom event would offer", ctx ->
                        !typeSearch(ctx, "level").contains(
                                com.lowdragmc.kilagraph.graph.type.KGTypeHandles.LEVEL)));

        // ⚠️ Reported: the event's name ran past the node, and the ? sat on a line of its own under the list. The
        // help is the row's own icon now, and the name is clipped to the list as every list's entries are.
        s.group("the event's row keeps to itself", g -> g
                .check("its help icon is on the row, after the list", ctx -> {
                    UIElement tip = eventHelp(ctx);
                    SearchComponent<?> list = eventList(ctx);
                    float tipY = tip.getPositionY() + tip.getSizeHeight() / 2;
                    float listY = list.getPositionY() + list.getSizeHeight() / 2;
                    ctx.log("icon at " + tip.getPositionX() + "," + tipY + ", list ends at "
                            + (list.getPositionX() + list.getSizeWidth()) + " centred on " + listY);
                    return Math.abs(tipY - listY) < 1.5f && tip.getPositionX() >= list.getPositionX() + list.getSizeWidth() - 0.5f;
                })
                .check("and the picked name is drawn inside the list, not past it", ctx -> {
                    SearchComponent<?> list = eventList(ctx);
                    UIElement name = list.preview.getChildren().getFirst();
                    ctx.log("name " + name.getPositionX() + "+" + name.getSizeWidth() + " in list "
                            + list.getPositionX() + "+" + list.getSizeWidth());
                    return !name.getStyle().overflowVisible()
                            && name.getPositionX() + name.getSizeWidth() <= list.getPositionX() + list.getSizeWidth() + 0.5f;
                })
                // Unreal titles a component-bound event with the event, and the model took the node's name before
                // any event was picked
                .check("the node is titled with the picked event", ctx -> {
                    NodeModel node = notifyModel(ctx);
                    var entry = (EsDelegateNodes.OnEvent) ((ICustomNodeModel) node).getNode();
                    String title = node.getTitle().getString();
                    ctx.log("title " + title);
                    return entry.event() != null && Component.translatable(entry.event().label()).getString().equals(title);
                })
                .screenshot("79_event_row"));

        // What an author reads about an event: the row's help icon opens it — who raises the event, on which
        // machines, every pin and filter — generated from the declaration.
        s.group("the event row's help icon opens the picked event's description", g -> {
            g.step("select the notify entry", ctx -> {
                GraphView view = scriptView(ctx).getCurrentView();
                view.clearAllSelected();
                view.addSelected(notifyModel(ctx));
            }).settleMs(300);
            clickControl(g, "press its help icon", "#es_event_help", ScriptEventParamsScenario::notifyModel);
            g.waitUntil("a dialog holds the description", ctx -> ctx.count("#es_event_description") > 0)
                    .check("which says what raises the event", ctx -> {
                        String raisedBy = net.minecraft.network.chat.Component
                                .translatable("es.event.doc.raised_by").getString();
                        List<com.lowdragmc.lowdraglib2.gui.ui.elements.Label> lines = new ArrayList<>();
                        collect(ctx.query("#es_event_description").one().element(),
                                com.lowdragmc.lowdraglib2.gui.ui.elements.Label.class, lines);
                        ctx.log(lines.size() + " lines in the description");
                        return lines.stream().anyMatch(line -> raisedBy.equals(line.getText().getString()));
                    })
                    .screenshot("80_event_description")
                    .step("close it", ctx -> dialogs(ctx).forEach(com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog::close))
                    .waitUntil("it closed", ctx -> dialogs(ctx).isEmpty());
        });

        // ⚠️ The floating Inspector is built when a node is selected, and it used to keep the options the node had
        // then: picking an event that brings an Object option left it out until the node was selected again.
        s.group("the Inspector follows the options a newly picked event brings", g -> g
                .step("pick an event heard on a named object, with the entry still selected", ctx ->
                        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(notifyModel(ctx),
                                com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes.EVENT_OPTION,
                                com.lowdragmc.entitystudio.runtime.movement.MovementComponent.ON_MOVEMENT_IMPACT.id()))
                .settleMs(400)
                .check("its Object option is in the Inspector, without selecting the node again", ctx -> {
                    String object = net.minecraft.network.chat.Component
                            .translatable("es.node.option.event_object").getString();
                    List<com.lowdragmc.lowdraglib2.configurator.ui.Configurator> rows = new ArrayList<>();
                    collect(scriptView(ctx).getCurrentView().inspector,
                            com.lowdragmc.lowdraglib2.configurator.ui.Configurator.class, rows);
                    return rows.stream().anyMatch(row -> object.equals(row.getLabel().getString()));
                }));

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
            ctx.log("removing " + doomed.size() + " leftover " + ASSET);
            doomed.forEach(provider::removeResource);
        });
    }

    // ---- the fixture ----

    /** {@code hit} with no parameters yet, and a {@code Call Custom Script Event} naming it, wired after it. */
    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel event = ESGameTestHelpers.addNode(model, EsLatentNodes.CustomScriptEvent.class);
        ESGameTestHelpers.setOption(event, "name", EVENT);
        NodeModel call = ESGameTestHelpers.addNode(model, EsLatentNodes.CallCustomScriptEvent.class);
        ESGameTestHelpers.setOption(call, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, EVENT);
        ESGameTestHelpers.wire(model, event, "next", call, "trigger");
        call.setPosition(new Vector2f(700, 0));
        // a Create Event naming it too: the other node that carries the event's parameters as its own pins
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addCreateEvent(model, EVENT, new Vector2f(700, 300));
        // a Play Montage, for the montage pin's control — see the group that selects it
        NodeModel play = ESGameTestHelpers.playMontage(model, 0, 500);
        // ⚠️ With a montage chosen, as every saved node in the field has: a constant that has been
        // through a save carries its Java type, and that is what decided the control — a fresh pin
        // drew the picker and a loaded one a text box
        ESGameTestHelpers.setInputConstant(play, "montageToPlay",
                "file(./ldlib2/assets/entitystudio/montages/attack.es_montage.nbt)");
        // a notify entry, for the two rows only it has: "Notify" and "Which montage"
        NodeModel notify = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(model,
                com.lowdragmc.entitystudio.runtime.animation.MontageEvents.NOTIFY_BEGIN);
        notify.setPosition(new Vector2f(0, 800));
        // a declared variable, for the drag that asks Get or Set. Typed, because what the Set arm
        // has to prove is that the node it spawns arrives pointed at THIS declaration.
        model.createVariable(VARIABLE, TypeHandles.INT, 0, null);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the live graph ----

    /** LDLib2's stock graph editor, open on a script — the only graph editor a script gets. */
    /** The "Which montage" dropdown, found by what it offers rather than by a label. */
    @SuppressWarnings("unchecked")
    @Nullable
    private static SelectorConfigurator<MontageFilter.Kind> montageFilterRow(TestContext ctx) {
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(scriptView(ctx), SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> row : found) {
            if (row.selector.getCandidates().contains(MontageFilter.Kind.ANY)) {
                return (SelectorConfigurator<MontageFilter.Kind>) row;
            }
        }
        return null;
    }

    /** Picks a kind the way the dropdown's own click path does. */
    private static void pickMontageFilter(TestContext ctx, MontageFilter.Kind kind) {
        SelectorConfigurator<MontageFilter.Kind> row = montageFilterRow(ctx);
        ctx.require("the Which montage dropdown is drawn", row != null);
        ctx.require("it offers " + kind + ", not " + row.selector.getCandidates(),
                row.selector.getCandidates().contains(kind));
        row.selector.setSelected(kind);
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

    private static CustomGraphModelImpl graphModel(TestContext ctx) {
        GraphEditorView view = scriptView(ctx);
        ctx.require("the script's graph editor is open", view != null);
        return (CustomGraphModelImpl) view.getCurrentView().getGraph().graphModel;
    }

    @Nullable
    private static NodeModel nodeOf(TestContext ctx, Class<?> type) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && type.isInstance(custom.getNode())
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    private static NodeModel eventModel(TestContext ctx) {
        return nodeOf(ctx, EsLatentNodes.CustomScriptEvent.class);
    }

    private static NodeModel callModel(TestContext ctx) {
        return nodeOf(ctx, EsLatentNodes.CallCustomScriptEvent.class);
    }

    private static NodeModel createEventModel(TestContext ctx) {
        return nodeOf(ctx, EsLatentNodes.CreateEvent.class);
    }

    /** How many event dropdowns on the nodes' bodies offer the fixture's event — the caller's, and the Create Event's. */
    private static int eventDropdownsOnBodies(TestContext ctx) {
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(scriptView(ctx), SelectorConfigurator.class, found);
        int body = 0;
        for (SelectorConfigurator<?> selector : found) {
            if (selector.selector.getCandidates().contains(EVENT) && !inInspector(ctx, selector)) {
                body++;
            }
        }
        return body;
    }

    /** The fixture's one {@code Event} entry — the notify one, until a group picks another event on it. */
    private static NodeModel notifyModel(TestContext ctx) {
        return nodeOf(ctx, com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes.OnEvent.class);
    }

    private static NodeModel rpcEntryModel(TestContext ctx) {
        return nodeOf(ctx, EsScriptNodes.ServerRpc.class);
    }

    private static NodeModel rpcCallModel(TestContext ctx) {
        return nodeOf(ctx, EsScriptNodes.CallServerRpc.class);
    }

    private static List<EventParams.Param> rpcParams(TestContext ctx) {
        NodeModel model = rpcEntryModel(ctx);
        ctx.require("the rpc entry is still there", model != null);
        return ((EsScriptNodes.RpcEntry) ((ICustomNodeModel) model).getNode()).rpcParams();
    }

    private static EsLatentNodes.CustomScriptEvent event(TestContext ctx) {
        NodeModel model = eventModel(ctx);
        ctx.require("the event node is still there", model != null);
        return (EsLatentNodes.CustomScriptEvent) ((ICustomNodeModel) model).getNode();
    }

    /** What the caller's event dropdown offers — the selector whose candidates are event names. */
    private static List<?> eventCandidates(TestContext ctx) {
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(scriptView(ctx), SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> selector : found) {
            List<?> candidates = selector.selector.getCandidates();
            if (candidates.contains(EVENT)) {
                return candidates;
            }
        }
        return List.of();
    }

    /** What the row's type search answers for a word. */
    @SuppressWarnings("unchecked")
    private static List<TypeHandle> typeSearch(TestContext ctx, String word) {
        List<TypeHandle> hits = new ArrayList<>();
        UIElement element = ctx.query("#es_param_type").nth(bodyIndex(ctx, "#es_param_type")).one().element();
        if (element instanceof SearchComponentConfigurator<?> search) {
            ((SearchComponentConfigurator<TypeHandle>) search).search(word, hits::add);
        }
        ctx.log("type search '" + word + "' = " + hits);
        return hits;
    }

    // ---- the body's copy of a control, not the floating Inspector's ----

    /**
     * Whether {@code element} sits in the graph's floating Inspector. A selected node's options
     * are drawn there as well as on the node's body, so every selector here matches twice.
     */
    private static boolean inInspector(TestContext ctx, UIElement element) {
        GraphView view = scriptView(ctx).getCurrentView();
        for (UIElement up = element; up != null; up = up.getParent()) {
            if (up == view.inspector) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code element} is a pin's own constant editor on a node's body — LDLib2 draws those in a {@code PortConstantEditorElement}. */
    /** How many pins on the canvas currently draw the "means the owner" hint. */
    /**
     * ⚠️ Matched against the <b>translated key</b>, not against the English it happens to produce.
     * A literal here turns "somebody reworded the hint" into "the hint is never drawn", which is a
     * true-sounding failure about the wrong thing — and turns a real regression into a pass in any
     * other language.
     */
    private static int ownerHintsOnPins(TestContext ctx) {
        String wanted = net.minecraft.network.chat.Component
                .translatable("es.node.target.owner").getString();
        GraphView view = scriptView(ctx).getCurrentView();
        List<com.lowdragmc.lowdraglib2.configurator.ui.HeaderConfigurator> hints = new ArrayList<>();
        collect(view, com.lowdragmc.lowdraglib2.configurator.ui.HeaderConfigurator.class, hints);
        int found = 0;
        for (var hint : hints) {
            if (onAPin(ctx, hint) && wanted.equals(hint.getLabel().getString())) {
                found++;
            }
        }
        return found;
    }

    private static boolean onAPin(TestContext ctx, UIElement element) {
        if (inInspector(ctx, element)) {
            return false;
        }
        for (UIElement up = element.getParent(); up != null; up = up.getParent()) {
            if ("PortConstantEditorElement".equals(up.getClass().getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    /** How many matches of {@code selector} are on a node's body. */
    private static int bodyCount(TestContext ctx, String selector) {
        int body = 0;
        for (int i = 0, n = ctx.count(selector); i < n; i++) {
            if (!inInspector(ctx, ctx.query(selector).nth(i).one().element())) {
                body++;
            }
        }
        return body;
    }

    /** The index, among every match of {@code selector}, of the first one on a node's body. */
    /** The event row's help icon on the event entry's body. */
    private static UIElement eventHelp(TestContext ctx) {
        return ctx.query("#es_event_help").nth(bodyIndex(ctx, "#es_event_help")).one().element();
    }

    /** The event list on the same row as {@link #eventHelp}. */
    private static SearchComponent<?> eventList(TestContext ctx) {
        List<SearchComponent<?>> lists = new ArrayList<>();
        collect(eventHelp(ctx).getParent(), SearchComponent.class, lists);
        ctx.require("the row holds the event list", lists.size() == 1);
        return lists.get(0);
    }

    private static int bodyIndex(TestContext ctx, String selector) {
        for (int i = 0, n = ctx.count(selector); i < n; i++) {
            if (!inInspector(ctx, ctx.query(selector).nth(i).one().element())) {
                return i;
            }
        }
        throw new IllegalStateException("no " + selector + " on a node's body");
    }

    private static boolean bodyFocused(TestContext ctx, String selector) {
        return ctx.query(selector).nth(bodyIndex(ctx, selector)).one().isFocused();
    }

    /** The index, among every match of {@code selector}, of the first one that is a pin's own editor on a node's body. */
    private static int pinIndex(TestContext ctx, String selector) {
        for (int i = 0, n = ctx.count(selector); i < n; i++) {
            if (onAPin(ctx, ctx.query(selector).nth(i).one().element())) {
                return i;
            }
        }
        throw new IllegalStateException("no " + selector + " on a pin of a node's body");
    }

    /** Every dialog currently open in the editor's UI. */
    private static List<com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog> dialogs(TestContext ctx) {
        List<com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog> open = new ArrayList<>();
        for (UIElement element : ctx.requireUI().getAllElements()) {
            if (element instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog dialog) {
                open.add(dialog);
            }
        }
        return open;
    }

    // ---- the blackboard's Get/Set drag ----

    private static String getLabel() {
        return net.minecraft.network.chat.Component.translatable("graph.commands.get_variable").getString();
    }

    private static String setLabel() {
        return net.minecraft.network.chat.Component.translatable("graph.commands.set_variable").getString();
    }

    private static List<BlackboardVariableProperty> variableRows(TestContext ctx) {
        List<BlackboardVariableProperty> rows = new ArrayList<>();
        for (UIElement element : ctx.requireUI().getAllElements()) {
            if (element instanceof BlackboardVariableProperty row) {
                rows.add(row);
            }
        }
        return rows;
    }

    @Nullable
    private static BlackboardVariableProperty variableRow(TestContext ctx) {
        for (BlackboardVariableProperty row : variableRows(ctx)) {
            if (VARIABLE.equals(row.getModel().getName())) {
                return row;
            }
        }
        return null;
    }

    private static float[] variableRowPoint(TestContext ctx) {
        BlackboardVariableProperty row = variableRow(ctx);
        ctx.require("the blackboard has a row for '" + VARIABLE + "'", row != null);
        return new float[]{row.getPositionX() + row.getSizeWidth() / 2f,
                row.getPositionY() + row.getSizeHeight() / 2f};
    }

    /**
     * A point in the canvas with nothing under it.
     *
     * <p>⚠️ Hit-tested rather than written down. Whether the choice is offered at all depends on the
     * drop landing on open canvas — onto a port it takes the getter, which is what a drop always did
     * — and where the nodes are depends on where this scenario put them and where the canvas is
     * panned. A fixed point that drifted onto a node would report "the menu never opened", which is
     * a true sentence about the wrong thing.
     */
    private static float[] emptyCanvasPoint(TestContext ctx) {
        GraphView view = scriptView(ctx).getCurrentView();
        for (float fy = 0.85f; fy >= 0.25f; fy -= 0.1f) {
            for (float fx = 0.3f; fx <= 0.85f; fx += 0.1f) {
                float x = view.getPositionX() + view.getSizeWidth() * fx;
                float y = view.getPositionY() + view.getSizeHeight() * fy;
                if (onOpenCanvas(ctx.requireUI().hitTestAtScreen(x, y))) {
                    return new float[]{x, y};
                }
            }
        }
        ctx.require("the canvas has somewhere empty to drop on", false);
        return new float[]{0, 0};
    }

    private static boolean onOpenCanvas(@Nullable UIElement hit) {
        for (UIElement up = hit; up != null; up = up.getParent()) {
            if (up instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement
                    || up instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.PortElement
                    || up instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.gui.blackboard.Blackboard
                    || up instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphInspector) {
                return false;
            }
        }
        return hit != null;
    }

    /** What the open Get/Set menu is offering, in the order it offers it. */
    private static List<String> menuEntries(TestContext ctx) {
        List<String> entries = new ArrayList<>();
        for (var menu : ctx.query(".__blackboard_context-menu__").list()) {
            List<com.lowdragmc.lowdraglib2.gui.ui.elements.Label> labels = new ArrayList<>();
            collect(menu.element(), com.lowdragmc.lowdraglib2.gui.ui.elements.Label.class, labels);
            for (var label : labels) {
                entries.add(label.getValue() == null ? "" : label.getValue().getString());
            }
        }
        return entries;
    }

    private static void clickMenuEntry(TestContext ctx, String text) {
        for (var menu : ctx.query(".__blackboard_context-menu__").list()) {
            List<com.lowdragmc.lowdraglib2.gui.ui.elements.Label> labels = new ArrayList<>();
            collect(menu.element(), com.lowdragmc.lowdraglib2.gui.ui.elements.Label.class, labels);
            for (var label : labels) {
                if (label.getValue() != null && text.equals(label.getValue().getString())) {
                    float x = label.getPositionX() + label.getSizeWidth() / 2f;
                    float y = label.getPositionY() + label.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, 0);
                    ctx.input().mouseUp(x, y, 0);
                    return;
                }
            }
        }
        ctx.require("the menu is offering '" + text + "'", false);
    }

    /** Every {@code Set Var} in the graph — the Set arm's whole observable. */
    private static List<NodeModel> setVarNodes(TestContext ctx) {
        List<NodeModel> found = new ArrayList<>();
        for (var model : graphModel(ctx).getNodeModels()) {
            if (model instanceof NodeModel node && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode) {
                found.add(node);
            }
        }
        return found;
    }

    /** Every variable getter — the arm a drop always had. */
    private static List<Object> getterNodes(TestContext ctx) {
        List<Object> found = new ArrayList<>();
        for (var model : graphModel(ctx).getNodeModels()) {
            if (model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.VariableNodeModel) {
                found.add(model);
            }
        }
        return found;
    }

    /** The type the spawned setter's value pin came up as — {@code UNKNOWN} if it took no declaration. */
    @Nullable
    private static TypeHandle valuePinType(NodeModel node) {
        for (var port : node.getInputPorts()) {
            if ("value".equals(port.getPortId())) {
                return port.getDataTypeHandle();
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(@Nullable UIElement element, Class<?> type, List<T> into) {
        if (element == null) {
            return;
        }
        for (UIElement child : element.getChildren()) {
            if (type.isInstance(child)) {
                into.add((T) child);
            }
            collect(child, type, into);
        }
    }

    // ---- gestures on a control of the event node ----

    /**
     * Clicks a control on the event node, having first slid the node so the control is on screen
     * and then checked that it is — a control outside the canvas still has bounds, and a click at
     * them presses whatever is drawn there.
     */
    private static void clickControl(ScenarioBuilder s, String label, String selector) {
        clickControl(s, label, selector, ScriptEventParamsScenario::eventModel);
    }

    /** As above, for a control on the body of {@code node} — the node slid into view is that one. */
    private static void clickControl(ScenarioBuilder s, String label, String selector,
                                     java.util.function.Function<TestContext, NodeModel> node) {
        float[] at = new float[2];
        s.step(label + " :reveal", ctx -> revealOnCanvas(ctx, selector, bodyIndex(ctx, selector), node.apply(ctx)))
                .settleMs(250)
                .waitUntil(label + " :scrolled into view", ctx -> scrollIntoPanel(ctx, selector, bodyIndex(ctx, selector)))
                .settleMs(150)
                .check(label + " :is on the canvas", ctx -> onCanvas(ctx, selector, bodyIndex(ctx, selector)))
                .step(label + " :hover", ctx -> {
                    var bounds = ctx.query(selector).nth(bodyIndex(ctx, selector)).one().bounds();
                    at[0] = bounds.centerX();
                    at[1] = bounds.centerY();
                    ctx.input().moveTo(at[0], at[1]);
                })
                .settleMs(150)
                .check(label + " :the cursor reached it", ctx ->
                        ctx.query(selector).nth(bodyIndex(ctx, selector)).one().isHovered())
                .step(label, ctx -> {
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                });
    }

    /** Every match of {@code selector}, with its bounds and whether it sits in the inspector — the useful half of a missed click. */
    private static void logControls(TestContext ctx, String selector) {
        GraphView view = scriptView(ctx).getCurrentView();
        int n = ctx.count(selector);
        StringBuilder log = new StringBuilder(selector + " x" + n + " canvas "
                + view.getPositionX() + "," + view.getPositionY() + " " + view.getSizeWidth() + "x" + view.getSizeHeight()
                + " inspector " + view.inspector.getPositionX() + "," + view.inspector.getPositionY()
                + " " + view.inspector.getSizeWidth() + "x" + view.inspector.getSizeHeight()
                + " selected=" + view.isSelected(eventModel(ctx)));
        for (int i = 0; i < n; i++) {
            var match = ctx.query(selector).nth(i).one();
            boolean inInspector = false;
            for (UIElement up = match.element(); up != null; up = up.getParent()) {
                if (up == view.inspector) {
                    inInspector = true;
                    break;
                }
            }
            log.append(" | [").append(i).append("] ").append(match.bounds().centerX()).append(",")
                    .append(match.bounds().centerY()).append(inInspector ? " inspector" : " body");
        }
        ctx.log(log.toString());
    }

    /** Slides {@code node} until the nth match of {@code selector} is inside the canvas. */
    private static void revealOnCanvas(TestContext ctx, String selector, int index, NodeModel node) {
        GraphView view = scriptView(ctx).getCurrentView();
        ctx.require("the node is still there", node != null);
        var bounds = ctx.query(selector).nth(index).one().bounds();
        float minX = view.getPositionX() + 24f;
        float maxX = view.getPositionX() + view.getSizeWidth() - 24f;
        float minY = view.getPositionY() + 40f;
        float maxY = view.getPositionY() + view.getSizeHeight() - 40f;
        float dx = bounds.centerX() < minX ? minX - bounds.centerX()
                : bounds.centerX() > maxX ? maxX - bounds.centerX() : 0f;
        float dy = bounds.centerY() < minY ? minY - bounds.centerY()
                : bounds.centerY() > maxY ? maxY - bounds.centerY() : 0f;
        if (dx == 0f && dy == 0f) {
            return;
        }
        var container = view.getContentViewContainer();
        var origin = container.worldToLocalLayoutOffset(new Vector2f(0f, 0f));
        var moved = container.worldToLocalLayoutOffset(new Vector2f(dx, dy));
        var position = node.getPosition();
        node.setPosition(new Vector2f(position.x + moved.x - origin.x, position.y + moved.y - origin.y));
    }

    private static boolean scrollIntoPanel(TestContext ctx, String selector, int index) {
        UIElement control = ctx.query(selector).nth(index).one().element();
        UIElement clip = null;
        for (UIElement up = control.getParent(); up != null; up = up.getParent()) {
            if (!up.getStyle().overflowVisible()) {
                clip = up;
                break;
            }
        }
        // ⚠️ Whether the clip is INSIDE the canvas, not whether it IS the canvas. A wheel anywhere
        // over the canvas zooms, so there is nothing to scroll wherever the clipping happens — and
        // the identity test this used to be broke the moment LDLib2 put another clipping element
        // between a node's controls and the canvas: every poll then "scrolled" the node body, which
        // zoomed the graph out a notch, which made the control smaller, until the wait timed out on
        // a canvas shrunk to nothing. The screenshot of that failure is what it looks like.
        GraphView view = scriptView(ctx).getCurrentView();
        for (UIElement up = clip; up != null; up = up.getParent()) {
            if (up == view || up == view.getContentViewContainer()) {
                return true;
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
        ctx.input().scroll(clip.getContentX() + clip.getContentWidth() / 2f,
                clip.getContentY() + clip.getContentHeight() / 2f,
                bottom > viewBottom ? -1 : 1);
        return false;
    }

    private static boolean onCanvas(TestContext ctx, String selector, int index) {
        GraphView view = scriptView(ctx).getCurrentView();
        var bounds = ctx.query(selector).nth(index).one().bounds();
        ctx.log(selector + "[" + index + "] at " + bounds.centerX() + "," + bounds.centerY()
                + " canvas " + view.getPositionX() + ".." + (view.getPositionX() + view.getSizeWidth())
                + " / " + view.getPositionY() + ".." + (view.getPositionY() + view.getSizeHeight()));
        return bounds.centerX() > view.getPositionX()
                && bounds.centerX() < view.getPositionX() + view.getSizeWidth()
                && bounds.centerY() > view.getPositionY()
                && bounds.centerY() < view.getPositionY() + view.getSizeHeight();
    }

    private static void clearAndType(TestContext ctx, String text, java.util.function.Consumer<Character> afterEach) {
        // ⚠️ The click put the caret wherever in the text it landed, and Backspace only eats what
        // is before it: on "param" clicked in the middle, twelve of them left "am" and the name
        // came out "damageam". End first, and Delete for whatever an End that is not handled leaves.
        ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_END, 0);
        ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_END, 0);
        for (int i = 0; i < 12; i++) {   // longer than the default name
            ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
            ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
        }
        for (int i = 0; i < 12; i++) {
            ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE, 0);
            ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE, 0);
        }
        for (char c : text.toCharArray()) {
            ctx.input().charTyped(c, 0);
            afterEach.accept(c);
        }
    }
}
