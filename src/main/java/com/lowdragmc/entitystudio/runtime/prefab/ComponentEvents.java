package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import java.util.List;

/**
 * A component starting and stopping, told to whoever listens (doc 90): {@link ESComponent#onActivated} and
 * {@link ESComponent#onDeactivated} in Java, these two in a script.
 */
public final class ComponentEvents {

    private ComponentEvents() {}

    /**
     * A component on the script's object — or on the object named — started running: added to a running tree, its
     * tree built, switched on, its object or an ancestor switched on. One that starts before the script has begun
     * (already running when it starts listening, or starting while its tree is built) is told once, right after Begin
     * Play: a tree's components start one after another as it is built, and which of them came before the script would
     * otherwise decide which it hears.
     *
     * @implNote Unreal's {@code OnComponentActivated}, which a blueprint hears for every component auto-activated as
     *     its actor is spawned: the component-bound events are bound in {@code ExecuteConstruction}, before
     *     {@code InitializeComponents} activates them.
     */
    public static final ESEvent<ESComponent, ESComponent> ON_COMPONENT_ACTIVATED = event(
                    "es:component/activated", "es.event.component.activated")
            .subscriber(ESComponent::onActivated)
            .replay(
                    component -> component.isActive() ? List.of(component) : List.of(),
                    (component, told) -> component.isActive())
            .build();

    /**
     * A component on the script's object — or on the object named — stopped running because it, its object or an
     * ancestor was switched off. Not when it is removed or its tree destroyed.
     *
     * @implNote Unreal's {@code OnComponentDeactivated}.
     */
    public static final ESEvent<ESComponent, ESComponent> ON_COMPONENT_DEACTIVATED = event(
                    "es:component/deactivated", "es.event.component.deactivated")
            .subscriber(ESComponent::onDeactivated)
            .closes(ON_COMPONENT_ACTIVATED)
            .build();

    private static ESEvent.Builder<ESComponent, ESComponent> event(String id, String key) {
        return ESEvent.builder(id, key, ESComponent.class, ESComponent.class)
                .docs(key)
                .category("es.event.category.lifecycle")
                .providedBy("es.event.provider.component")
                .side(ESEvent.Side.BOTH)
                .locator(ESEventLocators.onObject(ESComponent.class))
                .param("component", ESComponent.class, "es.event.param.component", component -> component)
                .filter(
                        "componentType",
                        "es.event.filter.component_type",
                        EsScriptTypeHandles.COMPONENT_TYPE,
                        (type, component) -> type.equals(component.type()));
    }
}
