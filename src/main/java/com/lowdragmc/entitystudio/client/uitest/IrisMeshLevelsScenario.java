package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * <b>Under a shader pack, too, each mesh is drawn at the level its size on the screen asks for</b> (doc 99 §2.2): the
 * rows of {@link MeshLevelsScenario}, the near one drawn as the mesh itself and the far one as its coarser level, in one
 * picture taken once the pack's frames stand still.
 */
@LDLRegisterClient(
        name = "es_iris_mesh_levels",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisMeshLevelsScenario implements UIScenario {

    private static final String ROWS = "es.iris_mesh_levels.rows";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "iris").guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        MeshLevelsScenario.begin(s);
        // a pack tilts the sun's way, at noon to right behind the far row, and washes the dark out round it
        s.server("morning, the sun to the side", sc -> PackScenes.command(sc, "time set 2000"));
        MeshLevelsScenario.waitDrawn(s, "both rows drawn, two of each merged");
        PackScenes.waitUntilStill(s, "both rows");
        s.screenshot("iris_mesh_levels");
        // the sky alone right after: a pack's clouds drift
        s.step("photographed, and hidden", ctx -> {
            ctx.log("pack '" + IrisCompat.packName() + "'");
            ctx.put(ROWS, EsUiTest.screenSnapshot());
            MeshLevelsScenario.shown(ctx, false);
        });
        MeshLevelsScenario.frames(s, 20);
        s.check("the near row the mesh itself, the far one its coarser level", ctx -> {
            int[] bare = EsUiTest.screenSnapshot(), rows = ctx.get(ROWS);
            // its clouds drift between the two pictures even so
            return MeshLevelsScenario.drawnAs(ctx, bare, rows, MeshLevelsScenario.NEAR, true, 60, 45)
                    & MeshLevelsScenario.drawnAs(ctx, bare, rows, MeshLevelsScenario.FAR, false, 60, 45);
        });
    }
}
