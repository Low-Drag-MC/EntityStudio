package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;

/**
 * <b>Keeps bodies of some kinds, drops others</b> — Unreal's {@code UTargetingFilterTask_ActorClass}
 * ({@code TargetingFilterTask_ActorClass.cpp:14–41}), with Minecraft's entity types in place of classes:
 * a result with no body goes; an ignored kind goes (ignoring wins); a required kind stays; anything else goes
 * only when something is required. Both lists empty keeps every body.
 *
 * <p>Java can add classes as well ({@link #requiredClasses}, {@link #ignoredClasses}) — a class covers every
 * type that extends it, {@code Enemy} every monster, which is what Unreal's class filter reads like.
 */
public class ActorClassFilter extends FilterTask {

    /** Entity type ids — {@code minecraft:pig}. */
    @Configurable(name = "es.targeting.actor_class.required", tips = "es.targeting.actor_class.required.tips")
    public List<String> requiredActorTypes = new ArrayList<>();

    @Configurable(name = "es.targeting.actor_class.ignored", tips = "es.targeting.actor_class.ignored.tips")
    public List<String> ignoredActorTypes = new ArrayList<>();

    /** Java only — not saved with the preset. */
    public final List<Class<?>> requiredClasses = new ArrayList<>(0);

    public final List<Class<?>> ignoredClasses = new ArrayList<>(0);

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.ACTOR_CLASS;
    }

    @Override
    protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        if (actor == null) {
            return true;
        }
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(actor.getType()).toString();
        if (ignoredActorTypes.contains(id) || isAny(actor, ignoredClasses)) {
            return true;
        }
        if (requiredActorTypes.contains(id) || isAny(actor, requiredClasses)) {
            return false;
        }
        return !requiredActorTypes.isEmpty() || !requiredClasses.isEmpty();
    }

    private static boolean isAny(Entity actor, List<Class<?>> classes) {
        for (Class<?> type : classes) {
            if (type.isInstance(actor)) {
                return true;
            }
        }
        return false;
    }
}
