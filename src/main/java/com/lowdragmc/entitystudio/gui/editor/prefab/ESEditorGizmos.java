package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CcdIkNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FabrikNode;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;

/**
 * Which component types have something to show the author in the viewport: drawn in the scene
 * ({@link ComponentGizmos}) or put over it ({@link ComponentOverlays}).
 *
 * <p>{@code ESClientComponents} for the editor, and a separate class for the reason {@link IComponentGizmo} gives:
 * {@code client/prefab} may not name anything under {@code gui}, so an editor-only drawing cannot be registered
 * beside the in-game one. Installed from {@code ESClientRuntime}, next to the other editor-layer bridges.
 *
 * <p>Most types are absent on purpose. A gizmo is for a component with nothing else to look at (a camera, a trigger
 * volume, a spawn point), or for numbers on one that does: a mesh renderer draws itself, and not the box it is culled
 * by.
 */
public final class ESEditorGizmos {

    private static boolean registered;

    private ESEditorGizmos() {}

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // By type object rather than by string, like the drawers: registering against an unregistered id throws here
        // instead of being filed under a name nothing looks up.
        ComponentGizmos.register(ESComponents.of(CameraComponent.TYPE), CameraGizmo.KIND, new CameraGizmo());
        ComponentGizmos.register(ESComponents.of(SpringArmComponent.TYPE), SpringArmGizmo.KIND, new SpringArmGizmo());
        ComponentGizmos.register(ESComponents.of(LightComponent.TYPE), LightGizmo.KIND, new LightGizmo());
        ComponentGizmos.register(
                ESComponents.of(WindSourceComponent.TYPE), WindSourceGizmo.KIND, new WindSourceGizmo());
        ComponentGizmos.register(
                ESComponents.of(BlobShadowComponent.TYPE), BlobShadowGizmo.KIND, new BlobShadowGizmo());
        // and what a camera sees, over the viewport while it is selected
        ComponentOverlays.register(ESComponents.of(CameraComponent.TYPE), CameraOverlay.KIND, new CameraOverlay());
        // the one component that is a shape and draws nothing on its own
        ComponentGizmos.register(ESComponents.of(ColliderComponent.TYPE), ColliderGizmo.KIND, new ColliderGizmo());
        // against the blueprint, because an Anim Dynamics chain is a node in its graph (see AnimDynamicsGizmo)
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), AnimDynamicsGizmo.KIND, new AnimDynamicsGizmo());
        // and a Rigid Body node's bodies, where its simulation has them (doc 56 §18)
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), RigidBodyGizmo.KIND, new RigidBodyGizmo());
        // A World UI draws itself and still shows nothing of what its settings mean: its size is interface pixels
        // over Pixels Per Block, its place an alignment, and a mostly transparent canvas shows only what was filled in.
        ComponentGizmos.register(ESComponents.of(WorldUIComponent.TYPE), WorldUIGizmo.KIND, new WorldUIGizmo());
        ComponentGizmos.register(ESComponents.of(BodyShapeComponent.TYPE), BodyShapeGizmo.KIND, new BodyShapeGizmo());
        RendererBoundsGizmo bounds = new RendererBoundsGizmo();
        for (String renderer : new String[] {
            "mesh_renderer",
            "skinned_mesh_renderer",
            BlockRendererComponent.TYPE,
            ItemRendererComponent.TYPE,
            InventoryRendererComponent.TYPE,
            WorldUIComponent.TYPE,
            PhotonFxPlayerComponent.TYPE
        }) {
            ComponentGizmos.register(ESComponents.of(renderer), RendererBoundsGizmo.KIND, bounds);
        }
        // the bones the blueprint's Observe Bone nodes are watching: on the blueprint for the same reason, a
        // skeletal control is a node in the graph, drawn over the previewed rig
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), ObserveBoneGizmo.KIND, new ObserveBoneGizmo());
        // and what the IK nodes solved: the limb triangle, the legs and their goals
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), TwoBoneIKGizmo.KIND, new TwoBoneIKGizmo());
        ComponentGizmos.register(ESComponents.of(AnimationBlueprintComponent.TYPE), LegIKGizmo.KIND, new LegIKGizmo());
        // the two point-reaching chain solvers share one drawing, in two colours
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE),
                "es.gizmo.fabrik",
                new ChainSolverGizmo<>(
                        "es.gizmo.fabrik", FabrikNode.class, (node, instance) -> node.bound(instance), 0xFF8CFF5A));
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE),
                "es.gizmo.ccdik",
                new ChainSolverGizmo<>(
                        "es.gizmo.ccdik", CcdIkNode.class, (node, instance) -> node.bound(instance), 0xFF5AC8FF));
        // a Spline IK's curve is the thing being authored (see SplineIkGizmo)
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), SplineIkGizmo.KIND, new SplineIkGizmo());
        // and where Foot Placement put each foot, on which plant plane, planted or not
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), FootPlacementGizmo.KIND, new FootPlacementGizmo());
        // and what a Look At is looking at
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE), LookAtGizmo.KIND, new LookAtGizmo());
        // and the three directions an Orientation Warp is arguing about
        ComponentGizmos.register(
                ESComponents.of(AnimationBlueprintComponent.TYPE),
                OrientationWarpingGizmo.KIND,
                new OrientationWarpingGizmo());
    }
}
