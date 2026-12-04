package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An object's Attach To (doc 76 §10.3): one line in the Inspector and a dialog behind it, the mounts the prefab's
 * Pre-mounts shown as prefab@mount, the object picked from the tree of the prefab pre-mounted there, the picker idle
 * until a mount is picked; applied on Confirm as one edit, and left alone on Cancel.
 */
@LDLRegisterClient(
        name = "es_object_attach",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ObjectAttachScenario implements UIScenario {

    private static final String BODY = "es.oa_body";
    private static final String WEAPON = "es.oa_weapon";
    private static final String BEFORE = "es.oa_before";
    private static final String ROOT = "AttachWeapon";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "inspector")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800).step("a body with a rig, and a weapon worn over it", ctx -> {
            ESObject body = new ESObject("AttachBody");
            body.setWornAs(ESMountFlags.SKIN);
            // not a bone, and first in the Hierarchy: the bones still come before it
            body.addChild(new ESObject("socket"));
            ESObject arm = new ESObject("arm");
            arm.addChild(new ESObject("hand"));
            body.addChild(arm);
            AnimationBlueprintComponent rig = body.addComponent(new AnimationBlueprintComponent());
            rig.setRootBone(arm);
            rig.rebindByName(new Skeleton(new Joint[] {new Joint("arm", -1), new Joint("hand", 0)}, new LocalPose(2)));
            ctx.put(BODY, EsFixtures.writePrefab("uitest_object_attach_body", body));

            ESObject weapon = new ESObject(ROOT);
            weapon.setPreMounts(List.of(new PreMount(ESMount.BODY, bodyId(ctx), ESMountFlags.SKIN)));
            weapon.setPreMountedAs("mainhand");
            weapon.addChild(new ESObject("grip"));
            ctx.put(WEAPON, EsFixtures.writePrefab("uitest_object_attach_weapon", weapon));
        });
        s.step("open the weapon", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(WEAPON));
                    ctx.put(BEFORE, Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open the editor asks whether to save it or open this one in a new editor: no, here
        s.timeoutMs(10_000).waitUntil("the weapon is in the editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            Optional<ESObject> before = ctx.get(BEFORE);
            return root != null
                    && (before == null || before.isEmpty() || before.get() != root)
                    && ROOT.equals(root.name())
                    && ctx.query().type(Dialog.class).count() == 0;
        });
        s.step("select the grip", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(grip(ctx)));
        s.timeoutMs(5_000)
                .waitUntil("⭐ the row says None", ctx -> summary(ctx).equals(text("es.object.attach_to.none")));

        EsUiTest.clickPoint(s, "Edit…", EsUiTest.at("#es_own_attach_edit"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ the dialog: none, the Pre-mount as prefab@mount to pick, the object picker idle",
                        ctx -> mountSelector(ctx) != null
                                && mountSelector(ctx).getCandidates().equals(List.of("", ESMount.BODY))
                                && "".equals(mountSelector(ctx).getValue())
                                && !one(ctx, "es_attach_object").isActive());
        s.step("pick the body", ctx -> mountSelector(ctx).setSelected(ESMount.BODY, true));
        s.timeoutMs(3_000)
                .waitUntil("the object picker wakes up", ctx -> one(ctx, "es_attach_object")
                        .isActive())
                .check(
                        "⭐ the Pre-mount reads as the prefab and its mount",
                        ctx -> ctx.query().type(Label.class).list().stream().anyMatch(label -> ((Label) label.element())
                                .getText()
                                .getString()
                                .equals(bodyId(ctx) + "@" + ESMount.BODY)));

        EsUiTest.clickPoint(s, "open the object picker", ctx -> centre(dialogSlot(ctx)));
        s.awaitElement("#es_ref_search")
                .check(
                        "⭐ the body's tree to pick from, its root and bones too",
                        ctx -> ctx.exists("#es_ref_pick_attachbody")
                                && ctx.exists("#es_ref_pick_arm")
                                && ctx.exists("#es_ref_pick_hand")
                                && ctx.exists("#es_ref_pick_socket"));
        EsUiTest.doubleClick(s, "choose the hand", EsUiTest.at("#es_ref_pick_hand"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "the hand in the dialog, nothing said against it",
                        ctx -> !ctx.exists("#es_ref_search")
                                && !one(ctx, "es_attach_problem").isDisplayed())
                .check("⭐ nothing applied before Confirm", ctx -> attached(ctx, "", ""))
                .screenshot("oa_01_dialog");
        EsUiTest.clickPoint(s, "Confirm", EsUiTest.at("#es_attach_confirm"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ attached to the body's hand, the row saying so",
                        ctx -> attached(ctx, ESMount.BODY, "hand")
                                && !ctx.exists("#es_attach_dialog")
                                && summary(ctx).equals(bodyId(ctx) + "@" + ESMount.BODY + " · hand"))
                .check("the value box and the button inside the row, the box wide enough to read", ctx -> {
                    var row = ElementBounds.of(one(ctx, "es_own_attach"));
                    var summary = ElementBounds.of(one(ctx, "es_own_attach_summary"));
                    var edit = ElementBounds.of(one(ctx, "es_own_attach_edit"));
                    ctx.log("row " + row + " summary " + summary + " edit " + edit);
                    return summary.x() >= row.x()
                            && edit.right() <= row.right()
                            && summary.right() <= edit.x()
                            && summary.width() >= ctx.mc().font.width("@body · hand") + 10;
                })
                .screenshot("oa_02_inspector");

        s.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ the mount and the object one step: not attached, the row too",
                        ctx -> attached(ctx, "", "") && summary(ctx).equals(text("es.object.attach_to.none")));
        s.step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo());
        s.timeoutMs(3_000).waitUntil("back on the hand", ctx -> attached(ctx, ESMount.BODY, "hand"));

        EsUiTest.clickPoint(s, "Edit… again", EsUiTest.at("#es_own_attach_edit"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "it opens on the hand",
                        ctx -> mountSelector(ctx) != null
                                && ESMount.BODY.equals(mountSelector(ctx).getValue()));
        s.step("pick None", ctx -> mountSelector(ctx).setSelected("", true));
        EsUiTest.clickPoint(s, "Cancel", EsUiTest.at("#es_attach_cancel"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ Cancel leaves it on the hand",
                        ctx -> !ctx.exists("#es_attach_dialog") && attached(ctx, ESMount.BODY, "hand"));

        s.teardown(
                "close any dialog left",
                ctx -> ctx.query().type(Dialog.class).list().forEach(found -> ((Dialog) found.element()).close()));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefabs this wrote", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(WEAPON));
            EsFixtures.deletePrefab(ctx, ctx.get(BODY));
        });
    }

    private static boolean attached(TestContext ctx, String mount, String object) {
        ESObject grip = grip(ctx);
        return grip != null && mount.equals(grip.attachedMount()) && object.equals(grip.attachedObjectName());
    }

    @Nullable
    private static ESObject grip(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        return root == null ? null : root.findByPath("grip");
    }

    private static String bodyId(TestContext ctx) {
        return ctx.<ResourceLocation>get(BODY).toString();
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static Selector<String> mountSelector(TestContext ctx) {
        return one(ctx, "es_attach_mount_selector") instanceof Selector<?> found ? (Selector<String>) found : null;
    }

    private static String summary(TestContext ctx) {
        return one(ctx, "es_own_attach_summary") instanceof Label label
                ? label.getText().getString()
                : "";
    }

    private static String text(String key) {
        return Component.translatable(key).getString();
    }

    /** The object row's slot: the Inspector has reference rows of its own with the same id. */
    @Nullable
    private static UIElement dialogSlot(TestContext ctx) {
        UIElement dialog = one(ctx, "es_attach_dialog");
        for (var found : ctx.query().select("#es_ref_slot").list()) {
            for (UIElement at = found.element(); at != null; at = at.getParent()) {
                if (at == dialog) {
                    return found.element();
                }
            }
        }
        return null;
    }

    private static float[] centre(@Nullable UIElement element) {
        if (element == null) {
            throw new IllegalStateException("the dialog has no object slot");
        }
        var bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    @Nullable
    private static UIElement one(TestContext ctx, String id) {
        var found = ctx.query().select("#" + id).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }
}
