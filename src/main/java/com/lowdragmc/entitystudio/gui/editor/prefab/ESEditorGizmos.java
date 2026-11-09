package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;

/**
 * Which component types have something to show the author in the viewport — drawn in the scene
 * ({@link ComponentGizmos}) or put over it ({@link ComponentOverlays}).
 *
 * <p>{@code ESClientComponents} for the editor — and a <b>separate</b> class for the reason
 * {@link IComponentGizmo} gives: {@code client/prefab} may not name anything under {@code gui}, so
 * the registration of an editor-only drawing cannot live beside the in-game one. Installed from
 * {@code ESClientRuntime}, next to the other editor-layer bridges.
 *
 * <p>Most types are absent on purpose. A gizmo is for a component with <b>nothing else to look
 * at</b> — a camera, a trigger volume, a spawn point — or for numbers on one that do: a mesh renderer
 * draws itself, and not the box it is culled by.
 */
public final class ESEditorGizmos {

    private static boolean registered;

    private ESEditorGizmos() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // ⚠️ By type object rather than by string, like the drawers: registering against an
        // unregistered id throws here instead of being filed under a name nothing looks up.
        ComponentGizmos.register(ESComponents.of(CameraComponent.TYPE),
                CameraGizmo.KIND, new CameraGizmo());
        ComponentGizmos.register(ESComponents.of(SpringArmComponent.TYPE),
                SpringArmGizmo.KIND, new SpringArmGizmo());
        // and what a camera sees, over the viewport while it is selected
        ComponentOverlays.register(ESComponents.of(CameraComponent.TYPE),
                CameraOverlay.KIND, new CameraOverlay());
        // The one component that IS a shape and draws nothing on its own.
        ComponentGizmos.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.TYPE),
                ColliderGizmo.KIND, new ColliderGizmo());
        // ⚠️ The gizmo is the whole of authoring an Anim Dynamics chain: a cone angle and a damping mean
        // nothing typed into a box, and the only way anyone tunes them is watching the tail move.
        // Registered against the BLUEPRINT, because an Anim Dynamics chain is a node in its graph — the same
        // way Unreal's picture belongs to UAnimGraphNode_AnimDynamics and is drawn over Persona's rig.
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                AnimDynamicsGizmo.KIND, new AnimDynamicsGizmo());
        // and a Rigid Body node's bodies, where its simulation has them (doc 56 §18)
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                RigidBodyGizmo.KIND, new RigidBodyGizmo());
        // ⚠️ A World UI does draw itself, and still has nothing to look at for what its settings
        // mean: its size is interface pixels over Pixels Per Block, its place an alignment, and a
        // mostly transparent canvas shows only the part the interface filled in.
        ComponentGizmos.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent.TYPE),
                WorldUIGizmo.KIND, new WorldUIGizmo());
        // a body's box per stance and a renderer's culling: numbers that mean nothing until they are drawn, each the
        // one the Inspector has the author working on (doc 62 §7)
        ComponentGizmos.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent.TYPE),
                BodyShapeGizmo.KIND, new BodyShapeGizmo());
        RendererBoundsGizmo bounds = new RendererBoundsGizmo();
        for (String renderer : new String[]{"mesh_renderer", "skinned_mesh_renderer",
                com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent.TYPE,
                com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent.TYPE,
                com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent.TYPE,
                com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent.TYPE,
                com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.TYPE}) {
            ComponentGizmos.register(ESComponents.of(renderer), RendererBoundsGizmo.KIND, bounds);
        }
        // the bones the blueprint's Observe Bone nodes are watching — the same registration, for
        // the same reason: a skeletal control is a node in the graph, drawn over the previewed rig
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                ObserveBoneGizmo.KIND, new ObserveBoneGizmo());
        // and what the IK nodes solved — the limb triangle, the legs and their goals
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                TwoBoneIKGizmo.KIND, new TwoBoneIKGizmo());
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                LegIKGizmo.KIND, new LegIKGizmo());
        // the two point-reaching chain solvers share one drawing, in two colours
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                "es.gizmo.fabrik", new ChainSolverGizmo<>("es.gizmo.fabrik",
                        com.lowdragmc.entitystudio.core.animgraph.nodes.FabrikNode.class,
                        (node, instance) -> node.bound(instance), 0xFF8CFF5A));
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                "es.gizmo.ccdik", new ChainSolverGizmo<>("es.gizmo.ccdik",
                        com.lowdragmc.entitystudio.core.animgraph.nodes.CcdIkNode.class,
                        (node, instance) -> node.bound(instance), 0xFF5AC8FF));
        // ⚠️ Not optional, this one: a Spline IK's curve IS the thing being authored, and a handle
        // dragged with no curve drawn is a number typed blind.
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                SplineIkGizmo.KIND, new SplineIkGizmo());
        // and where Foot Placement put each foot, on which plant plane, planted or not
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                FootPlacementGizmo.KIND, new FootPlacementGizmo());
        // and what a Look At is looking at
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                LookAtGizmo.KIND, new LookAtGizmo());
        // and the three directions an Orientation Warp is arguing about
        ComponentGizmos.register(
                ESComponents.of(
                        com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.TYPE),
                OrientationWarpingGizmo.KIND, new OrientationWarpingGizmo());
    }
}
