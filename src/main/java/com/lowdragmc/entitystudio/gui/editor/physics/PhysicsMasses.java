package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicalMaterialResource;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/** What a body weighs as the editor shows it: the runtime's formula, its physical material looked up in the library. */
final class PhysicsMasses {

    private static final PhysicalMaterial DEFAULT = new PhysicalMaterial();

    private PhysicsMasses() {}

    /** The body's material, or the default one when it names none or one the library does not have (as the runtime does). */
    static PhysicalMaterial material(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return DEFAULT;
        }
        PhysicalMaterial found = AssetLookup.findByRef(PhysicalMaterialResource.INSTANCE, ref);
        return found == null ? DEFAULT : found;
    }

    /** Kilograms, in its bone's bind scale. */
    static float of(PhysicsBody body) {
        PhysicalMaterial material = material(body.physicalMaterial);
        return body.mass(material.density, material.raiseMassToPower);
    }

    /** "3.2 kg", "850 g" */
    static String format(float kilograms) {
        if (kilograms < 1) {
            return String.format(Locale.ROOT, "%.0f g", kilograms * 1000);
        }
        return String.format(Locale.ROOT, kilograms < 10 ? "%.2f kg" : "%.1f kg", kilograms);
    }
}
