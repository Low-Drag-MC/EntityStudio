package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * {@link OutlineHardEdgesScenario} under a shader pack, where the outline is drawn late, over what the pack drew.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_outline_hard_edges verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_outline_hard_edges",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisOutlineHardEdgesScenario extends OutlineHardEdgesScenario {

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        super.define(s);
    }
}
