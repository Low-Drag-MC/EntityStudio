package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>Unreal's shipped target actor classes, as prefabs</b> — {@code AGameplayAbilityTargetActor_SingleLineTrace},
 * {@code _GroundTrace} and {@code _Radius}: a root with the component and nothing else, built in Java
 * ({@link BuiltInPrefabs}) as Unreal's are native. A prefab of your own with one of those components at its
 * root is a Blueprint subclass of it — its defaults in the Details panel, a reticle and a look beside it.
 */
public final class TargetActorClasses {

    public static final ResourceLocation SINGLE_LINE_TRACE = id(SingleLineTraceTargetActor.TYPE);
    public static final ResourceLocation GROUND_TRACE = id(GroundTraceTargetActor.TYPE);
    public static final ResourceLocation RADIUS = id(RadiusTargetActor.TYPE);

    private TargetActorClasses() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path);
    }

    /** Both sides, from common setup — see {@link BuiltInPrefabs#bootstrap()}. */
    public static void register() {
        BuiltInPrefabs.register(SINGLE_LINE_TRACE, () -> classOf(new SingleLineTraceTargetActor()));
        BuiltInPrefabs.register(GROUND_TRACE, () -> classOf(new GroundTraceTargetActor()));
        BuiltInPrefabs.register(RADIUS, () -> classOf(new RadiusTargetActor()));
    }

    private static ESObject classOf(GameplayAbilityTargetActor actor) {
        ESObject root = new ESObject("Target Actor");
        root.addComponent(actor);
        return root;
    }

    /** Whether a prefab is a target actor class — one at its root, Unreal's {@code TSubclassOf<AGameplayAbilityTargetActor>}. */
    public static boolean isTargetActorClass(ESObject template) {
        return template.getComponent(GameplayAbilityTargetActor.class) != null;
    }
}
