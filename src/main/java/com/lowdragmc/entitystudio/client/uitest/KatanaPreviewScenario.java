package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.KatanaWeaponExample;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.entitystudio.test.KatanaWeaponProbe;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The katana's slash previewed on the katana (doc 76 §10.27): the montage editor puts the katana up with the built-in
 * player it is worn on, the slash plays on the player, whose rig it is made for, and the sheath stays on the hips as
 * they move.
 */
@LDLRegisterClient(
        name = "es_katana_preview",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class KatanaPreviewScenario implements UIScenario {

    private static final String BUILT = "es.kp_built";
    private static final String FIRST = "es.kp_first";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "editor", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the katana from the exports", ctx -> {
            ctx.put(BUILT, KatanaWeaponExample.install(KatanaWeaponProbe.NAME));
        });
        s.step(
                "open its slash",
                ctx -> EsUiTest.openByRef(
                        ctx, MontageResource.INSTANCE, built(ctx).attack()));
        s.timeoutMs(30_000).waitUntil("the slash's editor is up", ctx -> EsUiTest.montageView(ctx) != null);
        s.step("preview it on the katana", ctx -> EsUiTest.montageView(ctx)
                .state()
                .setPreviewSubject(PreviewSubject.prefab(built(ctx).prefab().toString())));
        s.timeoutMs(30_000).waitUntil("⭐ the body is up with the katana beside it", ctx -> {
            ESObject root = previewRoot(ctx);
            PrefabInstance tree = root == null ? null : root.tree();
            PrefabGroup group = tree == null ? null : tree.group();
            return group != null
                    && ESMount.BODY.equals(root.mountId())
                    && group.get(KatanaWeaponExample.MOUNT) != null
                    && sheath(ctx) != null
                    && hips(ctx) != null;
        });
        s.step("play", ctx -> EsUiTest.montageView(ctx).preview().play());
        s.settleMs(300).step("where the hips are, and the sheath from them", ctx -> {
            ctx.put(FIRST, new Matrix4f(hips(ctx).transform().localToWorld()));
            ctx.log("sheath from the hips " + sheathFromHips(ctx));
        });
        s.timeoutMs(5_000).waitUntil("⭐ the slash moves the body's hips, and the sheath goes with them", ctx -> {
            Matrix4f first = ctx.get(FIRST);
            Matrix4f now = hips(ctx).transform().localToWorld();
            boolean moved = !now.equals(first, 1e-3f);
            Vector3f offset = sheathFromHips(ctx);
            ctx.log(String.format(Locale.ROOT, "hips moved %s, sheath from the hips %s", moved, offset));
            return moved;
        });
        s.check("the sheath is where it hangs on the hips", ctx -> {
            ESObject sheath = sheath(ctx);
            ESObject at = sheath.attachTarget();
            return at == hips(ctx)
                    && sheathFromHips(ctx).distance(sheath.transform().localPosition()) < 1e-3f;
        });
        s.screenshot("katana_preview_slash");
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static KatanaWeaponExample.Built built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    @Nullable
    private static ESObject previewRoot(TestContext ctx) {
        var view = EsUiTest.montageView(ctx);
        return view == null ? null : view.preview().previewRoot();
    }

    @Nullable
    private static ESObject hips(TestContext ctx) {
        ESObject root = previewRoot(ctx);
        return root == null ? null : root.findByName(KatanaWeaponExample.HIPS);
    }

    @Nullable
    private static ESObject sheath(TestContext ctx) {
        ESObject root = previewRoot(ctx);
        PrefabGroup group =
                root == null || root.tree() == null ? null : root.tree().group();
        PrefabInstance katana = group == null ? null : group.get(KatanaWeaponExample.MOUNT);
        return katana == null ? null : katana.root().findByName(KatanaWeaponExample.SHEATH);
    }

    /** The sheath's place in the hips' own space: its offset while it hangs there. */
    private static Vector3f sheathFromHips(TestContext ctx) {
        Matrix4f hips = new Matrix4f(hips(ctx).transform().localToWorld()).invertAffine();
        return hips.transformPosition(sheath(ctx).transform().worldPosition());
    }
}
