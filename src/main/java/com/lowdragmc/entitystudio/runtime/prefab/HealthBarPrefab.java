package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

/**
 * <b>A health bar over a humanoid's head</b> — one object, one {@link WorldUIComponent}, no geometry.
 *
 * <pre>{@code /es mount @e[type=villager,limit=1] hud entitystudio:health_bar additive}</pre>
 *
 * <p>A built-in for the reason {@code BuiltInPrefabs} gives: it has to exist on a fresh install, on
 * a server with no assets and inside a test world, and writing it into an author's library on first
 * use would put a synthetic file in their list.
 *
 * <p>⚠️ Mounted {@code additive} — {@code ESMountFlags} zero, "draw it and touch nothing". The point
 * of the example is that a world UI goes on a plain vanilla mob whose own AI, rendering and
 * movement carry on untouched; a policy that took the body would prove the opposite.
 *
 * <p>The interface itself is built in code rather than loaded, because it reads the host's health
 * and a serialised template cannot hold a closure — {@code BuiltInWorldUIs}, which registers it
 * under this same name on the client.
 */
public final class HealthBarPrefab {

    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "health_bar");

    /** Where a name tag sits on a humanoid: a 1.95-block box plus vanilla's half-block clearance. */
    private static final float HEIGHT = 2.45f;

    /**
     * ⚠️ The same id as the interface it shows, and that is not a collision: one is a prefab and
     * one is a world UI, in two registries neither of which can see the other. Naming them alike is
     * what makes the example one thing rather than two to remember.
     */
    private static final String UI_REF = EntityStudio.MODID + ":health_bar";

    private HealthBarPrefab() {
    }

    public static void register() {
        BuiltInPrefabs.register(PREFAB, HealthBarPrefab::build);
    }

    private static ESObject build() {
        ESObject root = new ESObject("HealthBar");
        root.transform().position(new Vector3f(0f, HEIGHT, 0f));
        WorldUIComponent ui = new WorldUIComponent();
        ui.setTemplate(AssetRef.of(UI_REF));
        // 64x20 canvas at vanilla's 40 pixels to the block: 1.6 blocks wide, which reads at the
        // distance you fight from and is about the width of a name tag.
        ui.setDrawSize(64, 20);
        // Bottom edge centred on the origin, so the bar grows upwards away from the head rather
        // than down into it.
        ui.setPivot(0.5f, 1f);
        ui.setFacing(WorldUIFacing.BILLBOARD);
        // Through walls, like a name tag: a bar you lose behind a fence post is worse than useless
        // in the one situation it exists for.
        ui.setDepthTest(false);
        root.addComponent(ui);
        return root;
    }
}
