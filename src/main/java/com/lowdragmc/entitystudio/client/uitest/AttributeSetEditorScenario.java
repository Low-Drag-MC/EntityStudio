package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.attributes.AuthoredAttributes;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import java.util.List;

/**
 * <b>Declaring a game's own attributes</b> — the {@code es_attribute_set} editor (doc 33 §4.2).
 *
 * <h2>⚠️⚠️⚠️ Why this file exists</h2>
 *
 * <p>This resource type had <b>zero editor coverage</b> from the day it was written. Its rows were
 * built, its codec was round-tripped by a unit test, and the one thing nobody ever did was open one
 * and add a row — which is precisely the shape of the bug that made every tag field's Add button
 * silently do nothing for a whole milestone ({@code ArrayConfiguratorGroup} re-derives its rows, and
 * a row the source cannot represent does not survive the frame).
 *
 * <p>⚠️ It also pins the <b>deviation from Unreal</b> this asset <i>is</i>. In Unreal an attribute
 * is a C++ member of a {@code UAttributeSet} subclass, and adding one to a shipped game is a code
 * change — the loudest complaint about that layer. Ours can be declared in a file, and the proof
 * that the deviation is real is not the file existing but the attribute <b>turning up everywhere an
 * attribute is chosen</b>: in an effect's modifier, and on the field that grants whole sets.
 */
@LDLRegisterClient(name = "es_attribute_set", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AttributeSetEditorScenario implements UIScenario {

    private static final String SET_NAME = "ScenarioSet";
    private static final String FIRST = "demo:focus";
    /** Added through the <b>Add button</b>, not by touching the document. */
    private static final String ADDED = "demo:resolve";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "attributes")
                .guiScale(2).scenarioTimeoutMs(180_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("open a set with one attribute in it", ctx -> {
            AttributeSetDocument set = new AttributeSetDocument();
            AttributeSetDocument.Row row = new AttributeSetDocument.Row();
            row.id = FIRST;
            row.base = 30f;
            row.min = "0";
            row.max = "100";
            set.rows().add(row);
            EsUiTest.addAndOpen(ctx, AttributeSetResource.INSTANCE, SET_NAME, set);
        });
        s.settleMs(600).screenshot("10_set_open");

        s.check("the set editor opened", ctx -> view(ctx) != null);
        s.check("with the attribute it was written with", ctx -> {
            var rows = document(ctx).rows();
            ctx.log("rows: " + rows.size() + (rows.isEmpty() ? "" : ", first = " + rows.getFirst().id));
            return rows.size() == 1 && FIRST.equals(rows.getFirst().id);
        });

        // ---- ⚠️ the Add button, which is the whole reason this scenario exists ----
        s.step("press Add", ctx -> click(ctx, "#es_attribute_add"));
        s.settleMs(400);
        s.check("a row appeared", ctx -> {
            int rows = document(ctx).rows().size();
            ctx.log("rows after Add: " + rows);
            return rows == 2;
        });
        // ⚠️⚠️ A second reading a moment later, deliberately. The failure this guards is a row that
        // is created and then removed by the next re-derive — it exists for one frame, and an
        // assertion taken immediately after the click cannot tell that apart from a row that stayed.
        s.settleMs(600);
        s.check("and it was still there a moment later", ctx -> document(ctx).rows().size() == 2);

        s.step("name the new attribute", ctx -> document(ctx).rows().get(1).id = ADDED);
        s.settleMs(300);
        s.screenshot("20_row_added");

        s.step("save it", ctx -> saveView(ctx));
        s.settleMs(600);

        // ---- ⚠️⚠️⚠️ the deviation, proved where it has to be true ----
        s.check("the authored attribute is offered wherever an attribute is chosen", ctx -> {
            List<String> ids = AuthoredAttributes.allIds();
            ctx.log("attributes on offer: " + ids);
            return ids.contains(ADDED) && ids.contains(FIRST)
                    // and the built-ins are still there — an asset adds, it does not replace
                    && ids.contains(AttributeSets.HEALTH);
        });
        s.check("and the SET itself is offered where a body is granted one", ctx -> {
            var refs = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                    AttributeSetResource.INSTANCE);
            ctx.log("sets in the library: " + refs);
            return refs.stream().anyMatch(e -> e.getKey().contains(SET_NAME))
                    && refs.stream().anyMatch(e -> e.getKey().contains(AttributeSets.VITALS));
        });
        s.check("and the library says which route each came from", ctx -> {
            var refs = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                    AttributeSetResource.INSTANCE);
            // ⚠️ es:vitals is code, not a file — an author who cannot tell that apart from their own
            // set will try to edit it. The browser's own provider grouping is what says so.
            boolean builtIn = refs.stream().anyMatch(e -> e.getKey().startsWith("built-in(")
                    && e.getKey().contains(AttributeSets.VITALS));
            boolean authored = refs.stream().anyMatch(e -> e.getKey().startsWith("file(")
                    && e.getKey().contains(SET_NAME));
            ctx.log("vitals is built-in=" + builtIn + ", " + SET_NAME + " is a file=" + authored);
            return builtIn && authored;
        });

        // ⚠️ Read back from the library rather than from the open document: a Save that wrote only
        // half the document would leave the view right and the asset wrong, which is exactly what
        // the effect editor was doing with its executions.
        s.check("and the file on disk has both attributes", ctx -> {
            var instance = AttributeSetResource.INSTANCE.getResourceInstance();
            for (var entry : instance.listAllResourceEntries()) {
                if (entry.getResourceName().contains(SET_NAME)) {
                    var stored = instance.getResource(entry.path());
                    int rows = stored == null ? -1 : stored.rows().size();
                    ctx.log("stored rows: " + rows);
                    return rows == 2;
                }
            }
            return false;
        });
        s.screenshot("30_saved");
    }

    private static AttributeSetDocument document(TestContext ctx) {
        return (AttributeSetDocument) view(ctx).working();
    }

    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> input) {
                return input;
            }
        }
        return null;
    }

    /**
     * ⚠️ Mouse down then up at remembered coordinates, not {@code s.click("#id")}: LDLib2's
     * {@code Button} fires on MOUSE_DOWN, and the helper's third step re-resolves the selector after
     * the click has already changed the tree — a successful press then reports "no element matched".
     */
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
