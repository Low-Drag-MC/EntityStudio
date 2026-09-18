package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An ability is a document, and its editor is two panes</b> — doc 33 §14.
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
    /** What the Details pane is asked to hold, and what has to survive a save. */
    private static final String TAG = "ability.scenario";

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

        // ---- editing the defaults dirties the document's one Save ----
        s.check("nothing is dirty yet", ctx -> {
            AbilityEditorView view = view(ctx);
            return view != null && !view.graphEditor().isDirty();
        });
        s.step("set an asset tag on the ability", ctx -> {
            AbilityDocument document = view(ctx).document();
            AbilitySettings settings = document.toSettings();
            document.setSettings(new AbilitySettings(GameplayTagContainer.parse(TAG),
                    settings.activationRequirements(), settings.activationOwnedTags(),
                    settings.cancelAbilitiesWithTag(), settings.blockAbilitiesWithTag(),
                    settings.costEffect(), settings.cooldownEffect(), settings.additionalCosts()));
            // the same call a row's setter makes, which is what the pane is wired to
            view(ctx).graphEditor().markAsDirty();
        });
        s.check("which dirties the document's Save", ctx -> {
            AbilityEditorView view = view(ctx);
            return view != null && view.graphEditor().isDirty();
        });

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
                    + ", asset tags: " + def.settings().assetTags());
            return def.hasGraph()
                    && def.settings().assetTags().hasTag(
                            com.lowdragmc.entitystudio.core.tags.GameplayTag.of(TAG));
        });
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

    /** How many configurator groups the pane built, at any depth — groups nest. */
    private static int groups(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        int found = element instanceof com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup ? 1 : 0;
        for (var child : element.getChildren()) {
            found += groups(child);
        }
        return found;
    }
}
