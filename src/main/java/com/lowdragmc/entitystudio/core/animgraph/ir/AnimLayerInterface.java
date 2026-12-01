package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The animation layers a blueprint promises to have — each a name and the input poses it takes — with no animation in
 * them. A blueprint implementing it declares every layer it lists; one meant to be linked into such a blueprint
 * implements it too and fills the layers it changes. The names are written once, here, rather than copied by hand
 * into each blueprint, where a misspelt one links nothing and says so only in the log.
 *
 * <p>Linking still matches by name and input poses ({@link IRLayer#matches}): the interface is how blueprints come to
 * agree, not a second rule for whether they do.
 *
 * @implNote Unreal's Animation Layer Interface ({@code UAnimLayerInterface}).
 */
public record AnimLayerInterface(List<IRLayer> layers) {

    public AnimLayerInterface {
        layers = List.copyOf(layers);
    }

    /** The layer of that name, or null when the interface has none. */
    @Nullable
    public IRLayer layer(String name) {
        for (IRLayer layer : layers) {
            if (layer.name().equals(name)) {
                return layer;
            }
        }
        return null;
    }
}
