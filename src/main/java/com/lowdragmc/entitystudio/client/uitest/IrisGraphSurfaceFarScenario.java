package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * {@link IrisGraphSurfaceScenario} twenty million blocks from the world's origin (doc 91), where a float steps by two
 * blocks: posed one by one, by the skinning pass, in a batch and merged into the static one, a graph stands, is lit and
 * throws its shadow just where the {@code es:} shader beside it does.
 */
@LDLRegisterClient(
        name = "es_iris_graphs_far",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphSurfaceFarScenario extends IrisGraphSurfaceScenario {

    @Override
    protected boolean far() {
        return true;
    }
}
