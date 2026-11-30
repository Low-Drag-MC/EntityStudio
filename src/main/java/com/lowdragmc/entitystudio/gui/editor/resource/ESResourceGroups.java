package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.ResourceGroup;

/**
 * The groups the prefab editor's Resources panel shows EntityStudio's asset types under: one tab each, wearing the
 * icon of the type last picked in it and opening a panel that lists them all. Which types go in which is the
 * project's ({@code ESPrefabProject#createResources}), so another editor can group the same types its own way.
 */
public final class ESResourceGroups {

    public static final ResourceGroup SKELETON = ResourceGroup.of("es:skeleton", "es.resource_group.skeleton");
    public static final ResourceGroup ANIMATION = ResourceGroup.of("es:animation", "es.resource_group.animation");
    public static final ResourceGroup PHYSICS = ResourceGroup.of("es:physics", "es.resource_group.physics");
    public static final ResourceGroup GAS = ResourceGroup.of("es:gas", "es.resource_group.gas");
    public static final ResourceGroup INPUT = ResourceGroup.of("es:input", "es.resource_group.input");
    public static final ResourceGroup AI = ResourceGroup.of("es:ai", "es.resource_group.ai");
    public static final ResourceGroup SCRIPT = ResourceGroup.of("es:script", "es.resource_group.script");

    private ESResourceGroups() {}
}
