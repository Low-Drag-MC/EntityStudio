package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>Every prefab in a library still reads</b> — each one built through the cache an entity's tick builds from, which
 * is where a file saved before a format change throws. Nothing is written.
 *
 * <p>⚠️ A tool, as {@code es_regen_examples} is: the library is the one it is seeded with,
 * {@code -PldTest=es_check_library -PldTestJobs=1 -PldTestHeadless -PldMpSeedFrom=<run dir>/ldlib2}.
 */
@LDLRegisterClient(
        name = "es_check_library",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LibraryCheckScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "tools")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("read every prefab", ctx -> {
            List<ResourceLocation> all = PrefabLoader.list();
            List<String> failed = new ArrayList<>();
            int read = 0;
            for (ResourceLocation id : all) {
                try {
                    if (ESAssets.client().get(ESAssetKinds.PREFAB, id.toString()) != null) {
                        read++;
                    } else {
                        failed.add(id + ": nothing read");
                    }
                } catch (RuntimeException e) {
                    failed.add(id + ": " + e);
                }
            }
            ctx.log(read + " of " + all.size() + " prefab(s) read");
            failed.forEach(ctx::log);
            ctx.require("every prefab reads — the failures are logged above", failed.isEmpty());
        });
    }
}
