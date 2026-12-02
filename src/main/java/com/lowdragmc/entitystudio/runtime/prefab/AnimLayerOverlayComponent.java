package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * While this component runs, the entity's Animation Blueprint takes this blueprint's layers: a weapon or a stance worn
 * as its own prefab beside the body, changing how the body moves without replacing it. Taken off with the prefab.
 *
 * <p>The blueprint it goes into is the one a montage or an ability on this entity finds ({@code ESEntityRuntime.find}).
 * Two overlays implementing the same layer: the one on the later mount runs it, and taking that mount off hands the
 * layer back. Prefabs meant to be worn together keep to different layers; one meant to replace another goes on the
 * same mount, as a held item replaces the last.
 *
 * <p>Nothing is pushed into the blueprint: the blueprint gathers these itself
 * ({@code AnimationBlueprintComponent.gatherOverlayComponents}), on every side that has the mount, whatever order the
 * mounts arrive in. A server runs no graph, so there it is only listed ({@code linkedLayerRefs}), never linked. Which
 * blueprint, and whether it is switched on, the server sends while Replicates is on, which it is unless unticked:
 * changed there while it is worn, the clients follow. Neither is saved — the prefab says what it is when it loads.
 *
 * @implNote Unreal's equipment linking its layers on equip ({@code LinkAnimClassLayers}) and unlinking on unequip,
 *           as a component of the prefab that is the equipment.
 */
public class AnimLayerOverlayComponent extends ESComponent {

    public static final String TYPE = "anim_layer_overlay";

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(AnimLayerOverlayComponent.class)
                .utf(
                        "blueprint",
                        ESStateField.OPT_IN,
                        AnimLayerOverlayComponent::blueprintRef,
                        AnimLayerOverlayComponent::setBlueprintRef);
    }

    /** A weapon the server swaps or switches off has to change on every client, or its holder's pose is wrong there. */
    @Override
    public boolean replicatesByDefault() {
        return true;
    }

    @Configurable(name = "es.anim_layer_overlay.blueprint", tips = "es.anim_layer_overlay.blueprint.tip")
    @ESAssetRef(ESAssetKinds.BLUEPRINT_ID)
    private AssetRef blueprint = AssetRef.EMPTY;

    @Override
    public String type() {
        return TYPE;
    }

    public String blueprintRef() {
        return blueprint.ref();
    }

    public void setBlueprintRef(String ref) {
        setBlueprint(AssetRef.of(ref));
    }

    @ConfigSetter(field = "blueprint")
    public void setBlueprint(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (!next.equals(blueprint)) {
            blueprint = next;
            markStateDirty();
            AnimationBlueprintComponent.overlaysChanged(this);
        }
    }

    @Override
    public void onEnable() {
        super.onEnable();
        AnimationBlueprintComponent.overlaysChanged(this);
    }

    @Override
    public void onDisable() {
        AnimationBlueprintComponent.overlaysChanged(this);
        super.onDisable();
    }
}
