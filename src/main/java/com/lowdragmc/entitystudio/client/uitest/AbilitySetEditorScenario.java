package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * <b>Binding abilities to inputs</b> — the {@code es_ability_set} editor (Unreal's
 * {@code UGameplayAbilitySet}).
 *
 * <p>The failure this is here for is the one {@code AttributeSetEditorScenario} was written after: a
 * list editor whose Add button makes a row that the next re-derive throws away. It also reads the
 * saved file back rather than the open document, so a Save that wrote the ability but not its input
 * is caught — the input is the whole point of the asset.
 */
@LDLRegisterClient(name = "es_ability_set", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AbilitySetEditorScenario implements UIScenario {

    private static final String SET_NAME = "ScenarioAbilitySet";
    private static final String FIRST = "demo:light_attack";
    /** Added through the <b>Add button</b>, not by touching the document. */
    private static final String ADDED = "demo:block";
    private static final int ADDED_INPUT = 11;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "abilities")
                .guiScale(2).scenarioTimeoutMs(180_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("open a set with one row in it", ctx -> {
            AbilitySetDocument set = AbilitySetDocument.of(AbilitySetDef.of("",
                    new AbilitySetDef.Entry(FIRST, 1)));
            EsUiTest.addAndOpen(ctx, AbilitySetResource.INSTANCE, SET_NAME, set);
        });
        s.settleMs(600).screenshot("10_set_open");

        s.check("the set editor opened", ctx -> view(ctx) != null);
        s.check("with the row it was written with", ctx -> {
            var rows = document(ctx).rows();
            ctx.log("rows: " + rows.size() + (rows.isEmpty() ? ""
                    : ", first = " + rows.getFirst().ability + " on " + rows.getFirst().inputId));
            return rows.size() == 1 && FIRST.equals(rows.getFirst().ability) && rows.getFirst().inputId == 1;
        });

        s.step("press Add", ctx -> click(ctx, "#es_ability_set_add"));
        s.settleMs(400);
        s.check("a row appeared, bound to no input until one is chosen", ctx -> {
            var rows = document(ctx).rows();
            ctx.log("rows after Add: " + rows.size());
            return rows.size() == 2 && rows.get(1).inputId == AbilitySpec.NO_INPUT;
        });
        // ⚠️ A second reading a moment later: a row made and then dropped by the next re-derive exists for one frame.
        s.settleMs(600);
        s.check("and it was still there a moment later", ctx -> document(ctx).rows().size() == 2);

        s.step("fill the new row in", ctx -> {
            var row = document(ctx).rows().get(1);
            row.ability = ADDED;
            row.inputId = ADDED_INPUT;
        });
        s.settleMs(300);
        s.screenshot("20_row_added");

        s.step("save it", ctx -> saveView(ctx));
        s.settleMs(600);

        s.check("the file on disk has both rows, each with its input", ctx -> {
            var instance = AbilitySetResource.INSTANCE.getResourceInstance();
            for (var entry : instance.listAllResourceEntries()) {
                if (entry.getResourceName().contains(SET_NAME)) {
                    var stored = instance.getResource(entry.path());
                    if (stored == null) {
                        return false;
                    }
                    var rows = stored.rows();
                    ctx.log("stored: " + rows.stream().map(r -> r.ability + "@" + r.inputId).toList());
                    return rows.size() == 2 && ADDED.equals(rows.get(1).ability) && rows.get(1).inputId == ADDED_INPUT;
                }
            }
            return false;
        });
        s.check("and the set is offered where a body is given one", ctx -> {
            var refs = AssetLookup.listRefs(AbilitySetResource.INSTANCE);
            ctx.log("sets in the library: " + refs);
            return refs.stream().anyMatch(e -> e.getKey().contains(SET_NAME));
        });
        s.check("and resolves, as the runtime sees it, to the rows it was saved with", ctx -> {
            for (var e : AssetLookup.listRefs(AbilitySetResource.INSTANCE)) {
                if (e.getKey().contains(SET_NAME)) {
                    // ⚠️ By the path the browser shows, which is what a picker stores
                    AbilitySetDef def = AssetPickers.find(ESAssetKinds.ABILITY_SET, e.getKey());
                    ctx.log("resolved: " + def);
                    return def != null && def.abilities().size() == 2
                            && def.abilities().get(1).inputId() == ADDED_INPUT;
                }
            }
            return false;
        });
        s.screenshot("30_saved");
    }

    private static AbilitySetDocument document(TestContext ctx) {
        return (AbilitySetDocument) view(ctx).working();
    }

    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> input) {
                return input;
            }
        }
        return null;
    }

    /** Mouse down then up at remembered coordinates — see {@code AttributeSetEditorScenario.click}. */
    private static void click(TestContext ctx, String selector) {
        var bounds = ctx.el(selector).bounds();
        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), 0);
        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), 0);
    }

    private static void saveView(TestContext ctx) {
        InputAssetEditorView<?> open = view(ctx);
        if (open == null) {
            throw new IllegalStateException("nothing open to save");
        }
        open.save();
    }
}
