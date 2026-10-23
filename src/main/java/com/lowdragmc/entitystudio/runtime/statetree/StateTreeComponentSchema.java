package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>The tree a {@code state_tree} component runs</b> — Unreal's {@code UStateTreeComponentSchema}
 * ({@code StateTreeComponentSchema.h}, {@code .cpp}): the one context is the entity the component is on, of the class the
 * asset says ({@code ContextActorClass}, which lets bindings reach that class's fields); any node kind is allowed; it may
 * sleep between ticks unless the asset says not ({@code ScheduledTickPolicy}). Doc 52 §2.2: there is no separate AI schema —
 * what Unreal's AI schema adds as context (the controller) a node asks for as external data (the {@code ai_controller}).
 */
public class StateTreeComponentSchema extends StateTreeSchema {

    /** Unreal's {@code EStateTreeComponentSchemaScheduledTickPolicy}. */
    public enum ScheduledTickPolicy {
        /** Unreal reads {@code StateTree.Component.DefaultScheduledTickAllowed}, true by default — allowed here. */
        DEFAULT,
        ALLOWED,
        DENIED
    }

    /** The context's name — what a binding to the owner shows. */
    public static final String OWNER = "Owner";

    /**
     * The class the tree expects its owner to be — Unreal's {@code ContextActorClass}; a body of another class does not run
     * it ({@code StateTreeComponentSchema.cpp:155-187}). Its full Java name.
     */
    @Configurable(name = "es.state_tree.schema.owner_class", tips = "es.state_tree.schema.owner_class.tips")
    public String ownerClass = Entity.class.getName();

    @Configurable(name = "es.state_tree.schema.scheduled_tick_policy",
            tips = "es.state_tree.schema.scheduled_tick_policy.tips")
    public ScheduledTickPolicy scheduledTickPolicy = ScheduledTickPolicy.DEFAULT;

    @Nullable
    private transient Class<? extends Entity> resolvedOwnerClass;
    @Nullable
    private transient String resolvedFrom;
    @Nullable
    private transient List<ContextDataDesc> context;

    /** {@link #ownerClass} as a class — {@code Entity} when it names none (Unreal's {@code PostLoad}, :82-86). */
    public Class<? extends Entity> ownerClass() {
        if (resolvedOwnerClass == null || !ownerClass.equals(resolvedFrom)) {
            resolvedOwnerClass = entityClass(ownerClass);
            resolvedFrom = ownerClass;
            context = null;
        }
        return resolvedOwnerClass;
    }

    @Override
    public List<ContextDataDesc> contextData() {
        Class<? extends Entity> owner = ownerClass();
        if (context == null) {
            context = List.of(new ContextDataDesc(OWNER, owner));
        }
        return context;
    }

    /** {@code StateTreeComponentSchema.cpp:58-70}. */
    @Override
    public boolean isScheduledTickAllowed() {
        return scheduledTickPolicy != ScheduledTickPolicy.DENIED;
    }

    /**
     * State and Group only for now: a Linked Asset state does not run yet, and the editor does not yet keep a Linked state's
     * parameters its subtree's (doc 52 §4.19 — the cut that brings both allows them); Unreal's component schema allows every
     * type.
     */
    @Override
    public boolean isStateTypeAllowed(com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType type) {
        return type == com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType.STATE
                || type == com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType.GROUP;
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Entity> entityClass(String name) {
        try {
            Class<?> type = Class.forName(name, false, StateTreeComponentSchema.class.getClassLoader());
            if (Entity.class.isAssignableFrom(type)) {
                return (Class<? extends Entity>) type;
            }
        } catch (ClassNotFoundException | LinkageError ignored) {
            // a class this build does not have: the base, as Unreal's null class reads as AActor
        }
        return Entity.class;
    }
}
