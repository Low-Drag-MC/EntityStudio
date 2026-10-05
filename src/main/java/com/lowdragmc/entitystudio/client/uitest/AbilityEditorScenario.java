package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectRemovedTask;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Tab;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An ability is a document, and its editor is two panes</b> — doc 33 §13.8, and §14.4 for the
 * close.
 *
 * <p>What this pins is the thing no unit test can: that double-clicking an {@code es_ability} opens
 * a graph <b>and</b> a Details pane beside it, that the pane is the ability's class defaults rather
 * than some node's, that editing one dirties the document's single Save, and that saving writes
 * <b>both halves</b>.
 *
 * <p>⚠️ The last one is the assertion that matters. The class defaults and the graph travel in one
 * payload, and a save that wrote only the graph would leave an ability whose tags and costs silently
 * revert — which from outside looks exactly like a gate that does not work.
 */
@LDLRegisterClient(name = "es_ability_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AbilityEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioAbility";
    private static final String PATH = "es.ability.path";
    /** Where the tab's × was, remembered because pressing it removes the tab. */
    private static final String CLOSE_AT = "es.ability.close_at";
    /** What the Details pane is asked to hold, and what has to survive a save. */
    private static final String TAG = "ability.scenario";
    /** What the trigger row is given to answer to. */
    private static final String TRIGGER = "state.scenario.poked";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ability")
                .guiScale(2).scenarioTimeoutMs(180_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("write an ability and open it", ctx -> {
            CompoundTag payload = AbilityCodec.write(AbilityDef.of("", new AbilityDocument().toPayload()
                    .getCompound(AbilityCodec.GRAPH)));
            ctx.put(PATH, EsUiTest.addAndOpen(ctx, AbilityResource.INSTANCE, NAME, payload));
        });
        s.settleMs(400).screenshot("10_opened");

        s.check("the ability editor opened", ctx -> view(ctx) != null);
        // ⚠️ every ability's tab used to say "Ability", so two open at once could not be told apart
        s.check("its tab is named after the asset", ctx -> {
            String tab = EsUiTest.tabText(ctx, view(ctx));
            ctx.log("tab: '" + tab + "'");
            return tab.equals(NAME);
        });
        s.check("with its graph, holding the Activate entry it was created with", ctx -> {
            AbilityEditorView view = view(ctx);
            if (view == null) {
                return false;
            }
            int entries = view.document().graph()
                    .entriesOf(EsAbilityGraphNodes.OnActivate.class).size();
            ctx.log("Activate entries: " + entries);
            return entries == 1;
        });
        // ⚠️ A script member is an entry of the canvas's menu, not a node class: on LDLib2's plain canvas an ability
        // had every script node but none of the members — no Clear Timer beside Set Timer by Event
        s.check("its canvas's menu holds the script members, as a script's does", ctx -> {
            AbilityEditorView view = view(ctx);
            if (view == null || !(view.graphEditor().getCurrentView() instanceof ScriptGraphView canvas)) {
                ctx.log("the ability's canvas is not the script canvas");
                return false;
            }
            MemberFunction clearTimer = ScriptMembers.function(ScriptMembers.ref(ESTimers.class, "clearTimer"));
            TreeNode<ItemLibraryItem, Void> root = canvas.itemLibrary.nodeTree.getRoot();
            if (clearTimer == null || root == null) {
                return false;
            }
            String title = MemberDocs.title(clearTimer).getString();
            for (ITreeNode<ItemLibraryItem, Void> node : root.flatten()) {
                if (node.getKey() != null && title.equals(node.getKey().getDisplayName().getString())) {
                    return true;
                }
            }
            ctx.log("no '" + title + "' in the menu");
            return false;
        });
        // ⚠️ The pane, not just the document: the whole point of this round is that the class
        // defaults have somewhere to be edited, and a document nobody inspects has not got one.
        s.check("and a Details pane inspecting the ability itself", ctx -> {
            AbilityEditorView view = view(ctx);
            Inspector inspector = inspectorOf(view);
            Object inspected = inspector == null ? null : inspector.getInspectedConfigurable();
            ctx.log("details pane is inspecting " + (inspected == null ? "nothing"
                    : inspected.getClass().getSimpleName()));
            return inspected == view.document();
        });
        // ⚠️ The GROUPS, not the leaf rows. A group builds its rows when it is expanded, so counting
        // leaves on a freshly opened pane measures LDLib2's laziness rather than our document — but
        // the four groups themselves are what buildConfigurator produced, and an empty pane has none.
        s.check("the Details pane drew the ability's groups", ctx -> {
            Inspector inspector = inspectorOf(view(ctx));
            int groups = inspector == null ? 0 : groups(inspector);
            ctx.log("groups under the details pane: " + groups);
            // Tags, Activation, Other Abilities, Costs and Cooldown
            return groups >= 4;
        });

        // ---- ⚠️⚠️⚠️ the Add button on a tag row actually adds a row ----
        // This is the bug a person found by clicking: Add appended a blank row, the group re-derived
        // its rows from the container's TEXT on the next screen tick, a blank is not a tag so it was
        // not in that text, and the row was deleted as overflow. One frame, no message, and every
        // tag field in the project was unusable. The settle below is the whole assertion: a row that
        // is still there several frames later is a row that survived the re-derivation.
        s.check("nothing is dirty yet", ctx -> {
            AbilityEditorView view = view(ctx);
            return view != null && !view.graphEditor().isDirty();
        });
        s.check("the tag row starts empty, with an Add button on it", ctx -> {
            var tags = tagRow(ctx);
            return tags != null && tags.rowCount() == 0 && tags.addButton != null;
        });
        s.step("add a row, the way the + button does", ctx -> tagRow(ctx).addRow());
        // ⚠️⚠️ The settle IS the assertion. The row appeared on click before this fix too — and was
        // deleted by the very next screenTick, because the group re-derived its rows from the
        // container's text and a blank is not a tag. Several frames later is what "it stayed" means.
        s.settleMs(500);
        s.check("the blank row survived the frames after it", ctx -> {
            int rows = rowsIn(tagRow(ctx));
            ctx.log("rows in the asset-tags list: " + rows);
            return rows == 1;
        });
        s.step("type a tag into it", ctx -> tagRow(ctx).setRows(java.util.List.of(TAG)));
        s.settleMs(300);
        s.check("which reached the document", ctx -> {
            var document = view(ctx).document();
            ctx.log("asset tags now: " + document.toSettings().assetTags());
            return document.toSettings().assetTags().hasTag(
                    com.lowdragmc.entitystudio.core.tags.GameplayTag.of(TAG));
        });

        // ---- Unreal's bReplicateInputDirectly, with the other network settings ----
        s.step("turn on Replicate Input Directly", ctx -> {
            var row = booleanRow(ctx, "es.ability.replicate_input_directly");
            ctx.require("the row is there, and off to start with", row != null && !row.toggle.isOn());
            row.toggle.setOn(true, true);
        });
        s.settleMs(200);
        s.check("which reached the document", ctx ->
                view(ctx).document().toSettings().net().replicateInputDirectly());

        // ---- Unreal's InstancingPolicy, the Advanced group's first row (doc 33 §35.1) ----
        s.step("make it instanced per actor", ctx -> {
            @SuppressWarnings("unchecked")
            SelectorConfigurator<InstancingPolicy> row = (SelectorConfigurator<InstancingPolicy>)
                    selectorRow(ctx, "es.ability.instancing_policy");
            ctx.require("the row is there, at Unreal's default to start with", row != null
                    && row.selector.getValue() == InstancingPolicy.INSTANCED_PER_EXECUTION);
            // opened first, as an author would: the Advanced group starts collapsed
            for (var element = (com.lowdragmc.lowdraglib2.gui.ui.UIElement) row; element != null;
                 element = element.getParent()) {
                if (element instanceof com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group) {
                    group.setCollapse(false);
                }
            }
            row.selector.setSelected(InstancingPolicy.INSTANCED_PER_ACTOR);
        });
        s.settleMs(200);
        s.check("which reached the document", ctx ->
                view(ctx).document().toSettings().net().instancingPolicy() == InstancingPolicy.INSTANCED_PER_ACTOR);

        // ---- ⚠️⚠️ Unreal's Ability Triggers: what starts it without anybody naming it ----
        // They were carried through the document with no row to show them, so the one link that says which
        // event starts which ability could not be seen in the editor at all: an author reading a
        // Send Gameplay Event could not find what answered it
        s.check("the Details pane has a Triggers list, empty for a new ability", ctx -> {
            var list = triggerList(ctx);
            return list != null && triggerRows(list) == 0;
        });
        s.click("#es_ability_trigger_add");
        s.settleMs(300);
        s.check("+ adds a row, and it stays", ctx -> triggerRows(triggerList(ctx)) == 1);
        // the tag through the picker's popup: nobody declared it, so it is offered as typed
        EsUiTest.clickPoint(s, "open the trigger's tag picker", ctx -> {
            GameplayTagConfigurator picker = first(triggerList(ctx), GameplayTagConfigurator.class);
            ctx.require("the row has a tag picker", picker != null);
            return EsUiTest.clickPointInside(ctx, "the picker's field",
                    EsUiTest.descendantsWithIdPrefix(picker, "es_tag_field").getFirst(), picker);
        });
        s.settleMs(300).awaitElement("#es_tag_picker_search")
                .typeInto("#es_tag_picker_search", TRIGGER)
                .settleMs(300);
        EsUiTest.doubleClick(s, "choose the typed tag", EsUiTest.at("#es_tag_found_" + TRIGGER.replace('.', '_')));
        s.settleMs(300);
        s.step("say it is one the body gains", ctx -> {
            var list = triggerList(ctx);
            @SuppressWarnings("unchecked")
            SelectorConfigurator<AbilityTrigger.Source> source = first(list, SelectorConfigurator.class);
            ctx.require("and a source", source != null);
            source.selector.setSelected(AbilityTrigger.Source.OWNED_TAG_ADDED);
        });
        s.settleMs(300);
        s.check("which reached the document as one trigger", ctx -> {
            var triggers = view(ctx).document().toSettings().triggers();
            ctx.log("triggers now: " + triggers);
            return triggers.equals(java.util.List.of(new AbilityTrigger(
                    com.lowdragmc.entitystudio.core.tags.GameplayTag.of(TRIGGER), AbilityTrigger.Source.OWNED_TAG_ADDED)));
        });

        // ---- Unreal's Source / Target Required / Blocked Tags: what an event's two sides must carry ----
        s.check("the Triggers group has the four source and target tag rows", ctx -> {
            for (String key : SIDE_ROWS) {
                if (tagRowNamed(ctx, key) == null) {
                    ctx.log("no row " + key);
                    return false;
                }
            }
            return true;
        });
        s.step("say the instigator must carry one tag and the target must not carry another", ctx -> {
            tagRowNamed(ctx, "es.ability.source_required_tags").setRows(List.of(SOURCE_REQUIRED));
            tagRowNamed(ctx, "es.ability.target_blocked_tags").setRows(List.of(TARGET_BLOCKED));
        });
        s.settleMs(300);
        s.check("which reached the document, each on its own side", ctx -> {
            var settings = view(ctx).document().toSettings();
            ctx.log("source " + settings.sourceRequirements() + ", target " + settings.targetRequirements());
            return sidesAsWritten(settings);
        });

        // ---- ⚠️⚠️ Additional Costs: a row + adds stays, and what is put in it reaches the document ----
        // Neither did: nothing wrote the list back, and it re-reads its source every frame
        s.step("bring the additional costs on screen", ctx -> {
            var list = listWithAdd(ctx, "es_ability_additional_cost_add");
            ctx.require("the additional costs list is there", list != null);
            EsUiTest.scrollToShow(list.addButton);
        }).settleMs(300);
        s.click("#es_ability_additional_cost_add").settleMs(500);
        s.check("+ adds an additional cost, and it stays", ctx -> {
            var extras = view(ctx).document().toSettings().additionalCosts();
            ctx.log("additional costs: " + extras);
            return extras.size() == 1;
        });
        // ⚠️ a paste is taken only when it is one of this kind's: a tag's text is not an effect
        s.step("copy something that is not an effect", ctx ->
                com.lowdragmc.lowdraglib2.editor.ClipboardManager.INSTANCE.copy(() -> "state.scenario.not_an_effect"));
        rightClickTheExtraCost(s, "right-click the new row");
        s.settleMs(200);
        EsUiTest.clickMenuLeaf(s, "paste it", "Paste");
        s.settleMs(300).check("it was not taken", ctx -> {
            var extras = view(ctx).document().toSettings().additionalCosts();
            ctx.log("additional costs: " + extras);
            return extras.equals(List.of(""));
        });
        s.step("copy an effect of the library's", ctx -> {
            var entries = com.lowdragmc.entitystudio.gui.editor.resource.EffectResource.INSTANCE.getResourceInstance()
                    .listAllResourceEntries();
            ctx.require("the library has an effect", !entries.isEmpty());
            String ref = entries.getFirst().path().getPathWithType();
            ctx.put(EXTRA_COST, ref);
            com.lowdragmc.lowdraglib2.editor.ClipboardManager.INSTANCE.copy(() -> ref);
        });
        rightClickTheExtraCost(s, "right-click the row again");
        s.settleMs(200);
        EsUiTest.clickMenuLeaf(s, "paste that", "Paste");
        s.settleMs(300).check("which reached the document", ctx -> {
            var extras = view(ctx).document().toSettings().additionalCosts();
            ctx.log("additional costs: " + extras);
            return extras.equals(List.of(ctx.<String>get(EXTRA_COST)));
        });

        // ---- ⚠️ the field is the value; the tooltip explains it ----
        // The picker once put the tag's comment in the FIELD — "state.stunned  — cannot act" — which
        // is not a tag. The comment is the tooltip's and the picker's description's.
        s.check("the tag field holds the tag, and its tooltip explains it", ctx -> {
            var picker = tagPicker(ctx);
            if (picker == null) {
                return false;
            }
            String field = picker.fieldText();
            String described = GameplayTagConfigurator.describe(TAG).getString();
            ctx.log("field: '" + field + "', tooltip: '" + described + "'");
            return field.equals(TAG) && described.startsWith(TAG) && !described.equals(TAG);
        });

        // ---- ⚠️ and editing the defaults dirties the document's one Save ----
        // The row's own setter goes through AbilityDocument.changed(...), which is what lights the
        // graph editor's Save — an edit on the right that left the Save dark would be an edit lost
        // on close.
        s.check("which dirties the document's Save", ctx -> {
            AbilityEditorView view = view(ctx);
            return view != null && view.graphEditor().isDirty();
        });
        s.check("and marks the tab", ctx -> {
            String tab = EsUiTest.tabText(ctx, view(ctx));
            ctx.log("tab: '" + tab + "'");
            return tab.equals(NAME + " *");
        });

        placeATask(s);

        // ⚠️ The real button, clicked — not serializeGraph() called by hand. What is under test is
        // that the document's ONE Save writes both halves, and calling the method would prove only
        // that the method works.
        s.step("id the Save button", ctx -> view(ctx).graphEditor().saveButton.setId("es_ability_save"))
                .click("#es_ability_save")
                .settleMs(400);
        s.check("the Save button wrote it back", ctx -> !view(ctx).graphEditor().isDirty());
        s.screenshot("20_saved");

        // ⚠️⚠️ Read back off the LIBRARY, not off the open document: what is being asserted is that
        // the save wrote both halves into the asset, and the document in front of us would answer
        // yes whether or not anything reached the file.
        s.check("and the asset on disk has both halves", ctx -> {
            IResourcePath path = ctx.get(PATH) instanceof IResourcePath found ? found : null;
            CompoundTag stored = path == null ? null
                    : AbilityResource.INSTANCE.getResourceInstance().getResource(path);
            if (stored == null) {
                ctx.log("nothing at the asset's path");
                return false;
            }
            AbilityDef def = AbilityCodec.read("", stored);
            ctx.log("graph nodes: " + (def.hasGraph() ? def.graph().size() : 0)
                    + ", asset tags: " + def.settings().assetTags() + ", triggers: " + def.settings().triggers());
            // ⚠️ the task node's outputs are written down with it, so one whose member goes missing keeps its wires
            String graph = def.hasGraph() ? def.graph().toString() : "";
            ctx.log("saved graph holds the task: " + graph.contains(WAIT_REMOVED)
                    + ", its delegates' outputs: " + graph.contains("flow\tonRemoved"));
            return def.hasGraph() && graph.contains(WAIT_REMOVED) && graph.contains("flow\tonRemoved")
                    && graph.contains("flow\tinvalidHandle")
                    && def.settings().assetTags().hasTag(
                            com.lowdragmc.entitystudio.core.tags.GameplayTag.of(TAG))
                    && def.settings().triggers().size() == 1
                    && def.settings().triggers().getFirst().source() == AbilityTrigger.Source.OWNED_TAG_ADDED
                    && def.settings().net().instancingPolicy() == InstancingPolicy.INSTANCED_PER_ACTOR
                    && sidesAsWritten(def.settings());
        });

        // ---- ⚠️⚠️ closing a clean ability asks nothing ----
        // View.onClose() — the base — prompts UNCONDITIONALLY, with no idea whether anything was
        // edited, so an ability opened and closed again asked "are you sure" for nothing. Every other
        // document editor overrides it; this one did not. Nothing above would have noticed.
        s.check("no dialog is up before we close", ctx -> dialogs(ctx) == 0);
        clickTheX(s);
        s.settleMs(400);
        s.check("a clean ability just closes", ctx -> {
            ctx.log("dialogs: " + dialogs(ctx) + ", editor still open: " + (view(ctx) != null));
            return dialogs(ctx) == 0 && view(ctx) == null;
        });
        s.screenshot("30_closed_clean");

        // ⚠️ And the prompt is still there when it is worth having — the fix is a condition, not a
        // deletion, and a scenario that only checked the clean case would pass on a deleted prompt.
        s.step("open it again", ctx -> EsUiTest.openByRef(ctx, AbilityResource.INSTANCE, NAME))
                .settleMs(400);
        s.check("and what starts it is there to read", ctx -> {
            var list = triggerList(ctx);
            GameplayTagConfigurator picker = list == null ? null : first(list, GameplayTagConfigurator.class);
            ctx.log("trigger rows: " + triggerRows(list) + ", first answers to: "
                    + (picker == null ? null : picker.getValue()));
            return triggerRows(list) == 1 && picker != null && TRIGGER.equals(picker.getValue());
        });
        s.check("and so are the tags each side must carry", ctx -> {
            int sourceRequired = rowsIn(tagRowNamed(ctx, "es.ability.source_required_tags"));
            int targetBlocked = rowsIn(tagRowNamed(ctx, "es.ability.target_blocked_tags"));
            ctx.log("source required rows: " + sourceRequired + ", target blocked rows: " + targetBlocked);
            return sourceRequired == 1 && targetBlocked == 1;
        });
        s.step("edit a tag", ctx -> tagRow(ctx).addRow());
        s.settleMs(300);
        s.check("which dirties it", ctx -> view(ctx) != null && view(ctx).graphEditor().isDirty());
        clickTheX(s);
        s.settleMs(400);
        s.check("a dirty ability asks whether to save first", ctx -> {
            ctx.log("dialogs: " + dialogs(ctx) + ", editor still open: " + (view(ctx) != null));
            return dialogs(ctx) == 1 && view(ctx) != null;
        });
        s.screenshot("40_asked_when_dirty");
    }

    /**
     * <b>A task is placed from the canvas's menu as a task node</b> (doc 33 §26) — Unreal's latent ability call, with
     * {@code Then}, an output per delegate and the payload's properties, and no pin for the ability it runs in.
     *
     * <p>⚠️ Through the menu a person opens, not {@code GraphAuthoring.addFunction}: the menu's entry builds the node
     * on a path of its own ({@code MemberLibrary} → {@code MemberNodes.create}), and a task placed there as a plain
     * call would have a single {@code next} and nothing to wait with.
     */
    private static void placeATask(ScenarioBuilder s) {
        EsUiTest.rightClickPoint(s, "right-click the empty canvas", ctx -> ScriptMembersScenario.toArray(
                ScriptMembersScenario.emptyCanvasPoint(ctx, canvas(ctx))));
        EsUiTest.clickMenuLeaf(s, "Add Node", "Add Node");
        s.waitUntil("the node menu is open", ctx -> canvas(ctx).itemLibrary.getParent() != null)
                .type("gameplay effect removed")
                .waitUntil("typing finds Wait For Gameplay Effect Removed", ctx ->
                        ScriptMembersScenario.row(canvas(ctx).itemLibrary.searchTree, waitRemovedTitle()) != null);
        EsUiTest.doubleClick(s, "place it", ctx -> ScriptMembersScenario.centre(
                ScriptMembersScenario.row(canvas(ctx).itemLibrary.searchTree, waitRemovedTitle())));
        s.waitUntil("the menu closed and the node is in the graph", ctx ->
                        canvas(ctx).itemLibrary.getParent() == null && placedTask(ctx) != null)
                .check("placed as a task node, going on by Then and by each of its delegates", ctx -> {
                    List<String> outputs = new ArrayList<>();
                    placedTask(ctx).getOutputsByDisplayOrder().forEach(port -> outputs.add(port.getPortId()));
                    ctx.log("outputs " + outputs);
                    return outputs.containsAll(List.of(MemberNodes.NEXT, "onRemoved", "invalidHandle",
                            MemberNodes.RESULT, "prematureRemoval", "stackCount"));
                })
                .check("taking the handle, and no pin for the ability it waits in", ctx -> {
                    List<String> inputs = new ArrayList<>();
                    placedTask(ctx).getInputsByDisplayOrder().forEach(port -> inputs.add(port.getPortId()));
                    ctx.log("inputs " + inputs);
                    return inputs.contains("handle") && !inputs.contains("owningAbility");
                });
        s.screenshot("15_task_placed");
    }

    private static final String WAIT_REMOVED = "waitForGameplayEffectRemoved";

    private static String waitRemovedTitle() {
        return MemberDocs.title(ScriptMembers.function(
                ScriptMembers.ref(WaitGameplayEffectRemovedTask.class, WAIT_REMOVED))).getString();
    }

    private static ScriptGraphView canvas(TestContext ctx) {
        return (ScriptGraphView) view(ctx).graphEditor().getCurrentView();
    }

    @Nullable
    private static NodeModel placedTask(TestContext ctx) {
        for (var node : canvas(ctx).getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.CallTask task
                    && task.memberRef().endsWith("#" + WAIT_REMOVED) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    private static int dialogs(TestContext ctx) {
        return ctx.query().type(Dialog.class).count();
    }

    /**
     * Presses the × on the ability's tab, as a person does.
     *
     * <p>⚠️⚠️ Not {@code s.click("#id")}. LDLib2's {@code Button} fires on <b>MOUSE_DOWN</b>, so the
     * view is already gone by the time that helper's third step re-resolves the selector to release
     * on it — the scenario died with "no element matched" on a close that had worked. The release is
     * sent at the remembered point instead, so the pointer does not stay logically held.
     */
    private static void clickTheX(ScenarioBuilder s) {
        s.step("hover the tab's close button", ctx -> {
            Button close = closeButton(ctx, view(ctx));
            ctx.require("the tab has a close button", close != null);
            float[] at = {close.getPositionX() + close.getSizeWidth() / 2f,
                    close.getPositionY() + close.getSizeHeight() / 2f};
            ctx.put(CLOSE_AT, at);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.settleMs(120);
        s.step("press it", ctx -> {
            float[] at = (float[]) ctx.get(CLOSE_AT);
            ctx.input().mouseDown(at[0], at[1], 0);
        });
        s.step("let go", ctx -> {
            float[] at = (float[]) ctx.get(CLOSE_AT);
            ctx.input().mouseUp(at[0], at[1], 0);
        });
    }

    /**
     * The × on the view's own tab.
     *
     * <p>⚠️ The real button, not {@code onClose()} called by hand — what is under test is a close
     * gesture, and a test that invoked the handler would pass even if the tab were not wired to it.
     */
    @Nullable
    private static Button closeButton(TestContext ctx, @Nullable AbilityEditorView view) {
        if (view == null) {
            return null;
        }
        for (ViewContainer container : containers(EsUiTest.editor(ctx).rootWindow)) {
            Tab tab = container.tabView.getTabContents().inverse().get(view);
            if (tab != null) {
                return firstButton(tab);
            }
        }
        return null;
    }

    private static java.util.List<ViewContainer> containers(
            com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        java.util.List<ViewContainer> found = new java.util.ArrayList<>();
        if (element instanceof ViewContainer container) {
            found.add(container);
        }
        for (var child : element.getChildren()) {
            found.addAll(containers(child));
        }
        return found;
    }

    @Nullable
    private static Button firstButton(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        if (element instanceof Button button) {
            return button;
        }
        for (var child : element.getChildren()) {
            Button found = firstButton(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static AbilityEditorView view(TestContext ctx) {
        var editor = EsUiTest.editor(ctx);
        if (editor == null) {
            return null;
        }
        for (var view : editor.rootWindow.getAllViews()) {
            if (view instanceof AbilityEditorView ability) {
                return ability;
            }
        }
        return null;
    }

    @Nullable
    private static Inspector inspectorOf(@Nullable AbilityEditorView view) {
        return view == null ? null : view.inspector();
    }

    /** The Details pane's check box whose label is {@code labelKey}'s text. */
    @Nullable
    private static com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator booleanRow(TestContext ctx,
                                                                                         String labelKey) {
        Inspector inspector = inspectorOf(view(ctx));
        if (inspector == null) {
            return null;
        }
        String wanted = net.minecraft.network.chat.Component.translatable(labelKey).getString();
        java.util.List<com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator> rows = new java.util.ArrayList<>();
        collectRows(inspector, rows);
        for (var row : rows) {
            if (row.label.getText().getString().equals(wanted)) {
                return row;
            }
        }
        return null;
    }

    /** The Details pane's selector row labelled {@code labelKey}, or null. */
    @org.jetbrains.annotations.Nullable
    private static SelectorConfigurator<?> selectorRow(TestContext ctx, String labelKey) {
        Inspector inspector = inspectorOf(view(ctx));
        if (inspector == null) {
            return null;
        }
        String wanted = net.minecraft.network.chat.Component.translatable(labelKey).getString();
        java.util.List<SelectorConfigurator<?>> rows = new java.util.ArrayList<>();
        collectSelectors(inspector, rows);
        for (var row : rows) {
            if (row.label.getText().getString().equals(wanted)) {
                return row;
            }
        }
        return null;
    }

    private static void collectSelectors(com.lowdragmc.lowdraglib2.gui.ui.UIElement element,
                                         java.util.List<SelectorConfigurator<?>> into) {
        if (element instanceof SelectorConfigurator<?> row) {
            into.add(row);
        }
        for (var child : element.getChildren()) {
            collectSelectors(child, into);
        }
    }

    private static void collectRows(com.lowdragmc.lowdraglib2.gui.ui.UIElement element,
                                    java.util.List<com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator> into) {
        if (element instanceof com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator row) {
            into.add(row);
        }
        for (var child : element.getChildren()) {
            collectRows(child, into);
        }
    }

    /**
     * The first tag-container row in the Details pane — the ability's Asset Tags.
     *
     * <p>⚠️ The first, by build order, which is what {@code AbilityDocument.buildConfigurator} puts
     * at the top of the Tags group. A scenario that asserted on "some tag row" would pass while the
     * one an author reaches for first was broken.
     */
    @Nullable
    private static GameplayTagContainerConfigurator tagRow(TestContext ctx) {
        Inspector inspector = inspectorOf(view(ctx));
        return inspector == null ? null : firstTagRow(inspector);
    }

    @Nullable
    private static GameplayTagContainerConfigurator firstTagRow(
            com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        if (element instanceof GameplayTagContainerConfigurator row) {
            return row;
        }
        for (var child : element.getChildren()) {
            var found = firstTagRow(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The effect reference pasted into the additional cost row. */
    private static final String EXTRA_COST = "es.ability.extra_cost";

    private static void rightClickTheExtraCost(ScenarioBuilder s, String label) {
        EsUiTest.rightClickPoint(s, label, ctx -> {
            var list = listWithAdd(ctx, "es_ability_additional_cost_add");
            ctx.require("the additional costs list is there", list != null);
            var picker = first(list, com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator.class);
            ctx.require("with a reference row in it", picker != null);
            return EsUiTest.clickPointInside(ctx, "the row's box",
                    EsUiTest.descendantsWithIdPrefix(picker, "es_asset_pick").getFirst(), inspectorOf(view(ctx)));
        });
    }

    /** The list whose + carries {@code addId}. */
    @Nullable
    private static ArrayConfiguratorGroup<?> listWithAdd(TestContext ctx, String addId) {
        Inspector inspector = inspectorOf(view(ctx));
        java.util.List<ArrayConfiguratorGroup> lists = new java.util.ArrayList<>();
        if (inspector != null) {
            collect(inspector, ArrayConfiguratorGroup.class, lists);
        }
        for (ArrayConfiguratorGroup<?> list : lists) {
            if (addId.equals(list.addButton.getId())) {
                return list;
            }
        }
        return null;
    }

    private static final List<String> SIDE_ROWS = List.of("es.ability.source_required_tags",
            "es.ability.source_blocked_tags", "es.ability.target_required_tags", "es.ability.target_blocked_tags");
    private static final String SOURCE_REQUIRED = "team.scenario.red";
    private static final String TARGET_BLOCKED = "state.scenario.guarding";

    /** The source and target tags as the scenario typed them, and nothing on the other two rows. */
    private static boolean sidesAsWritten(com.lowdragmc.entitystudio.core.ability.AbilitySettings settings) {
        return settings.sourceRequirements().require().hasTag(
                        com.lowdragmc.entitystudio.core.tags.GameplayTag.of(SOURCE_REQUIRED))
                && settings.sourceRequirements().ignore().isEmpty()
                && settings.targetRequirements().ignore().hasTag(
                        com.lowdragmc.entitystudio.core.tags.GameplayTag.of(TARGET_BLOCKED))
                && settings.targetRequirements().require().isEmpty();
    }

    /** The Details pane's tag row whose label is {@code labelKey}'s text. */
    @Nullable
    private static GameplayTagContainerConfigurator tagRowNamed(TestContext ctx, String labelKey) {
        Inspector inspector = inspectorOf(view(ctx));
        if (inspector == null) {
            return null;
        }
        String wanted = net.minecraft.network.chat.Component.translatable(labelKey).getString();
        List<GameplayTagContainerConfigurator> rows = new ArrayList<>();
        collect(inspector, GameplayTagContainerConfigurator.class, rows);
        for (var row : rows) {
            if (row.label.getText().getString().equals(wanted)) {
                return row;
            }
        }
        return null;
    }

    /** The picker on the first tag row — the widget an author types a tag into. */
    @Nullable
    private static GameplayTagConfigurator tagPicker(TestContext ctx) {
        var row = tagRow(ctx);
        return row == null ? null : firstPicker(row);
    }

    @Nullable
    private static GameplayTagConfigurator firstPicker(
            com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        if (element instanceof GameplayTagConfigurator picker) {
            return picker;
        }
        for (var child : element.getChildren()) {
            var found = firstPicker(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The Triggers list — the list whose + is {@code es_ability_trigger_add}. */
    @Nullable
    private static ArrayConfiguratorGroup<?> triggerList(TestContext ctx) {
        Inspector inspector = inspectorOf(view(ctx));
        java.util.List<ArrayConfiguratorGroup> lists = new java.util.ArrayList<>();
        if (inspector != null) {
            collect(inspector, ArrayConfiguratorGroup.class, lists);
        }
        for (ArrayConfiguratorGroup<?> list : lists) {
            if ("es_ability_trigger_add".equals(list.addButton.getId())) {
                return list;
            }
        }
        return null;
    }

    /** How many rows a list is showing right now; -1 for no list. */
    private static int triggerRows(@Nullable ArrayConfiguratorGroup<?> list) {
        if (list == null) {
            return -1;
        }
        java.util.List<ArrayConfiguratorGroup.ItemConfigurator> rows = new java.util.ArrayList<>();
        collect(list, ArrayConfiguratorGroup.ItemConfigurator.class, rows);
        return rows.size();
    }

    @Nullable
    private static <T> T first(com.lowdragmc.lowdraglib2.gui.ui.UIElement element, Class<T> type) {
        java.util.List<T> found = new java.util.ArrayList<>();
        collect(element, type, found);
        return found.isEmpty() ? null : found.getFirst();
    }

    private static <T> void collect(com.lowdragmc.lowdraglib2.gui.ui.UIElement element, Class<T> type,
                                    java.util.List<T> into) {
        if (type.isInstance(element)) {
            into.add(type.cast(element));
        }
        for (var child : element.getChildren()) {
            collect(child, type, into);
        }
    }

    /** How many tag rows the group is showing right now. */
    private static int rowsIn(@Nullable GameplayTagContainerConfigurator group) {
        return group == null ? -1 : group.rowCount();
    }

    /** How many configurator groups the pane built, at any depth — groups nest. */
    private static int groups(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        int found = element instanceof com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup ? 1 : 0;
        for (var child : element.getChildren()) {
            found += groups(child);
        }
        return found;
    }
}
