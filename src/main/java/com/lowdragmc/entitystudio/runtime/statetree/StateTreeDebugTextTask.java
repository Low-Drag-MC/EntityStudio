package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Debug Text</b> — Unreal's {@code FStateTreeDebugTextTask} ({@code Tasks/StateTreeDebugTextTask.h/.cpp}): while its state
 * is active, its text is drawn in the world — Text, and Bindable Text, which a binding can fill — at Offset from where the
 * Reference Actor stood as the state was entered, or at Offset itself with none. Drawn as Unreal's {@code DrawDebugString}
 * is ({@link DebugDraw#string}): for whoever plays where the tree runs — in a game they host, not from a dedicated server.
 * Leaving the state takes the strings of that actor away — with none, every string drawn at a place in the world, as
 * Unreal's empty {@code DrawDebugString} does.
 *
 * <p>It never ticks, reads its inputs as it enters, and is never what finishes its state (Unreal's {@code bConsideredForCompletion}
 * off).
 */
public class StateTreeDebugTextTask extends StateTreeTaskBase {

    /** What is shown — Unreal's node property {@code Text}. */
    @Configurable(name = "es.state_tree.property.text")
    public String text = "";
    /** Unreal's {@code TextColor}, white. */
    @Configurable(name = "es.state_tree.property.text_color")
    @ConfigColor
    public int textColor = 0xFFFFFFFF;
    /** Unreal's {@code FontScale}. */
    @Configurable(name = "es.state_tree.property.font_scale")
    @ConfigNumber(range = {0, Float.MAX_VALUE})
    public float fontScale = 1.0f;
    /** From the Reference Actor, or in the world with none — Unreal's {@code Offset}. */
    @Configurable(name = "es.state_tree.property.offset")
    public Vec3 offset = Vec3.ZERO;

    public static class Data {
        @Configurable(name = "es.state_tree.property.enabled")
        public boolean enabled = true;
        /** The body the text stands by — Unreal's {@code ReferenceActor}, an Input that may stay unbound. */
        @StateTreeProperty(value = StateTreeProperty.Usage.INPUT, optional = true)
        @Nullable
        public Entity referenceActor;
        /** Text a binding can fill — Unreal's {@code BindableText}. */
        @Configurable(name = "es.state_tree.property.bindable_text")
        public String bindableText = "";
    }

    /** {@code StateTreeDebugTextTask.cpp:12-23}. */
    public StateTreeDebugTextTask() {
        shouldCallTick = false;
        shouldCopyBoundPropertiesOnTick = false;
        // the reference actor and Enabled as they were entered: what Exit State takes away is what was drawn
        shouldCopyBoundPropertiesOnExitState = false;
        consideredForCompletion = false;
        canEditConsideredForCompletion = false;
    }

    @Override
    public Class<?> getInstanceDataType() {
        return Data.class;
    }

    /**
     * Unreal's ({@code StateTreeDebugTextTask.cpp:106-116}): {@code Debug Text "Text"} — the node's Text only, Bindable Text
     * left out as Unreal leaves it.
     */
    @Override
    public StateTreeText getDescription(DescriptionContext context) {
        return StateTreeText.join(
                StateTreeText.translatable("es.state_tree.desc.debug_text").bold(),
                StateTreeText.literal(" \"" + text + "\""));
    }

    @Override
    public String getIconName() {
        return ICON_TEXT;
    }

    /** {@code StateTreeDebugTextTask.cpp:25-58}. */
    @Override
    public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        Data data = context.getInstanceData(this, Data.class);
        if (!data.enabled) {
            return StateTreeRunStatus.RUNNING;
        }
        Level level = world(context, data);
        if (level == null) {
            return StateTreeRunStatus.FAILED;
        }
        if (!text.isEmpty()) {
            DebugDraw.string(level, offset, text, data.referenceActor, textColor, -1f, true, fontScale);
        }
        if (!data.bindableText.isEmpty()) {
            DebugDraw.string(level, offset, data.bindableText, data.referenceActor, textColor, -1f, true, fontScale);
        }
        return StateTreeRunStatus.RUNNING;
    }

    /** {@code StateTreeDebugTextTask.cpp:60-84}: an empty string takes the actor's strings away. */
    @Override
    public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        Data data = context.getInstanceData(this, Data.class);
        if (!data.enabled) {
            return;
        }
        Level level = world(context, data);
        if (level != null) {
            DebugDraw.string(level, offset, "", data.referenceActor, textColor, -1f, true, fontScale);
        }
    }

    /** The tree's world — its owner's — else the reference actor's. */
    @Nullable
    private static Level world(StateTreeExecutionContext context, Data data) {
        if (context.getOwner() instanceof Entity owner) {
            return owner.level();
        }
        return data.referenceActor == null ? null : data.referenceActor.level();
    }
}
