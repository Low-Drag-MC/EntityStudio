package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.SenseResource;
import com.lowdragmc.entitystudio.gui.editor.sense.SenseDocument;
import com.lowdragmc.entitystudio.gui.editor.sense.SenseEditorView;
import com.lowdragmc.entitystudio.runtime.asset.SenseCodec;
import com.lowdragmc.entitystudio.runtime.script.EsSenseNodes;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A sense asset, edited and saved</b> (doc 50 §6): a new one opens on its graph and its Details pane, starting with
 * {@code On Update}; ticking Wants New Pawn Notification in the Details reaches the document, and Save writes it into
 * the asset — where a level's sense reads it.
 */
@LDLRegisterClient(name = "es_sense_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SenseEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioSense";
    private static final String PATH = "es.sense.path";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "perception")
                .guiScale(2).scenarioTimeoutMs(120_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("write a sense and open it", ctx ->
                ctx.put(PATH, EsUiTest.addAndOpen(ctx, SenseResource.INSTANCE, NAME, new SenseDocument().toPayload())));
        s.settleMs(400)
                .check("the sense editor opened, named after the asset", ctx -> {
                    SenseEditorView view = view(ctx);
                    String tab = view == null ? null : EsUiTest.tabText(ctx, view);
                    ctx.log("tab: '" + tab + "'");
                    return NAME.equals(tab);
                })
                .check("its graph starts with On Update", ctx ->
                        !view(ctx).document().graph().entriesOf(EsSenseNodes.OnUpdate.class).isEmpty())
                .check("not told of new pawns yet", ctx -> !view(ctx).document().toSettings().wantsNewPawnNotification());

        s.click("#es_sense_wants_new_pawn_notification").settleMs(400);
        s.check("the Details' tick reached the document", ctx ->
                view(ctx).document().toSettings().wantsNewPawnNotification());
        s.screenshot("10_sense_editor");
        s.step("save", ctx -> view(ctx).graphEditor().notifySaved());
        s.settleMs(300).check("and Save wrote it into the asset", ctx -> {
            var provider = EsUiTest.fileProvider(SenseResource.INSTANCE);
            CompoundTag saved = provider == null || !(ctx.get(PATH) instanceof IResourcePath path) ? null
                    : provider.getResource(path);
            ctx.log("saved: " + saved);
            return saved != null && SenseCodec.settingsOf(saved).wantsNewPawnNotification()
                    && !SenseCodec.graphOf(saved).isEmpty();
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the sense back out", ctx -> {
            var provider = EsUiTest.fileProvider(SenseResource.INSTANCE);
            if (provider != null && ctx.get(PATH) instanceof IResourcePath path) {
                provider.removeResource(path);
            }
        });
    }

    @Nullable
    private static SenseEditorView view(TestContext ctx) {
        var editor = EsUiTest.editor(ctx);
        if (editor == null) {
            return null;
        }
        for (var view : editor.rootWindow.getAllViews()) {
            if (view instanceof SenseEditorView sense) {
                return sense;
            }
        }
        return null;
    }
}
