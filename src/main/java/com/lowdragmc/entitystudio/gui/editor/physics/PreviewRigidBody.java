package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.compile.SettingsOptions;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationTiming;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RigidBodyEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The Rigid Body node the physics asset editor's Simulate runs an RBAN asset in (doc 56 §33), UE's editor preview
 * instance's: its settings the ones the game runs the asset with — the node on this asset in the preview prefab's
 * animation blueprint — or, with none, UE's editor's: World Space, the node's defaults. The editor's own over them:
 * the asset is the one being edited, gravity the Simulate options', no level around to meet, stepped in the frame.
 */
final class PreviewRigidBody {

    private PreviewRigidBody() {}

    static RigidBodySettings settingsFor(PreviewSubject subject, @Nullable String assetRef) {
        RigidBodySettings settings = fromBlueprint(subject, assetRef);
        if (settings == null) {
            settings = new RigidBodySettings();
            settings.simulationSpace = RigidBodySimulationSpace.WorldSpace;
        }
        settings.defaultToSkeletalMeshPhysicsAsset = true;
        settings.useOverrideWorldGravity = false;
        settings.enableWorldGeometry = false;
        // the hand's tools reach the bodies between frames: no step of the node's runs then on another thread
        settings.simulationTiming = RigidBodySimulationTiming.Synchronous;
        return settings;
    }

    @Nullable
    private static RigidBodySettings fromBlueprint(PreviewSubject subject, @Nullable String assetRef) {
        if (assetRef == null
                || assetRef.isEmpty()
                || !(PreviewRig.poseSourceOf(subject) instanceof AnimationBlueprintComponent blueprint)) {
            return null;
        }
        CompoundTag ir = ESAssets.client().get(ESAssetKinds.BLUEPRINT_IR, blueprint.blueprintRef());
        IRNode node = ir == null
                ? null
                : find(
                        AnimGraphIRCodec.read(ir),
                        assetRef,
                        blueprint.physicsAssetRef().ref());
        if (node == null) {
            return null;
        }
        RigidBodySettings settings = new RigidBodySettings();
        SettingsOptions.read(node, "", settings);
        return settings;
    }

    /** The first Rigid Body node in {@code graph}, or a graph inside it, that simulates {@code assetRef}. */
    @Nullable
    private static IRNode find(IRGraph graph, String assetRef, String meshAsset) {
        for (IRNode node : graph.nodes()) {
            if (node.typeId().equals(NodeTypeIds.RIGID_BODY)) {
                String own = node.stringOption("overridePhysicsAsset", "");
                boolean mesh = node.boolOption("defaultToSkeletalMeshPhysicsAsset", true);
                if (own.equals(assetRef) || own.isEmpty() && mesh && meshAsset.equals(assetRef)) {
                    return node;
                }
            }
        }
        for (IRGraph nested : graph.nested().values()) {
            IRNode found = find(nested, assetRef, meshAsset);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** {@code settings} into a Rigid Body editor node's options, as its rows hold them. */
    static void write(RigidBodySettings settings, NodeModel node) {
        for (String name : RigidBodyEditorNode.settingsFields()) {
            Object value;
            try {
                value = RigidBodySettings.class.getField(name).get(settings);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("no Rigid Body setting " + name, e);
            }
            if (value instanceof Enum<?> constant) {
                value = constant.name();
            } else if (value instanceof Vector3f vector) {
                value = new Vector3f(vector);
            }
            GraphAuthoring.setOption(node, name, value);
        }
    }
}
