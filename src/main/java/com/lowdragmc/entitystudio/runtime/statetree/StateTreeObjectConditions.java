package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The object conditions every tree has</b> — Unreal's {@code StateTreeObjectConditions} ({@code Conditions/StateTreeObjectConditions.h},
 * {@code .cpp}): an object is there, two objects are the same one, an object is of a class; each {@code ^ invert}. The
 * objects are bound — nothing saved can point at one.
 */
public final class StateTreeObjectConditions {

    private StateTreeObjectConditions() {}

    /**
     * Unreal's {@code IsValid(UObject*)}: something, and not on its way out — a body not removed from its world, a component
     * or object not destroyed (Unreal's garbage flag).
     */
    public static boolean isValid(@Nullable Object object) {
        if (object == null) {
            return false;
        }
        if (object instanceof Entity entity) {
            return !entity.isRemoved();
        }
        return !(object instanceof Destroyable destroyable) || !destroyable.isDestroyed();
    }

    /** Unreal's {@code FStateTreeObjectIsValidCondition} — "Object Is Valid" ({@code .cpp:16-21}). */
    public static class IsValid extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            @Nullable
            public Object object;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            return isValid(context.getInstanceData(this, Data.class).object) ^ invert;
        }

        /** Unreal's ({@code .cpp:24-32}): {@code [Not] Is Object Valid} — the operands not shown. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            return description(invert, "es.state_tree.desc.object_is_valid");
        }
    }

    private static StateTreeText description(boolean invert, String key) {
        return StateTreeText.join(
                StateTreeDescriptions.invert(invert),
                StateTreeText.translatable(key).subdued());
    }

    /**
     * Unreal's {@code FStateTreeObjectEqualsCondition} — "Object Equals" ({@code .cpp:39-44}): the same object, or both none —
     * not asked whether either is still there.
     */
    public static class Equals extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            @Nullable
            public Object left;

            @Nullable
            public Object right;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return (data.left == data.right) ^ invert;
        }

        /** Unreal's ({@code .cpp:47-55}): {@code [Not] Is Object Equals}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            return description(invert, "es.state_tree.desc.object_equals");
        }
    }

    /**
     * Unreal's {@code FStateTreeObjectIsChildOfClassCondition} — "Object Class Is" ({@code .cpp:62-75}): an object of the class
     * or one under it; false with either missing, whether or not the object is still there.
     */
    public static class ClassIs extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            @Nullable
            public Object object;
            /** Unreal's {@code Class}: a Parameter, set in the asset or bound. */
            @Configurable(name = "es.state_tree.property.class")
            @Nullable
            public Class<?> type;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            boolean result = data.object != null && data.type != null && data.type.isInstance(data.object);
            return result ^ invert;
        }

        /** Unreal's ({@code .cpp:78-86}): {@code [Not] Is Child Of Class}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            return description(invert, "es.state_tree.desc.object_class_is");
        }
    }
}
