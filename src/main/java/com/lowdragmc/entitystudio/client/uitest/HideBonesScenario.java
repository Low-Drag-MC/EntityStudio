package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.PhysBodyOp;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;

/**
 * Hide Bone By Name and Show Material Section as drawn (doc 76 §10.7), on the built-in player seen from the front: its
 * head hidden, the sky shows where it was and the shirt is still drawn; shown again, it is back. Every material slot
 * hidden, the grass shows where the shirt was; shown again, it is back.
 */
@LDLRegisterClient(
        name = "es_hide_bones",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HideBonesScenario implements UIScenario {

    /** On the head's hair, above the horizon: sky behind it. */
    private static final double[] HEAD = {0.498, 0.475};

    /** On the shirt's tie, below the horizon: grass behind it. */
    private static final double[] SHIRT = {0.5, 0.585};

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "rendering")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.server("stand level and wear the built-in player", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
        });
        s.step("look at it from the front", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        s.timeoutMs(10_000).waitUntil("the body is on", ctx -> !meshes(ctx).isEmpty());
        s.settleMs(1000).check("the head and the shirt are drawn", ctx -> !sky(ctx, HEAD) && !grass(ctx, SHIRT));
        s.screenshot("hide_bones_shown");

        s.step("hide the head", ctx -> each(ctx, mesh -> mesh.hideBoneByName("head", PhysBodyOp.NONE)));
        s.settleMs(300)
                .check(
                        "⭐ the sky where the head was, the shirt still drawn",
                        ctx -> sky(ctx, HEAD) && !grass(ctx, SHIRT));
        s.check("hidden, by name", ctx -> meshes(ctx).stream().anyMatch(mesh -> mesh.isBoneHiddenByName("head")));
        s.screenshot("hide_bones_head");
        s.step("show it again", ctx -> each(ctx, mesh -> mesh.unHideBoneByName("head")));
        s.settleMs(300).check("the head is back", ctx -> !sky(ctx, HEAD));

        s.step(
                "hide every material slot",
                ctx -> each(ctx, mesh -> {
                    Mesh drawn = mesh.mesh();
                    for (int i = 0; drawn != null && i < drawn.submeshCount(); i++) {
                        mesh.showMaterialSection(drawn.submesh(i).materialSlot(), false);
                    }
                }));
        s.settleMs(300).check("⭐ the grass where the shirt was", ctx -> grass(ctx, SHIRT));
        s.screenshot("hide_bones_material");
        s.step("show them all", ctx -> each(ctx, SkinnedMeshRendererComponent::showAllMaterialSections));
        s.settleMs(300).check("the shirt is back", ctx -> !grass(ctx, SHIRT));

        s.teardownServer("take the body off", sc -> command(sc, "es unmount @s " + ESMount.BODY));
    }

    private static List<SkinnedMeshRendererComponent> meshes(TestContext ctx) {
        PrefabInstance tree = ctx.mc().player == null ? null : ESEntityRuntime.instance(ctx.mc().player, ESMount.BODY);
        return tree == null
                ? List.of()
                : tree.root().getComponentsInChildren(SkinnedMeshRendererComponent.class, new ArrayList<>());
    }

    private static void each(TestContext ctx, Consumer<SkinnedMeshRendererComponent> action) {
        meshes(ctx).forEach(action);
    }

    private static boolean sky(TestContext ctx, double[] at) {
        int[] rgb = WorldUIPixels.pixelAt(at[0], at[1]);
        ctx.log("sky? " + Arrays.toString(rgb));
        return rgb[2] > 200 && rgb[2] > rgb[0] + 50;
    }

    private static boolean grass(TestContext ctx, double[] at) {
        int[] rgb = WorldUIPixels.pixelAt(at[0], at[1]);
        ctx.log("grass? " + Arrays.toString(rgb));
        // grass in the distance is darker: (70, 91, 43) there
        return rgb[1] > rgb[0] + 12 && rgb[1] > rgb[2] + 30;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
