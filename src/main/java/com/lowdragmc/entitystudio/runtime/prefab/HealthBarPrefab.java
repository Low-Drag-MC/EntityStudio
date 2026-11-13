package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

/**
 * A health bar over a humanoid's head: one object, one {@link WorldUIComponent}, no geometry.
 *
 * <pre>{@code /es mount @e[type=villager,limit=1] hud entitystudio:health_bar additive}</pre>
 *
 * <p>A built-in for the reason {@code BuiltInPrefabs} gives. Mounted {@code additive} ({@code ESMountFlags} zero,
 * "draw it and touch nothing"): the point of the example is that a world UI goes on a plain vanilla mob whose own AI,
 * rendering and movement carry on untouched.
 *
 * <p>The interface is built in code rather than loaded, because it reads the host's health and a serialised template
 * cannot hold a closure: {@code BuiltInWorldUIs} registers it under the same name on the client.
 */
public final class HealthBarPrefab {

    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "health_bar");

    /** Where a name tag sits on a humanoid: a 1.95-block box plus vanilla's half-block clearance. */
    private static final float HEIGHT = 2.45f;

    /**
     * The same id as the prefab, which is not a collision: a prefab and a world UI live in two registries that cannot
     * see each other. Naming them alike makes the example one thing to remember.
     */
    private static final String UI_REF = EntityStudio.MODID + ":health_bar";

    private HealthBarPrefab() {}

    public static void register() {
        BuiltInPrefabs.register(PREFAB, HealthBarPrefab::build);
    }

    private static ESObject build() {
        ESObject root = new ESObject("HealthBar");
        root.transform().position(new Vector3f(0f, HEIGHT, 0f));
        WorldUIComponent ui = new WorldUIComponent();
        ui.setTemplate(AssetRef.of(UI_REF));
        // 64x20 at vanilla's 40 pixels to the block: 1.6 blocks wide, readable at fighting distance
        ui.setDrawSize(64, 20);
        // bottom edge centred on the origin, so the bar grows up away from the head
        ui.setPivot(0.5f, 1f);
        ui.setFacing(WorldUIFacing.BILLBOARD);
        // through walls, like a name tag: a bar lost behind a fence post fails exactly when it is needed
        ui.setDepthTest(false);
        root.addComponent(ui);
        return root;
    }
}
