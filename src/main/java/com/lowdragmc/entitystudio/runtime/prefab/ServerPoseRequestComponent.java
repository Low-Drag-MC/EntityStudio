package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * While this component runs, the server poses the entity's body as its montages play — whatever the body's Animation
 * Blueprint says itself ({@link ServerPoseEvaluation}), and back to that when it comes off. For a prefab worn beside the
 * body whose own volumes ride the body's bones on the server: a shield on the arm that has to stop a blow, a hurt box on
 * the head.
 *
 * <p>An attack or collision window over a volume a pose carries asks for itself, for exactly as long as it is open; this
 * is for what needs the bones all the time the prefab is worn.
 *
 * <p>The blueprint is the one a montage or an ability on this entity finds ({@code ESEntityRuntime.find}), as an
 * {@link AnimLayerOverlayComponent}'s is, and it counts these itself: a weapon's tree can be built before the body's.
 * Several of them, on several prefabs, are one request each; the body stops posing when the last is gone and nothing
 * else holds it.
 *
 * @implNote Unreal's equipment code setting the mesh's {@code VisibilityBasedAnimTickOption} on equip and back on
 *           unequip — which a second piece of equipment doing the same overwrites, and the first one off switches off
 *           under the second.
 */
public class ServerPoseRequestComponent extends ESComponent {

    public static final String TYPE = "server_pose_request";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        AnimationBlueprintComponent.wornChanged(this);
    }

    @Override
    public void onDisable() {
        AnimationBlueprintComponent.wornChanged(this);
        super.onDisable();
    }
}
