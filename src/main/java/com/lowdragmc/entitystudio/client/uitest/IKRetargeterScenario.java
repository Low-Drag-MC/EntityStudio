package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.retarget.IKRetargeterEditorView;
import com.lowdragmc.entitystudio.gui.editor.retarget.IKRigEditorView;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * UI test for Tier 2 retargeting editors: {@link IKRigEditorView} (chain authoring + save) and
 * {@link IKRetargeterEditorView} (auto-map chains, add/remove mapping, save).
 */
@LDLRegisterClient(
        name = "es_ik_retargeter",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IKRetargeterScenario implements UIScenario {

    private static final String RIG_VIEW = "es.ik.rig_view";
    private static final String RET_VIEW = "es.ik.ret_view";
    private static final String SAVED_RIG = "es.ik.saved_rig";
    private static final String SAVED_RET = "es.ik.saved_ret";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "retarget")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        s.step("open IKRigEditorView", ctx -> {
            ESEditor editor = EsUiTest.editor(ctx);
            AtomicReference<IKRig> saved = new AtomicReference<>();
            ctx.put(SAVED_RIG, saved);
            IKRig initial = new IKRig("es:monster", "Pelvis", List.of(new IKRig.Chain("Spine", "Spine1", "Spine3")));
            IKRigEditorView view = new IKRigEditorView(initial, true, asset -> {
                saved.set(asset);
                return true;
            });
            view.setCanRemove(true);
            editor.placeView(view, () -> editor.centerWindow.getLeftTop());
            ctx.put(RIG_VIEW, view);
        });

        s.waitUntil(
                "IKRigEditorView mounts ArrayConfiguratorGroup and add button",
                ctx -> byId(rigView(ctx), "es_ik_rig_chains") != null
                        && byId(rigView(ctx), "es_ik_rig_chain_add") != null);

        EsUiTest.clickPoint(
                s, "click ArrayConfiguratorGroup + button", ctx -> centreOf(byId(rigView(ctx), "es_ik_rig_chain_add")));
        s.waitUntil(
                "second chain added and document is dirty",
                ctx -> rigView(ctx).toAsset().chains().size() == 2
                        && rigView(ctx).isDirty());

        EsUiTest.clickPoint(s, "click Save on IKRigEditorView", ctx -> centreOf(byId(rigView(ctx), "es_ik_rig_save")));
        s.waitUntil("IKRig saved and dirty flag cleared", ctx -> {
            AtomicReference<IKRig> saved = ctx.get(SAVED_RIG);
            return saved.get() != null
                    && saved.get().chains().size() == 2
                    && !rigView(ctx).isDirty();
        });
        s.settleMs(150).screenshot("ik_rig_editor_ui");

        s.step("open IKRetargeterEditorView", ctx -> {
            ESEditor editor = EsUiTest.editor(ctx);
            AtomicReference<IKRetargeter> saved = new AtomicReference<>();
            ctx.put(SAVED_RET, saved);
            IKRetargeterEditorView view = new IKRetargeterEditorView(IKRetargeter.empty(), true, asset -> {
                saved.set(asset);
                return true;
            });
            view.setCanRemove(true);
            editor.placeView(view, () -> editor.centerWindow.getLeftTop());
            if (view.getViewContainer() != null) {
                view.getViewContainer().selectView(view);
            }
            ctx.put(RET_VIEW, view);
        });

        s.waitUntil(
                "IKRetargeterEditorView mounts Auto-Map, ArrayConfiguratorGroup and Bake controls",
                ctx -> byId(retView(ctx), "es_ik_retargeter_automap") != null
                        && byId(retView(ctx), "es_ik_retargeter_mapping_add") != null
                        && byId(retView(ctx), "es_ik_retargeter_bake") != null);

        s.step("auto-map chains between two sample IKRigs", ctx -> {
            IKRig src = new IKRig(
                    "es:src",
                    "Hips",
                    List.of(new IKRig.Chain("Spine", "S1", "S2"), new IKRig.Chain("LeftArm", "LA1", "LA3", "hand_l")));
            IKRig tgt = new IKRig(
                    "es:tgt",
                    "Pelvis",
                    List.of(
                            new IKRig.Chain("Spine", "T1", "T4"),
                            new IKRig.Chain("LeftArm", "Arm1", "Hand", "hand_l")));
            retView(ctx).autoMapChains(src, tgt);
        });
        s.waitUntil(
                "two mapped chains populated in ArrayConfiguratorGroup",
                ctx -> retView(ctx).toAsset().chainMappings().size() == 2);

        EsUiTest.clickPoint(
                s,
                "click Save on IKRetargeterEditorView",
                ctx -> centreOf(byId(retView(ctx), "es_ik_retargeter_save")));
        s.waitUntil("IKRetargeter saved and clean", ctx -> {
            AtomicReference<IKRetargeter> saved = ctx.get(SAVED_RET);
            return saved.get() != null
                    && saved.get().chainMappings().size() == 2
                    && !retView(ctx).isDirty();
        });
        s.settleMs(150).screenshot("ik_retargeter_editor_ui");
    }

    private static IKRigEditorView rigView(TestContext ctx) {
        return ctx.get(RIG_VIEW);
    }

    private static IKRetargeterEditorView retView(TestContext ctx) {
        return ctx.get(RET_VIEW);
    }

    private static UIElement byId(UIElement root, String id) {
        if (id.equals(root.getId())) {
            return root;
        }
        for (UIElement child : root.getChildren()) {
            UIElement found = byId(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static float[] centreOf(UIElement element) {
        if (element == null) {
            throw new IllegalStateException("no such element");
        }
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2, element.getPositionY() + element.getSizeHeight() / 2
        };
    }
}
