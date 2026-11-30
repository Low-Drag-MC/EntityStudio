package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.TranslationRetarget;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonDocument;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorState;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorView;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;

/**
 * UI test for Tier 1 skeleton retargeting in {@link SkeletonEditorView}: Compatible Skeletons list, per-bone
 * {@link TranslationRetarget} editing without needing a blend profile, and "Apply Mode to Subtree".
 */
@LDLRegisterClient(
        name = "es_skeleton_retarget",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SkeletonRetargetScenario implements UIScenario {

    private static final String VIEW = "es.retarget.view";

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

        s.step("open a writable SkeletonEditorView with a 3-bone rig", ctx -> {
            ESEditor editor = EsUiTest.editor(ctx);
            Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
            LocalPose bind = new LocalPose(3);
            bind.setTranslation(1, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, 1f, 0f);
            Skeleton rig = new Skeleton(joints, bind);
            SkeletonDocument doc = new SkeletonDocument(rig);
            SkeletonEditorState state = new SkeletonEditorState(doc, true);
            SkeletonEditorView view = new SkeletonEditorView(state, saved -> true, () -> {});
            view.setCanRemove(true);
            editor.placeView(view, () -> editor.centerWindow.getLeftTop());
            ctx.put(VIEW, view);
        });

        s.waitUntil(
                "Compatible Skeletons group and bone tree rows are mounted",
                ctx -> find(ctx, "es_skeleton_compatible") != null && find(ctx, "es_skel_bone_spine") != null);

        s.step("add a compatible skeleton ref and verify list row renders", ctx -> {
            view(ctx).state().document.addCompatibleSkeleton("es:base_humanoid");
        });
        s.waitUntil(
                "compatible skeleton row 0 appears",
                ctx -> find(ctx, "es_skeleton_compat_0") != null && find(ctx, "es_skeleton_compat_remove_0") != null);
        s.check("document asset carries compatibleWith", ctx -> List.of("es:base_humanoid")
                .equals(view(ctx).state().document.toAsset().compatibleWith()));

        s.step("focus spine bone in the skeleton editor", ctx -> {
            view(ctx).state().setFocusedBone("spine");
        });
        s.waitUntil(
                "retarget mode dropdown and apply-to-subtree button appear even without a blend profile",
                ctx -> find(ctx, "es_skeleton_retarget_mode") != null
                        && find(ctx, "es_skeleton_retarget_subtree") != null);

        s.step("set root to ANIMATION_SCALED and spine to SKELETON", ctx -> {
            view(ctx).state().document.setTranslationRetarget("root", TranslationRetarget.ANIMATION_SCALED, false);
            view(ctx).state().document.setTranslationRetarget("spine", TranslationRetarget.SKELETON, false);
        });
        s.check(
                "only spine is SKELETON before subtree apply",
                ctx -> view(ctx).state().document.translationRetarget("root") == TranslationRetarget.ANIMATION_SCALED
                        && view(ctx).state().document.translationRetarget("spine") == TranslationRetarget.SKELETON
                        && view(ctx).state().document.translationRetarget("arm") == TranslationRetarget.ANIMATION);

        EsUiTest.clickPoint(
                s, "click Apply Mode to Subtree", ctx -> centreOf(find(ctx, "es_skeleton_retarget_subtree")));
        s.waitUntil(
                "spine and child arm both become SKELETON while root stays ANIMATION_SCALED, and badges do not overlap labels",
                ctx -> {
                    Skeleton asset = view(ctx).state().document.toAsset();
                    UIElement rootBadge = find(ctx, "es_skel_retarget_badge_root");
                    UIElement rootLabel = find(ctx, "es_skel_bone_label_root");
                    if (rootBadge == null || rootLabel == null) {
                        return false;
                    }
                    boolean noOverlap = rootLabel.getPositionX() >= rootBadge.getPositionX() + rootBadge.getSizeWidth();
                    return asset.translationRetarget(0) == TranslationRetarget.ANIMATION_SCALED
                            && asset.translationRetarget(1) == TranslationRetarget.SKELETON
                            && asset.translationRetarget(2) == TranslationRetarget.SKELETON
                            && noOverlap;
                });
        s.settleMs(150).screenshot("skeleton_retarget_ui");

        EsUiTest.clickPoint(
                s, "click remove on compatible skeleton 0", ctx -> centreOf(find(ctx, "es_skeleton_compat_remove_0")));
        s.waitUntil(
                "compatible skeleton list is empty again",
                ctx -> view(ctx).state().document.compatibleWith().isEmpty());
    }

    private static SkeletonEditorView view(TestContext ctx) {
        return ctx.get(VIEW);
    }

    private static UIElement find(TestContext ctx, String id) {
        return byId(view(ctx), id);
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
