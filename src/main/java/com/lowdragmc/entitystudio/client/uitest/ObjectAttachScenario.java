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
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An object's Attach To row (doc 76 §10.3): the mounts are the prefab's Pre-mounts, the objects those of the prefab
 * pre-mounted there with its bones first, the object picker idle until a mount is picked; undone as one edit.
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
                .waitUntil(
                        "⭐ the row: none, the Pre-mount to pick, the object picker idle",
                        ctx -> selector(ctx, "es_own_attach_mount") != null
                                && selector(ctx, "es_own_attach_mount")
                                        .getCandidates()
                                        .equals(List.of("", ESMount.BODY))
                                && ""
                                        .equals(selector(ctx, "es_own_attach_mount")
                                                .getValue())
                                && !selector(ctx, "es_own_attach_object").isActive());

        s.step("pick the body", ctx -> selector(ctx, "es_own_attach_mount").setSelected(ESMount.BODY, true));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ attached to the body's root, its objects to pick, bones first",
                        ctx -> attached(ctx, ESMount.BODY, "")
                                && selector(ctx, "es_own_attach_object").isActive()
                                && selector(ctx, "es_own_attach_object")
                                        .getCandidates()
                                        .equals(List.of("", "arm", "hand", "socket")));
        s.step("pick the hand", ctx -> selector(ctx, "es_own_attach_object").setSelected("hand", true));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ attached to the body's hand",
                        ctx -> attached(ctx, ESMount.BODY, "hand")
                                && "hand"
                                        .equals(selector(ctx, "es_own_attach_object")
                                                .getValue()))
                .check("both pickers inside the row, each wide enough to read", ctx -> {
                    var row = ElementBounds.of(one(ctx, "es_own_attach"));
                    var mount = ElementBounds.of(selector(ctx, "es_own_attach_mount"));
                    var target = ElementBounds.of(selector(ctx, "es_own_attach_object"));
                    ctx.log("row " + row + " mount " + mount + " object " + target);
                    return mount.x() >= row.x()
                            && target.right() <= row.right()
                            && mount.right() <= target.x()
                            && mount.width() >= ctx.mc().font.width(ESMount.BODY) + 20
                            && target.width() >= ctx.mc().font.width("hand") + 20;
                })
                .screenshot("oa_01_inspector");

        // History merges edits one after another on the same row, as it does a field typed into twice
        s.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ the mount and the object one step: not attached, the pickers too",
                        ctx -> attached(ctx, "", "")
                                && ""
                                        .equals(selector(ctx, "es_own_attach_mount")
                                                .getValue())
                                && !selector(ctx, "es_own_attach_object").isActive());
        s.step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "back on the hand",
                        ctx -> attached(ctx, ESMount.BODY, "hand")
                                && "hand"
                                        .equals(selector(ctx, "es_own_attach_object")
                                                .getValue()));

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
    private static Selector<String> selector(TestContext ctx, String id) {
        return one(ctx, id) instanceof Selector<?> found ? (Selector<String>) found : null;
    }

    @Nullable
    private static UIElement one(TestContext ctx, String id) {
        var found = ctx.query().select("#" + id).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }
}
