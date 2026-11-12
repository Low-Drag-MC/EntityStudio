package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Says each time an attribute of a body moves</b>, from any script — Unreal's {@code UAbilityAsync_WaitAttributeChanged}
 * ({@code AbilityAsync_WaitAttributeChanged.cpp}): its <b>current</b> value, with what it was, every time until ended or
 * the first with {@code onlyTriggerOnce}. Nothing as it starts.
 *
 * <p>⚠️ Not Unreal's: a value set to what it already was says nothing here, where Unreal's attribute change delegate
 * broadcasts every update ({@code GameplayEffect.cpp:3945-3983}) — our attributes tell only a change. Once is once: a chain
 * that moves it again inside the broadcast reaches an action already answered.
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitAttributeChanged extends AbilityAsync {

    /**
     * What {@link #changed} hands over — Unreal's {@code FAsyncWaitAttributeChangedDelegate}.
     *
     * @param attribute the attribute that moved
     * @param newValue  its current value now
     * @param oldValue  its current value before
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_async")
    public record Changed(
            @ScriptProperty AttributeRef attribute, @ScriptProperty float newValue, @ScriptProperty float oldValue) {}

    /** The attribute moved. */
    @ScriptDelegate
    public final MulticastDelegate<Changed> changed = new MulticastDelegate<>();

    private final AttributeRef attribute;
    private final boolean onlyTriggerOnce;

    @Nullable
    private AttributeContainer.Listener listener;

    private boolean answered;

    private AbilityAsyncWaitAttributeChanged(
            ScriptTaskHost host,
            @Nullable Entity targetActor,
            @Nullable AttributeRef attribute,
            boolean onlyTriggerOnce) {
        super(host, targetActor);
        this.attribute = attribute == null ? AttributeRef.EMPTY : attribute;
        this.onlyTriggerOnce = onlyTriggerOnce;
    }

    /**
     * Says each time an attribute of a body moves — Unreal's {@code WaitForAttributeChanged}.
     *
     * @param host            the run holding it
     * @param targetActor     the body to watch; unwired, the script's own
     * @param attribute       the attribute
     * @param onlyTriggerOnce stop after the first
     * @return the action
     */
    @ScriptCallable(keywords = {"wait attribute changed", "attribute changed"})
    public static AbilityAsyncWaitAttributeChanged waitForAttributeChanged(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            AttributeRef attribute,
            boolean onlyTriggerOnce) {
        return new AbilityAsyncWaitAttributeChanged(host, targetActor, attribute, onlyTriggerOnce);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = getAbilitySystemComponent();
        if (system == null) {
            endAction();
            return;
        }
        if (attribute.isEmpty()) {
            // Unreal says nothing — an author who forgot the attribute hears it here; what follows is still Unreal's
            WarnOnce.warn(
                    "ability-async-no-attribute",
                    "[es] Wait For Attribute Changed was given no attribute, so it " + "watches nothing");
        }
        String id = attribute.id();
        listener = (owner, def, oldValue, newValue) -> {
            if (def != null && id.equals(def.id())) {
                heard(oldValue, newValue);
            }
        };
        system.attributes().addListener(listener);
    }

    /** Unreal's {@code OnAttributeChanged} ({@code :35-49}). */
    private void heard(float oldValue, float newValue) {
        if (!shouldBroadcastDelegates()) {
            endAction();
            return;
        }
        if (answered && onlyTriggerOnce) {
            return;
        }
        answered = true;
        changed.broadcast(new Changed(attribute, newValue, oldValue));
        if (onlyTriggerOnce) {
            endAction();
        }
    }

    @Override
    protected void unbind(AbilitySystemComponent system) {
        if (listener != null) {
            system.attributes().removeListener(listener);
            listener = null;
        }
    }
}
