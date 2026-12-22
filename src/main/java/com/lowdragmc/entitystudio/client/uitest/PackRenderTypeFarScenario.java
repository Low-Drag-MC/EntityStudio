package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * {@link PackRenderTypeProbeScenario} twenty million blocks from the world's origin (doc 91), where a float steps by two
 * blocks:
 *
 * <pre>
 *   SCENARIO=es_iris_pack_rendertype_far tools/iris_pack_sweep.sh
 * </pre>
 *
 * Every check is the same: a graph is lit, shadowed and pushed out there as the pack's own entity is. Its lit graph
 * also reads the Tiled World Position node, and where that is wrong the sphere turns black and is not pushed out.
 *
 * <p>Complementary with its coloured lighting on writes a warning over the picture out here: give it
 * {@code COLORED_LIGHTING=0}.
 */
@LDLRegisterClient(
        name = "es_iris_pack_rendertype_far",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PackRenderTypeFarScenario extends PackRenderTypeProbeScenario {

    @Override
    protected boolean far() {
        return true;
    }
}
