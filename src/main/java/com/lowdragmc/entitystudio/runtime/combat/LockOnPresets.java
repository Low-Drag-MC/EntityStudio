package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresets;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.ActorClassFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AliveFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AllegianceFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AoeSelection;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.LineOfSightFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SortByAngle;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.TagFilter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;

/**
 * What a target lock uses unless told otherwise — the bodies it may lock, the marker it draws — and the lock on its own,
 * to mount on a player and try:
 *
 * <pre>{@code /es mount @s lock_on es:lock_on additive}</pre>
 *
 * It carries the built-in lock controls, so the Pick Block key (the middle button) locks on and the mouse switches.
 */
public final class LockOnPresets {

    /** Living foes within 20 blocks, alive, in sight, nearest the middle of the view first. */
    public static final String CANDIDATES = "es:lock_on_targets";

    /** The marker: a small white diamond on the body's chest. Its interface is built by the client. */
    public static final String MARKER = "es:lock_on/diamond";

    /** The arrow at the screen's edge toward a body locked on that is off the screen. Built by the client. */
    public static final String EDGE_MARKER = "es:lock_on/arrow";

    public static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "lock_on");

    /** How far the built-in search looks; the component lets go a little further out. */
    private static final float SEARCH_RADIUS = 20f;

    private LockOnPresets() {}

    /** From common setup, both sides. Idempotent. */
    public static void register() {
        TargetingPresets.register(CANDIDATES, candidates());
        Prefabs.register(PREFAB, () -> {
            ESObject root = new ESObject("LockOn");
            root.addComponent(new LockOnComponent());
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(BuiltinInputs.LOCK_ON_CONTROLS);
            root.addComponent(controls);
            return root;
        });
    }

    /** The built-in search: its kinds are classes, a living body that is no armour stand. */
    static TargetingPreset candidates() {
        AoeSelection area = new AoeSelection();
        area.shapeType = AoeSelection.Shape.SPHERE;
        area.radius = SEARCH_RADIUS;
        area.ignoreSourceActor = true;
        ActorClassFilter living = new ActorClassFilter();
        living.requiredClasses.add(LivingEntity.class.getName());
        living.ignoredClasses.add(ArmorStand.class.getName());
        TagFilter notDead = new TagFilter();
        notDead.ignoredTags.add(EsGameplayTags.STATE_DEAD);
        return TargetingPreset.of(
                area,
                living,
                new AllegianceFilter(),
                new AliveFilter(),
                notDead,
                new LineOfSightFilter(),
                new SortByAngle());
    }
}
