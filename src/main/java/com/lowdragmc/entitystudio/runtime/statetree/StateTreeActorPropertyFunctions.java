package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The property functions on a body</b> — Unreal's {@code GameplayStateTreeModule/Private/PropertyFunctions/
 * StateTreeActorPropertyFunctions}: Get Actor Location.
 */
public final class StateTreeActorPropertyFunctions {

    private StateTreeActorPropertyFunctions() {
    }

    /** Unreal's {@code FStateTreeGetActorLocationPropertyFunctionInstanceData}. */
    public static class GetActorLocationData {
        /** The body — bound: nothing saved can point at one. */
        @Configurable(name = "es.state_tree.property.input", persisted = false)
        @Nullable
        public Entity input;
        @Configurable(name = "es.state_tree.property.output")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public Vec3 output = Vec3.ZERO;
    }

    /**
     * Unreal's {@code FStateTreeGetActorLocationPropertyFunction}: where a body is — its position, as every "actor location"
     * of ours is (Unreal's {@code GetActorLocation}) — and the level's zero for none.
     */
    public static class GetActorLocation extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return GetActorLocationData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            GetActorLocationData data = context.getInstanceData(this, GetActorLocationData.class);
            data.output = data.input != null ? data.input.position() : Vec3.ZERO;
        }

        /** {@code StateTreeActorPropertyFunctions.cpp:20-23}: {@code GetActorLocation(Input)}, "None" for no body. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            return StateTreeDescriptions.singleParamFunction(
                    StateTreeText.translatable("es.state_tree.desc.get_actor_location"),
                    StateTreeDescriptions.boundOr(context, "input",
                            () -> StateTreeText.translatable("es.state_tree.desc.none")));
        }
    }
}
