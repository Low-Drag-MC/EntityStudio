package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>The Inspector's component header, the way Unity draws one</b>: the switch at the start of the
 * bar, a {@code ...} menu at the end, and an Add Component that searches instead of listing.
 *
 * <p>⚠️ <b>This exists because nothing covered any of it.</b> The UI suite ran 201 checks and not one
 * of them pressed anything in a component group — the same blind spot the scene gizmo had. Every
 * assertion here therefore presses the <i>actual</i> control and then reads the <i>data</i>: a check
 * that called {@code setEnabled} or {@code removeComponent} itself would stay green through a
 * rewiring, which is precisely the failure this is for.
 *
 * <p>Three things are pinned that are invisible from anywhere else:
 * <ul>
 *   <li><b>The switch does not fold the group.</b> The bar toggles the fold on MOUSE_DOWN, so a
 *       control put on it that does not stop the event collapses the component you just clicked
 *       into. Measured by counting the group bodies still on screen.</li>
 *   <li><b>The library offers exactly what can be added.</b> A type already on the object is left
 *       out — which is what says the picker asks {@code ESObject.addRefusalReason} rather than
 *       reinventing the rule, the drift that {@code ComponentAddRefusalTest} describes.</li>
 *   <li><b>The search narrows.</b> Typing leaves the match and drops a type that is offered but does
 *       not match — not merely "something is still on screen".</li>
 *   <li><b>Move Up / Move Down really move it</b>, asserted on the object's component order rather
 *       than on which row is drawn where, and <b>undo puts it back</b> — including putting a removed
 *       component back at the index it was taken from.</li>
 * </ul>
 *
 * <p>⚠️ The undo steps call {@code historyView.undo()} rather than pressing a key, because
 * <b>this editor has no undo shortcut</b> — LDLib2 wires none, and the History panel's rows are the
 * only way in. That is what the panel's own control calls, so the action under test is still ours.
 */
@LDLRegisterClient(name = "es_inspector", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class InspectorComponentScenario implements UIScenario {

    /** The component the object starts with, and the one the menu moves and removes. */
    private static final String PRESENT = "mesh_renderer";
    /** A second one it starts with, so the list is long enough for a position to be distinguishable. */
    private static final String SECOND = "animation";
    /** Added through the library: matches "character", and is not a pose source. */
    private static final String WANTED = "character_movement";
    /** Offered but not matched by the search word — the half that says the search actually filtered. */
    private static final String UNMATCHED = "walk_forward";
    /** Declares a companion — see {@code ESComponentType#companions}. */
    private static final String PRODUCER = "player_input";
    /** What {@link #PRODUCER} brings along. */
    private static final String COMPANION = "input_context";
    /** The live speed row, its raw text and the override before typing — see the loop that types into it. */
    private static final String REMOVED_ID = "es.inspector.removed_id";
    private static final String ADDED_IDS = "es.inspector.added_ids";
    private static final String SPEED_ROW = "es.inspector.speed_row";
    private static final String SPEED_TEXT = "es.inspector.speed_text";
    private static final String SPEED_OVERRIDE = "es.inspector.speed_override";
    /** The name this scenario writes its script asset under — removed again in teardown. */
    private static final String VARS_ASSET = "UiTestVars";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "inspector").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // ⚠️ The Inspector shares its column with the Hierarchy, and everything this scenario presses
        // is BELOW the object's name, switches and nine transform fields. In a smaller window that is
        // already past the bottom of the pane, and the runner reports it as "the element is occluded"
        // — which reads like the switch is broken rather than like the pane is short.
        EsUiTest.collapseView(s, "the Hierarchy, so the whole component list is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView, ctx -> EsUiTest.editor(ctx).inspectorView);

        // ⚠️ TWO components to start with, and the reason is a mutation that went green: with a list
        // of two, "move down one" and "move down two" both clamp to the end, and "put it back where
        // it was" and "append it" are the same place. A fixture that cannot tell those apart scores
        // the right implementation and three wrong ones identically. Three rows can.
        s.settleMs(600).step("an object carrying two components, selected", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject subject = new ESObject("Subject");
            root.addChild(subject);
            for (String type : List.of(PRESENT, SECOND)) {
                ESComponent created = ESComponents.create(type);
                ctx.require("the fixture component '" + type + "' exists", created != null);
                subject.addComponent(created);
            }
            EsUiTest.editor(ctx).onObjectSelected(subject);
        }).settleMs(500).awaitElement("#es_component_enabled_" + PRESENT);

        // ---- the switch is on the bar ----
        s.group("the component switch lives on the header bar", g -> g
                // Unity's header order: the kind's icon first, then the switch, then the name — the
                // icon is the same picture the Add Component library shows for the kind
                .check("the bar opens with the kind's icon, before the switch", ctx -> {
                    var icon = ctx.el("#es_component_icon_" + PRESENT).element();
                    var toggle = ctx.el("#es_component_enabled_" + PRESENT).element();
                    var bar = icon.getParent();
                    int iconAt = bar.getChildren().indexOf(icon);
                    int toggleAt = bar.getChildren().indexOf(toggle);
                    ctx.log("icon at " + iconAt + ", switch at " + toggleAt + " of " + bar.getChildren().size()
                            + ", icon " + icon.getSizeWidth() + "x" + icon.getSizeHeight());
                    return iconAt == 1 && toggleAt == 2 && bar == toggle.getParent()
                            && icon.isDisplayed() && icon.getSizeWidth() > 0 && icon.getSizeHeight() > 0;
                })
                .check("it starts on", ctx -> component(ctx, PRESENT).isEnabled())
                .step("remember how many groups are unfolded", ctx ->
                        ctx.put(UNFOLDED, unfoldedGroups(ctx)))
                .click("#es_component_enabled_" + PRESENT)
                .settleMs(200)
                // the data, not the widget: a toggle that looks flipped and wrote nothing is the
                // failure worth catching
                .check("pressing it switched the component off", ctx ->
                        !component(ctx, PRESENT).isEnabled())
                // ⚠️ the bar is also the fold control. A control on it that does not stop MOUSE_DOWN
                // folds the group away under the cursor, which reads as "the inspector went blank"
                .check("and it did not fold the group", ctx -> {
                    int now = unfoldedGroups(ctx);
                    ctx.log("unfolded group bodies: " + ctx.<Integer>get(UNFOLDED) + " -> " + now);
                    return now == ctx.<Integer>get(UNFOLDED);
                })
                .click("#es_component_enabled_" + PRESENT)
                .settleMs(200)
                .check("and it switches back on", ctx -> component(ctx, PRESENT).isEnabled()));

        // ---- Add Component is a searchable library, not a modal list ----
        s.group("Add Component searches", g -> {
            // ⚠️ NOT .click(): LDLib2's Button fires on MOUSE_DOWN, so the library is already on
            // screen — on top of the button, since it opens at the cursor — when the release step
            // tries to resolve the same selector again. Every press below that opens something
            // over itself is aimed once and then dispatched at that point.
            EsUiTest.clickPoint(g, "open the Add Component library", EsUiTest.at("#es_add_component"));
            g.settleMs(400)
                .awaitElement("#es_add_component_search")
                .check("the library came up at the cursor, not as a dialog", ctx ->
                        ctx.count("#es_add_component_search") == 1)
                // the end-to-end half of ComponentAddRefusalTest: one predicate, asked by both
                .check("what the object already has is not offered", ctx -> {
                    ctx.log("offered " + PRESENT + " rows: " + ctx.count("#es_pick_" + PRESENT));
                    return ctx.count("#es_pick_" + PRESENT) == 0;
                })
                .check("what it can still take is", ctx -> ctx.count("#es_pick_" + WANTED) == 1
                        && ctx.count("#es_pick_" + UNMATCHED) == 1)
                .screenshot("80_add_component_library")
                .typeInto("#es_add_component_search", "character")
                .settleMs(400)
                .check("typing narrowed it to the match", ctx ->
                        ctx.count("#es_found_" + WANTED) == 1)
                .check("and dropped the one that does not match", ctx -> {
                    ctx.log("unmatched rows in the results: " + ctx.count("#es_found_" + UNMATCHED));
                    return ctx.count("#es_found_" + UNMATCHED) == 0;
                });
            doubleClickPoint(g, "pick it", "#es_found_" + WANTED);
            g.settleMs(600)
                .check("picking it attached the component", ctx -> find(ctx, WANTED) != null)
                .check("and the library closed itself", ctx ->
                        ctx.count("#es_add_component_search") == 0)
                // ⚠️ This is the step that caught InspectorRefresh being silenced process-wide by a
                // load on the server thread — green on its own, red in a full run. It is a check
                // rather than a wait so that a panel which never grows the group says what it is.
                .check("the Inspector grew a group for it", ctx -> {
                    ctx.log("groups on screen = " + ctx.count(".__configurator-group_container__")
                            + ", showing " + selectedName(ctx));
                    return ctx.count("#es_component_menu_" + WANTED) > 0;
                });
        });

        // ---- the ... menu reorders, and the order is the object's ----
        s.group("the ... menu moves a component, and undo puts it back", g -> {
            EsUiTest.clickPoint(g, "open the first component's menu",
                    EsUiTest.at("#es_component_menu_" + PRESENT));
            g.settleMs(300)
                .awaitElement("#es_menu_remove_component")
                .screenshot("81_component_menu")
                // absent, not greyed: there is nothing above the first one
                .check("the first component is not offered Move Up", ctx ->
                        ctx.count("#es_menu_move_up") == 0)
                .check("but it is offered Move Down", ctx -> ctx.count("#es_menu_move_down") == 1);
            EsUiTest.clickPoint(g, "move it down", EsUiTest.at("#es_menu_move_down"));
            g.settleMs(500)
                // exactly one place, not "somewhere after where it was" — the clamp at the end of
                // the list hides an off-by-one when there are only two rows
                .check("it moved down exactly one place", ctx -> {
                    ctx.log("order = " + order(ctx));
                    return order(ctx).equals(List.of(SECOND, PRESENT, WANTED));
                })
                // no keyboard shortcut exists for undo in this editor yet (LDLib2 wires none), so
                // this calls what the History panel's own row calls — see the note in the class doc
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(400)
                .check("undo put it back", ctx ->
                        order(ctx).equals(List.of(PRESENT, SECOND, WANTED)))
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .settleMs(400)
                .check("and redo moved it again", ctx ->
                        order(ctx).equals(List.of(SECOND, PRESENT, WANTED)));
        });

        // ---- the ... menu removes, and that is undoable too ----
        s.group("the ... menu is where remove lives now", g -> {
            g.step("remember the component's id", ctx -> ctx.put(REMOVED_ID, component(ctx, PRESENT).id()));
            EsUiTest.clickPoint(g, "open the component menu",
                    EsUiTest.at("#es_component_menu_" + PRESENT));
            g.settleMs(300).awaitElement("#es_menu_remove_component");
            EsUiTest.clickPoint(g, "remove the component",
                    EsUiTest.at("#es_menu_remove_component"));
            g.settleMs(500)
                .check("the component is off the object", ctx -> find(ctx, PRESENT) == null)
                .check("and the one beside it was left alone", ctx -> find(ctx, WANTED) != null)
                .check("its group went with it", ctx ->
                        ctx.count("#es_component_menu_" + PRESENT) == 0)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(500)
                // ⚠️ a fresh instance carrying the recorded NBT, not the one that was removed —
                // removing ends a component, so undo cannot hand the same object back
                .check("undo brought it back", ctx -> find(ctx, PRESENT) != null)
                // ⚠️ under its own id: a reference to it, and a nested prefab's record, name it by that —
                // brought back under a new one, it was another component to both
                .check("as itself, by its id", ctx -> component(ctx, PRESENT).id().equals(ctx.get(REMOVED_ID)))
                // ⚠️ the middle, on purpose: putting it back at the end would look identical if the
                // component under test happened to be the last one
                .check("in the middle, where it was taken from", ctx -> {
                    ctx.log("order after undo = " + order(ctx));
                    return order(ctx).equals(List.of(SECOND, PRESENT, WANTED));
                })
                .check("and the Inspector shows it again", ctx ->
                        ctx.count("#es_component_menu_" + PRESENT) == 1);
        });

        // ---- a type that cannot work alone brings its companion ----
        s.group("adding a player input brings an input context with it", g -> {
            EsUiTest.clickPoint(g, "open the Add Component library", EsUiTest.at("#es_add_component"));
            g.settleMs(400)
                .awaitElement("#es_add_component_search")
                .typeInto("#es_add_component_search", "player")
                .settleMs(400);
            doubleClickPoint(g, "pick Player Input", "#es_found_" + PRODUCER);
            g.settleMs(600)
                // ⚠️ Both, and the second is the point. On its own the producer runs a script when an
                // input action fires — and binds no key, so no action is ever evaluated, so the
                // script never runs. That was reported as "what use is player input", and nothing on
                // screen said a second component was missing.
                .check("the producer is on the object", ctx -> find(ctx, PRODUCER) != null)
                .check("and so is the context it cannot work without", ctx -> {
                    ctx.log("order = " + order(ctx));
                    return find(ctx, COMPANION) != null;
                })
                .check("the context arrives naming the built-in controls, so a key actually binds",
                        ctx -> {
                            var context = (com.lowdragmc.entitystudio.runtime.input
                                    .InputContextComponent) component(ctx, COMPANION);
                            ctx.log("context ref = '" + context.contextRef() + "'");
                            return !context.contextRef().isEmpty();
                        })
                .step("remember their ids", ctx -> ctx.put(ADDED_IDS,
                        List.of(component(ctx, PRODUCER).id(), component(ctx, COMPANION).id())))
                // one click, one undo: a companion that survived would be a row the author never
                // added and cannot explain
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(400)
                .check("undo takes back both", ctx ->
                        find(ctx, PRODUCER) == null && find(ctx, COMPANION) == null)
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .settleMs(400)
                .check("and redo brings back both", ctx ->
                        find(ctx, PRODUCER) != null && find(ctx, COMPANION) != null)
                .check("the very ones, by their ids", ctx -> ctx.get(ADDED_IDS).equals(
                        List.of(component(ctx, PRODUCER).id(), component(ctx, COMPANION).id())));
        });

        // ⚠️⚠️⚠️ <b>The rows describe ANOTHER document, and an author edits that one somewhere
        // else.</b> Configurators are built once, when a thing is selected — so widening a blueprint
        // variable to Instance Editable and saving left this list showing the old answer until the
        // author clicked away and back. Reported as "the scope did not take". Nothing in the
        // blueprint editor can fix it from its side: a revalidate() there rebuilds the blueprint's
        // panel, not this one.
        //
        // ⚠️ The whole point of the test is that NOTHING re-selects the subject between the two
        // halves. A version that called onObjectSelected again would pass against the bug.
        s.group("the Blueprint Overrides rows follow the blueprint, with nothing re-selected", g -> {
            g.step("give the subject a blueprint whose only variable is local", ctx -> {
                        var blueprint = new com.lowdragmc.entitystudio.gui.editor.animgraph.abp
                                .AnimationBlueprint();
                        var alpha = blueprint.addVariable(com.lowdragmc.entitystudio.core.animgraph
                                .ir.VarType.FLOAT);
                        blueprint.renameVariable(alpha, "Alpha");
                        ctx.put(OVERRIDE_BLUEPRINT, blueprint);
                        var provider = EsUiTest.fileProvider(com.lowdragmc.entitystudio.gui.editor
                                .resource.AnimationBlueprintResource.INSTANCE);
                        var path = provider.createSubPath("AutoTestOverrideRows");
                        provider.addResource(path, com.lowdragmc.entitystudio.gui.editor.resource
                                .AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
                        ctx.put(OVERRIDE_PATH, path);

                        // ⚠️ Its own object. The shared Subject already carries an `animation`
                        // component, and an object takes one pose source — adding a second was
                        // refused silently, so the first version of this test watched an Inspector
                        // showing a component that was never there and "failed" whatever the code did.
                        var probe = new ESObject("OverrideProbe");
                        EsUiTest.editor(ctx).prefabRoot().addChild(probe);
                        var abp = new com.lowdragmc.entitystudio.runtime.prefab
                                .AnimationBlueprintComponent();
                        abp.setBlueprintRef(path.getPathWithType());
                        probe.addComponent(abp);
                        ctx.require("the blueprint component was accepted",
                                probe.getComponent(com.lowdragmc.entitystudio.runtime.prefab
                                        .AnimationBlueprintComponent.class) != null);
                        ctx.put(OVERRIDE_PROBE, abp);
                        EsUiTest.editor(ctx).onObjectSelected(probe);
                    })
                    .settleMs(800)
                    .check("so the component offers no overrides at all", ctx -> {
                        var group = overridesGroup(ctx);
                        ctx.log("Blueprint Overrides group = " + group);
                        return group == null;
                    })
                    .step("widen it to Instance Editable and save, as an author would", ctx -> {
                        var blueprint = ctx.<com.lowdragmc.entitystudio.gui.editor.animgraph.abp
                                .AnimationBlueprint>get(OVERRIDE_BLUEPRINT);
                        blueprint.variable("Alpha").setScope(com.lowdragmc.lowdraglib2
                                .nodegraphtookit.model.variable.VariableScope.EXPOSED);
                        // ⚠️⚠️ And an ENUM one beside it. An override row is built straight from the
                        // configurator accessor — there is no TypeHandle fallback on this path, the
                        // way there is for a node option — and an enum has no Java field behind it,
                        // so the accessor could not name its constants and returned a bare row: the
                        // variable's name with nothing to pick with. Reported twice.
                        var enumType = enumVariableType(blueprint);
                        ctx.require("the blackboard offers an enum type at all", enumType != null);
                        var mode = blueprint.addVariable(enumType);
                        blueprint.renameVariable(mode, "Mode");
                        mode.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable
                                .VariableScope.EXPOSED);
                        var provider = EsUiTest.fileProvider(com.lowdragmc.entitystudio.gui.editor
                                .resource.AnimationBlueprintResource.INSTANCE);
                        provider.addResource(ctx.get(OVERRIDE_PATH), com.lowdragmc.entitystudio.gui
                                .editor.resource.AnimationBlueprintResource.INSTANCE
                                .serializeBlueprint(blueprint));
                    })
                    // the component re-reads the projection on a cadence rather than every tick —
                    // a stat syscall per entity per tick cost a movement correction once already
                    .timeoutMs(15_000).waitUntil("the row appears without anything being clicked",
                            ctx -> {
                                var abp = ctx.<com.lowdragmc.entitystudio.runtime.prefab
                                        .AnimationBlueprintComponent>get(OVERRIDE_PROBE);
                                var group = overridesGroup(ctx);
                                ctx.log("exposed = " + abp.exposedVariables().size()
                                        + "; group = " + group);
                                return group != null;
                            })
                    .check("and it is Alpha's row", ctx -> {
                        List<com.lowdragmc.lowdraglib2.configurator.ui.Configurator> rows =
                                new java.util.ArrayList<>();
                        collect(overridesGroup(ctx),
                                com.lowdragmc.lowdraglib2.configurator.ui.Configurator.class, rows);
                        var names = rows.stream().filter(r -> r != overridesGroup(ctx))
                                .map(r -> r.getLabel().getString()).toList();
                        ctx.log("override rows: " + names);
                        return names.stream().anyMatch("Alpha"::equalsIgnoreCase);
                    })
                    .check("and the enum one can actually be picked, not just named", ctx -> {
                        List<com.lowdragmc.lowdraglib2.configurator.ui.Configurator> rows =
                                new java.util.ArrayList<>();
                        collect(overridesGroup(ctx),
                                com.lowdragmc.lowdraglib2.configurator.ui.Configurator.class, rows);
                        var row = rows.stream()
                                .filter(r -> "Mode".equalsIgnoreCase(r.getLabel().getString()))
                                .findFirst().orElse(null);
                        ctx.log("the Mode row is a " + (row == null ? null
                                : row.getClass().getSimpleName()));
                        return row instanceof com.lowdragmc.lowdraglib2.configurator.ui
                                .SelectorConfigurator<?> selector
                                && !selector.selector.getCandidates().isEmpty();
                    })
                    .step("narrow it back to local and save again", ctx -> {
                        var blueprint = ctx.<com.lowdragmc.entitystudio.gui.editor.animgraph.abp
                                .AnimationBlueprint>get(OVERRIDE_BLUEPRINT);
                        blueprint.variable("Alpha").setScope(com.lowdragmc.lowdraglib2
                                .nodegraphtookit.model.variable.VariableScope.LOCAL);
                        blueprint.variable("Mode").setScope(com.lowdragmc.lowdraglib2
                                .nodegraphtookit.model.variable.VariableScope.LOCAL);
                        var provider = EsUiTest.fileProvider(com.lowdragmc.entitystudio.gui.editor
                                .resource.AnimationBlueprintResource.INSTANCE);
                        provider.addResource(ctx.get(OVERRIDE_PATH), com.lowdragmc.entitystudio.gui
                                .editor.resource.AnimationBlueprintResource.INSTANCE
                                .serializeBlueprint(blueprint));
                    })
                    // ⚠️ Both ways. A group that only ever grew would pass the half above while
                    // leaving a row for a variable nobody may override any more.
                    .timeoutMs(15_000).waitUntil("and it goes away again", ctx ->
                            overridesGroup(ctx) == null);
        });

        // ---- a script's exposed variables are Details rows on its component (doc 24 §12.3 item 5) ----
        s.group("a script's exposed variable is a row on the script component", g -> {
            g.step("give the subject a script declaring an exposed 'speed' of 2", ctx -> {
                        String ref = writeVarsScript(false);
                        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
                        script.setScriptRef(ref);
                        subject(ctx).addComponent(script);
                        EsUiTest.editor(ctx).onObjectSelected(subject(ctx));
                    })
                    .settleMs(600)
                    // the groups come up folded and build their rows when unfolded; the bar is the fold
                    // control, so a click on its title is what a user does to open it
                    .step("unfold the Script group", ctx -> {
                        var script = scriptGroup(ctx);
                        ctx.require("the Script group is in the Inspector", script != null);
                        ctx.require("and folded to begin with", script.isCollapse());
                        var title = script.label;
                        float x = title.getPositionX() + title.getSizeWidth() / 2f;
                        float y = title.getPositionY() + title.getSizeHeight() / 2f;
                        ctx.input().mouseDown(x, y, 0);
                        ctx.input().mouseUp(x, y, 0);
                    })
                    .settleMs(400)
                    .waitUntil("the 'speed' row came up under the script component", ctx -> numberRow(ctx, "speed") != null)
                    .check("and the private 'hidden' one did not", ctx -> numberRow(ctx, "hidden") == null)
                    .check("an exposed Object variable is the Hierarchy-drop reference row, not a number", ctx ->
                            numberRow(ctx, "weapon") == null
                                    && labelledRow(ctx, "weapon") instanceof com.lowdragmc.entitystudio.gui.editor.configurator.ObjectRefConfigurator)
                    .check("it shows the declaration's default, exactly 2", ctx -> {
                        String text = numberRow(ctx, "speed").textField.getText();
                        ctx.log("speed row shows '" + text + "'");
                        return Float.parseFloat(text) == 2f;
                    })
                    .step("click into the speed row", ctx -> {
                        var row = numberRow(ctx, "speed");
                        ctx.put(SPEED_ROW, row);
                        ctx.put(SPEED_TEXT, row.textField.getRawText());
                        var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                        ctx.put(SPEED_OVERRIDE, String.valueOf(script.variableOverride("speed")));
                        var field = row.textField;
                        float x = field.getPositionX() + field.getSizeWidth() / 2f;
                        float y = field.getPositionY() + field.getSizeHeight() / 2f;
                        ctx.input().mouseDown(x, y, 0);
                        ctx.input().mouseUp(x, y, 0);
                    })
                    // the text half of this is the reading taken one step earlier, so what it
                    // actually says is "the click focused this row and did not replace it"
                    .check("it took the keyboard without replacing the row",
                            ctx -> speedRowReads(ctx, ctx.get(SPEED_TEXT)));
            // ⚠️ One keystroke per step, checking after each. Written as a single step — click, eight
            // backspaces, a '5', Enter — the only assertion was the document at the end, and that is
            // blind to the exact failure this pane is prone to: the Inspector rebuilds its groups
            // whenever the document changes, and a row rebuilt under the cursor takes the keyboard
            // with it, so every keystroke after the first goes nowhere while the end state can still
            // look right. The identity check below is what says the row survived.
            //
            // ⚠️ getRawText(), not getText(): a number field keeps the last text that PARSED in
            // getText(), so mid-deletion getText() still reads the old value and cannot tell a
            // keystroke that landed from one that did not.
            for (int i = 0; i < 8; i++) {
                int index = i;
                g.step("backspace " + (index + 1), ctx -> {
                            ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
                            ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
                        })
                        // ⚠️ The declaration's default is a single character, so only the first of
                    // these has anything to delete; the rest say "an extra backspace on an empty
                    // field changes nothing and does not cost the row its keyboard", which is a
                    // smaller claim but not a vacuous one — a field that re-read its supplier on
                    // an empty commit would refill itself here.
                    .check(index == 0 ? "the row is still the same live row, one character shorter"
                                    : "and a further backspace leaves the empty field alone", ctx -> {
                            String start = ctx.get(SPEED_TEXT);
                            String want = start.length() > index
                                    ? start.substring(0, start.length() - index - 1) : "";
                            return speedRowReads(ctx, want);
                        });
            }
            // ⚠️ And the deletion never reached the component: an empty field is not a number, so
            // nothing is committed on the way past. A row that wrote a 0 there would have been
            // invisible to the single check this replaced, which only ever looked once everything
            // had been typed — and would have left the instance overriding a variable the author
            // never meant to touch.
            g.check("emptying the field wrote nothing: the instance's override is where it was", ctx -> {
                        var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                        ctx.log("override while empty = " + script.variableOverride("speed")
                                + ", was " + ctx.<String>get(SPEED_OVERRIDE));
                        return String.valueOf(script.variableOverride("speed")).equals(ctx.get(SPEED_OVERRIDE));
                    })
                    .step("type '5'", ctx -> ctx.input().charTyped('5', 0))
                    .check("the field reads 5 and the component took it", ctx -> {
                        var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                        ctx.log("override = " + script.variableOverride("speed"));
                        return speedRowReads(ctx, "5")
                                && script.variableOverride("speed") instanceof Float f && Math.abs(f - 5f) < 1e-4f;
                    })
                    .step("commit with Enter", ctx -> {
                        ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0);
                        ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0);
                    })
                    .settleMs(400)
                    .check("the component took it as this instance's value, a Float", ctx -> {
                        var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                        Object own = script.variableOverride("speed");
                        ctx.log("override = " + own);
                        return own instanceof Float f && Math.abs(f - 5f) < 1e-4f;
                    })
                    // the editor runs no script, so this is the store the graph would read, as a Float;
                    // that a running script reads it is ScriptContextGameTest's claim
                    .check("and the runner's store holds it, typed as the declaration is", ctx -> {
                        var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                        Object seen = script.runner() == null ? null : script.runner().variable("speed");
                        return seen instanceof Float f && Math.abs(f - 5f) < 1e-4f;
                    })
                    // every asset kind is a variable type (doc 24 §12.9): the row is that kind's picker
                    .check("an exposed montage variable is the montage picker row, empty to begin with", ctx -> {
                        var row = labelledRow(ctx, "attack");
                        ctx.log("attack row = " + (row == null ? null : row.getClass().getSimpleName()));
                        // the picker's value is the library path, "" for none — not null
                        return row instanceof com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<?> picker
                                && (picker.getValue() == null || picker.getValue().isEmpty());
                    })
                    .check("an exposed ESComponent variable is the component-drop reference row", ctx ->
                            labelledRow(ctx, "brainScript") instanceof com.lowdragmc.entitystudio.gui.editor.configurator.ComponentRefConfigurator)
                    .screenshot("81_inspector_script_variable");
        });

        // ---- what follows the cursor off a component's bar is its name: two of a kind share an icon ----
        float[] bar = new float[2];
        s.step("press the Script bar", ctx -> {
            System.arraycopy(center(scriptGroup(ctx).label), 0, bar, 0, 2);
            ctx.input().moveTo(bar[0], bar[1]);
            ctx.input().mouseDown(bar[0], bar[1], Keys.MOUSE_LEFT);
        });
        s.step("nudge it", ctx -> ctx.input().dragTo(bar[0] + 1, bar[1] + 1, Keys.MOUSE_LEFT));
        s.step("leave the bar with the button held", ctx -> ctx.input().dragTo(bar[0], bar[1] + 40, Keys.MOUSE_LEFT));
        s.check("the drag shows the component's name", ctx -> {
            var handler = ctx.requireUI().getDragHandler();
            String name = scriptGroup(ctx).label.getText().getString();
            ctx.log("dragging " + handler.draggingObject + " as " + handler.dragTexture + ", the bar says '" + name + "'");
            return handler.isDragging() && !name.isBlank()
                    && handler.dragTexture instanceof com.lowdragmc.lowdraglib2.gui.texture.TextTexture text
                    && name.equals(text.text);
        });
        s.step("let go back on the bar", ctx -> {
            ctx.input().dragTo(bar[0], bar[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bar[0], bar[1], Keys.MOUSE_LEFT);
        });

        // ---- a component reference is set by dragging a component's bar onto the row (doc 24 §12.9) ----
        // the source is the Script group's own bar: pressing it must not fold the group, or the row
        // being aimed at is gone before the drop
        EsUiTest.drag(s, "drag the Script bar onto the 'brainScript' row",
                ctx -> center(scriptGroup(ctx).label),
                ctx -> center(labelledRow(ctx, "brainScript")));
        s.settleMs(400)
                .check("the group did not fold on the press", ctx -> !scriptGroup(ctx).isCollapse())
                .check("the component holds a reference to that component: this object's script", ctx -> {
                    var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                    Object own = script.variableOverride("brainScript");
                    ctx.log("brainScript override = " + own);
                    return own instanceof com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef ref
                            && subject(ctx).uuid().equals(ref.object())
                            && script.id().equals(ref.component());
                })
                .check("and the runner's store resolves it to the component itself", ctx -> {
                    var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                    return script.runner() != null && script.runner().variable("brainScript") == script;
                })
                .check("the row shows it", ctx -> {
                    var row = (com.lowdragmc.entitystudio.gui.editor.configurator.ComponentRefConfigurator) labelledRow(ctx, "brainScript");
                    return row.getValue() == component(ctx, "script");
                })
                .screenshot("81b_inspector_component_reference");

        // ---- saving the script over brings its new variable up with no refresh by hand (review point 5) ----
        s.group("saving the script over refreshes the rows on its own", g -> g
                .step("save the script asset over with an extra exposed 'extra' of 3", ctx -> {
                    var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                    String again = writeVarsScript(true);
                    ctx.log("saved over as " + again);
                    ctx.require("the same asset the component points at, not a second one",
                            again.equals(script.scriptRef()));
                })
                .waitUntil("the 'extra' row came up under the script component, unasked", ctx -> numberRow(ctx, "extra") != null)
                .check("showing its default, 3", ctx -> Float.parseFloat(numberRow(ctx, "extra").textField.getText()) == 3f)
                .check("the value typed before survived the rebuild, in the component and on the row", ctx -> {
                    var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                    return script.variableOverride("speed") instanceof Float f && Math.abs(f - 5f) < 1e-4f
                            && numberRow(ctx, "speed") != null
                            && Float.parseFloat(numberRow(ctx, "speed").textField.getText()) == 5f;
                })
                .check("and so did the component reference", ctx -> {
                    var script = (com.lowdragmc.entitystudio.runtime.script.ScriptComponent) component(ctx, "script");
                    return script.runner() != null && script.runner().variable("brainScript") == script;
                })
                .screenshot("81c_inspector_script_refreshed"));

        // ---- and none of that stops working because a second project is open ----
        //
        // ⚠️⚠️⚠️ Everything above runs with ONE editor in the window, which is the condition the whole
        // panel silently depended on: "the current editor" meant whichever was CONSTRUCTED last, and
        // LDLib2 puts a second one in the same window as soon as a second project is opened into it.
        // From that moment this panel changed the data and rebuilt no rows. Only the second editor is
        // new here — the remove and the undo press the same two controls the groups above do.
        s.group("a second project open in the window does not take this panel's refresh away", g -> {
            g.step("open a second prefab project, in a second editor of the same window", ctx -> {
                ESEditor first = EsUiTest.editor(ctx);
                var window = first.getWindow();
                ctx.require("the editor is in an EditorWindow", window != null);
                // the fold state this editor built up over the groups above — which the other
                // editor's load is about to be given the chance to wipe
                ctx.require("the script group is open", !scriptGroup(ctx).isCollapse());
                ctx.put(FIRST_EDITOR, first);
                var second = (ESEditor) window.createNewEditor(ESEditor::new);
                second.loadProject(new com.lowdragmc.entitystudio.gui.editor.ESPrefabProject(), null);
                ctx.put(SECOND_EDITOR, second);
                ctx.log("editors in the window: " + window.getEditors().size());
            });
            g.settleMs(600)
                .check("the window put the new one on top", ctx ->
                        ESEditor.current() == ctx.<Object>get(SECOND_EDITOR))
                .step("switch back to the first", ctx -> {
                    ESEditor first = ctx.get(FIRST_EDITOR);
                    first.getWindow().showEditor(first);
                })
                .settleMs(600)
                // every helper below resolves "the editor" this way, so a wrong answer here would make
                // the rest of the group read the other document instead of failing on the panel
                .check("which is the editor on screen again", ctx ->
                        EsUiTest.editor(ctx) == ctx.<Object>get(FIRST_EDITOR))
                .check("still showing the subject", ctx -> selectedName(ctx).equals("Subject"))
                .check("with a group for the component about to be removed", ctx ->
                        ctx.count("#es_component_menu_" + WANTED) == 1);
            EsUiTest.clickPoint(g, "open that component's menu",
                    EsUiTest.at("#es_component_menu_" + WANTED));
            g.settleMs(300).awaitElement("#es_menu_remove_component");
            EsUiTest.clickPoint(g, "remove it", EsUiTest.at("#es_menu_remove_component"));
            g.settleMs(600)
                .check("the component came off the object", ctx -> find(ctx, WANTED) == null)
                // ⚠️ THE ONE. The data always changed; what a second editor took away was the panel
                // being told, so the group stayed on screen until the object was selected again.
                .check("and its group went with it, with nothing re-selected by hand", ctx -> {
                    ctx.log("groups for " + WANTED + " still on screen: "
                            + ctx.count("#es_component_menu_" + WANTED));
                    return ctx.count("#es_component_menu_" + WANTED) == 0;
                })
                // ⚠️ The rebuild above reads the fold state back, which is the only moment it can be
                // seen to have survived. Loading the second project used to forgetFolds() the whole
                // process-wide set, so every group in THIS panel came back folded.
                .check("and this editor's folds are still its own", ctx ->
                        !scriptGroup(ctx).isCollapse())
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(600)
                .check("undo brought it back", ctx -> find(ctx, WANTED) != null)
                .check("and the panel grew the group again", ctx ->
                        ctx.count("#es_component_menu_" + WANTED) == 1)
                .screenshot("81d_inspector_with_a_second_project_open")
                // back to one editor, so the next scenario in the shard does not find two
                .step("close the second editor", ctx -> {
                    ESEditor second = ctx.get(SECOND_EDITOR);
                    ESEditor first = ctx.get(FIRST_EDITOR);
                    second.getWindow().removeEditor(second);
                    first.getWindow().showEditor(first);
                })
                .settleMs(400)
                .check("leaving the first one on screen", ctx ->
                        EsUiTest.editor(ctx) == ctx.<Object>get(FIRST_EDITOR));
        });

        s.settleMs(300).screenshot("82_inspector_after");
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        // ⚠️⚠️ <b>Take the script asset back out of the library.</b> This scenario writes
        // UiTestVars (twice — the save-over group writes it again) and the library survives between
        // runs, so without this every run leaves one more behind for the script picker to list.
        // The same leak once grew InputAssetScenario's contexts list to four times its panel's
        // height and pushed the cell it clicks off the bottom of the screen, failing several steps
        // from the cause; removing it is not weakening anything, because everything asserted about
        // this asset has already run by the time teardown does.
        s.teardown("take the script this scenario wrote back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(
                    com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource.INSTANCE);
            if (provider == null) {
                ctx.log("no writable script provider to clean");
                return;
            }
            List<com.lowdragmc.lowdraglib2.editor.resource.IResourcePath> doomed = new java.util.ArrayList<>();
            for (var entry : provider) {
                if (VARS_ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            ctx.log("removing " + doomed.size() + " leftover " + VARS_ASSET);
            doomed.forEach(provider::removeResource);
        });
    }

    /**
     * The speed row is still the one clicked, still focused, and reads {@code want}.
     *
     * <p>The identity is the load-bearing half: the Inspector rebuilds its groups when the document
     * changes, and a row rebuilt under the cursor takes the keyboard with it — after which every
     * remaining keystroke goes nowhere while the field left on screen still shows the one that did
     * land.
     */
    private static boolean speedRowReads(TestContext ctx, String want) {
        var row = numberRow(ctx, "speed");
        if (row == null || row != ctx.<Object>get(SPEED_ROW)) {
            ctx.log("the speed row was replaced mid-typing: " + row);
            return false;
        }
        String reads = row.textField.getRawText();
        ctx.log("speed field '" + reads + "', wanted '" + want + "', focused " + row.textField.isFocused());
        return reads.equals(want) && row.textField.isFocused();
    }

    private static final String UNFOLDED = "es.inspector.unfolded_groups";
    /** The two editors of the "second project open" group, so each step names the one it means. */
    private static final String FIRST_EDITOR = "es.inspector.first_editor";
    private static final String SECOND_EDITOR = "es.inspector.second_editor";

    /**
     * The script the subject is given, written to the library under one name — so the second call
     * saves it over, the way the script editor's save does, and the component notices by the tag's
     * identity. Exposed: {@code speed} 2, {@code weapon} (ESObject), {@code attack} (montage asset),
     * {@code brainScript} (ESComponent); private: {@code hidden}; and, saved over, an exposed
     * {@code extra} of 3.
     */
    private static String writeVarsScript(boolean withExtra) {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var local = com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL;
        exposed(model.createVariable("speed", float.class, 2f, local));
        model.createVariable("hidden", float.class, 1f, local);
        exposed(model.createVariable("weapon", ESObject.class, null, local));
        exposed(model.createVariable("attack", String.class, "", local)).setDataTypeHandle(
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.MONTAGE));
        exposed(model.createVariable("brainScript", ESComponent.class, null, local));
        if (withExtra) {
            exposed(model.createVariable("extra", float.class, 3f, local));
        }
        return com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset(
                com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource.INSTANCE, "UiTestVars",
                model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry()));
    }

    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase exposed(Object declaration) {
        var model = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase) declaration;
        model.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        return model;
    }

    /** The middle of an element, for a drag between two computed points. */
    private static float[] center(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        return new float[]{element.getPositionX() + element.getSizeWidth() / 2f,
                element.getPositionY() + element.getSizeHeight() / 2f};
    }

    /**
     * Two clicks at one aimed point, inside the double-click window.
     *
     * <p>{@code ScenarioBuilder#doubleClick} re-resolves the selector for each of its six steps, and
     * the row under test disappears halfway through — deciding an entry closes the library. Aiming
     * once and dispatching there is the same gesture without the lookup that cannot succeed.
     */
    private static void doubleClickPoint(ScenarioBuilder s, String label, String selector) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            var bounds = ctx.el(selector).bounds();
            at[0] = bounds.centerX();
            at[1] = bounds.centerY();
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :double-click", ctx -> EsUiTest.doubleClickAt(ctx, at[0], at[1]));
    }

    /**
     * How many configurator groups currently show their contents. {@code ConfiguratorGroup.setCollapse}
     * hides exactly this element, so the count is the fold state of the whole panel in one number.
     */
    private static int unfoldedGroups(TestContext ctx) {
        return ctx.query(".__configurator-group_container__").visible().count();
    }

    /** What the Inspector believes it is showing — the refresh handler re-inspects exactly this. */
    private static String selectedName(TestContext ctx) {
        var shown = EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
        return shown instanceof ESObjectInspector view ? view.object().name() : String.valueOf(shown);
    }

    /** The object's component order, as type ids — the thing a Move Up/Down actually changes. */
    private static List<String> order(TestContext ctx) {
        return subject(ctx).components().stream().map(ESComponent::type).toList();
    }

    private static final String OVERRIDE_BLUEPRINT = "override_blueprint";
    private static final String OVERRIDE_PATH = "override_path";
    private static final String OVERRIDE_PROBE = "override_probe";

    /**
     * The first enum type the blackboard offers, or null.
     *
     * <p>Found rather than named: the list is whatever the Event Graph carries, so hard-coding one
     * would make this test a statement about that type rather than about enums.
     */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle enumVariableType(
            com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint blueprint) {
        for (var handle : blueprint.eventGraph().graphModel.getVariableSupportTypes()) {
            if (handle.resolve() instanceof Class<?> clazz && clazz.isEnum()) {
                return handle;
            }
        }
        return null;
    }

    /** The Inspector's Blueprint Overrides group, or null when the blueprint exposes nothing. */
    @Nullable
    private static com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup overridesGroup(
            TestContext ctx) {
        List<com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup> groups =
                new java.util.ArrayList<>();
        collect(EsUiTest.editor(ctx).inspectorView,
                com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup.class, groups);
        for (var group : groups) {
            if ("blueprint overrides".equalsIgnoreCase(group.getLabel().getString())) {
                return group;
            }
        }
        return null;
    }

    /** The Inspector's group for the script component, or null. */
    private static com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup scriptGroup(TestContext ctx) {
        List<com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup> groups = new java.util.ArrayList<>();
        collect(EsUiTest.editor(ctx).inspectorView, com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup.class, groups);
        for (var group : groups) {
            if ("script".equalsIgnoreCase(group.getLabel().getString())) {
                return group;
            }
        }
        return null;
    }

    /**
     * The number row labelled {@code name} <b>inside the script group</b>, or null.
     *
     * <p>⚠️ Inside the group, not anywhere in the Inspector: the folded groups keep their rows in the
     * element tree, and a search over the whole pane found Character Movement's own "Speed" row —
     * hidden, at 1.0 — and typed into that.
     */
    private static com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator numberRow(TestContext ctx, String name) {
        var group = scriptGroup(ctx);
        if (group == null) {
            return null;
        }
        List<com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator> rows = new java.util.ArrayList<>();
        collect(group, com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator.class, rows);
        for (var row : rows) {
            // the row shows the name title-cased ("Speed"), so compare without case
            if (name.equalsIgnoreCase(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    /** Any configurator row labelled {@code name} inside the script group, or null. */
    private static com.lowdragmc.lowdraglib2.configurator.ui.Configurator labelledRow(TestContext ctx, String name) {
        var group = scriptGroup(ctx);
        if (group == null) {
            return null;
        }
        List<com.lowdragmc.lowdraglib2.configurator.ui.Configurator> rows = new java.util.ArrayList<>();
        collect(group, com.lowdragmc.lowdraglib2.configurator.ui.Configurator.class, rows);
        for (var row : rows) {
            if (row != group && name.equalsIgnoreCase(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    private static <T> void collect(com.lowdragmc.lowdraglib2.gui.ui.UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (var child : element.getChildren()) {
            collect(child, type, out);
        }
    }

    private static ESObject subject(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ESObject subject = root == null ? null : root.findByName("Subject");
        if (subject == null) {
            throw new IllegalStateException("the subject object is gone");
        }
        return subject;
    }

    @Nullable
    private static ESComponent find(TestContext ctx, String type) {
        for (ESComponent component : subject(ctx).components()) {
            if (component.type().equals(type)) {
                return component;
            }
        }
        return null;
    }

    private static ESComponent component(TestContext ctx, String type) {
        ESComponent found = find(ctx, type);
        if (found == null) {
            throw new IllegalStateException("no '" + type + "' on the subject");
        }
        return found;
    }
}
