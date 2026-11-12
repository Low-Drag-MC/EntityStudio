package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>Rigid Body</b> — Unreal's node of the same name (doc 56 §18): a physics asset's bodies on the pose, the simulated
 * ones swinging. Unreal's categories in its order: Settings (the Sim Space Settings a closed group inside, as its struct
 * is), Collision Settings, then the shared Alpha and Performance; Override Physics Asset first, a pin when wired.
 */
@NodeAttribute(name = "es.node.rigid_body", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class RigidBodyEditorNode extends SkeletalControlEditorNode {

    private static final RigidBodySettings DEFAULTS = new RigidBodySettings();
    public static final String SETTINGS_CATEGORY = "es.rigid_body.category.settings";
    public static final String SIM_SPACE_GROUP = "es.rigid_body.category.sim_space";
    public static final String COLLISION_CATEGORY = "es.rigid_body.category.collision";

    static final List<String> SETTINGS_FIELDS = List.of(
            "defaultToSkeletalMeshPhysicsAsset",
            "useDefaultAsSimulated",
            "useOverrideWorldGravity",
            "overrideWorldGravity",
            "externalForce",
            "componentLinearAccScale",
            "componentLinearVelScale",
            "componentAppliedLinearAccClamp");
    static final List<String> SIM_SPACE_FIELDS = List.of(
            "simSpaceWorldAlpha",
            "simSpaceVelocityScaleZ",
            "simSpaceDampingAlpha",
            "simSpaceMaxLinearVelocity",
            "simSpaceMaxAngularVelocity",
            "simSpaceMaxLinearAcceleration",
            "simSpaceMaxAngularAcceleration",
            "simSpaceExternalLinearDrag",
            "simSpaceExternalLinearVelocity",
            "simSpaceExternalAngularVelocity");
    static final List<String> SETTINGS_AFTER_FIELDS = List.of(
            "baseBoneRef",
            "simulationSpace",
            "transferBoneVelocities",
            "freezeIncomingPoseOnStart",
            "clampLinearTranslationLimitToRefPose",
            "worldSpaceMinimumScale",
            "evaluationResetTime",
            "simulationTiming");
    static final List<String> COLLISION_FIELDS = List.of(
            "enableWorldGeometry", "cachedBoundsScale", "forceDisableCollisionBetweenConstraintBodies", "allowCCD");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return NodeTypeIds.RIGID_BODY;
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        // Unreal's OverridePhysicsAsset: empty is the pose source's (Default To Skeletal Mesh Physics Asset)
        PinnableOptions.define(
                context,
                "overridePhysicsAsset",
                TypeHandles.STRING,
                "",
                Codec.STRING,
                Component.translatable("es.rigid_body.override_physics_asset"),
                false,
                (get, set) -> IConfigurable.create(group -> group.addConfigurator(new AssetRefConfigurator<>(
                        "",
                        get,
                        set,
                        PhysicsAssetResource.INSTANCE,
                        PhysicsAsset.class,
                        ref -> PhysicsAssetResource.INSTANCE.getIcon()))));
        for (String field : settingsFields()) {
            rows.defineOptions(context, field);
        }
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(context, "settingsCategory", SETTINGS_CATEGORY, () -> {
            ConfiguratorGroup group = rows.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS);
            group.addConfigurator(rows.group(SIM_SPACE_GROUP, true, SIM_SPACE_FIELDS));
            for (String field : SETTINGS_AFTER_FIELDS) {
                group.addConfigurator(rows.row(field));
            }
            return group;
        });
        rows.category(
                context,
                "collisionCategory",
                COLLISION_CATEGORY,
                () -> rows.group(COLLISION_CATEGORY, false, COLLISION_FIELDS));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        PinnableOptions.definePort(
                context,
                this,
                "overridePhysicsAsset",
                EsAssetTypeHandles.of(ESAssetKinds.PHYSICS_ASSET),
                "",
                Component.translatable("es.rigid_body.override_physics_asset"));
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(rows.optionIds(settingsFields()));
        ids.add("overridePhysicsAsset");
        return ids;
    }

    /** Every {@link RigidBodySettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(SETTINGS_FIELDS);
        fields.addAll(SIM_SPACE_FIELDS);
        fields.addAll(SETTINGS_AFTER_FIELDS);
        fields.addAll(COLLISION_FIELDS);
        return fields;
    }

    @Override
    public List<BoneRef> boneReferences() {
        return List.of(new BoneRef("baseBoneRef", "es.rigid_body.base_bone", boneOption("baseBoneRef")));
    }
}
