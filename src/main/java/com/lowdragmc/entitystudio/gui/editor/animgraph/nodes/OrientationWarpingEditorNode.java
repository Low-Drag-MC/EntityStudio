package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.OrientationWarpingSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

/**
 * <b>Orientation Warping</b> — Unreal's node of the same name: the lower body turned onto the
 * direction the body is travelling while the spine is turned back, so one forward run strafes in
 * every direction with the chest still facing where the character looks.
 *
 * <p>The two bone lists are row lists like every other list on these nodes, each row a bone an
 * author can drag in from the Skeleton panel.
 */
@NodeAttribute(name = "es.node.orientation_warping", group = "pose/skeletal_control", graphTypes = AnimGraph.class)
public class OrientationWarpingEditorNode extends SkeletalControlEditorNode {

    private static final OrientationWarpingSettings DEFAULTS = new OrientationWarpingSettings();
    public static final String SETTINGS_CATEGORY = "es.orientation_warping.category.settings";
    public static final String SPINE_CATEGORY = "es.orientation_warping.category.spine";
    public static final String FEET_CATEGORY = "es.orientation_warping.category.feet";
    public static final String INTERP_CATEGORY = "es.orientation_warping.category.interpolation";
    public static final String EXPERIMENTAL_CATEGORY = "es.orientation_warping.category.experimental";

    static final List<String> SETTINGS_FIELDS = List.of(
            "mode",
            "rotationAxis",
            "rootBone",
            "ikFootRootBone",
            "distributedBoneOrientationAlpha",
            "minRootMotionSpeedThreshold",
            "locomotionAngleDeltaThreshold");
    static final List<String> INTERP_FIELDS = List.of(
            "rotationInterpSpeed",
            "maxCorrectionDegrees",
            "counterCompensateInterpolationByRootMotion",
            "counterCompensateInterpSpeed",
            "maxRootMotionDeltaToCompensateDegrees");
    static final List<String> EXPERIMENTAL_FIELDS =
            List.of("targetTime", "scaleByGlobalBlendWeight", "useManualRootMotionVelocity");

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);
    private final RowListOption<WarpBoneRow> spineRows =
            new RowListOption<>(this, "spineBones", WarpBoneRow::parse, WarpBoneRow::write);
    private final RowListOption<WarpBoneRow> footRows =
            new RowListOption<>(this, "ikFootBones", WarpBoneRow::parse, WarpBoneRow::write);

    @Override
    public String irTypeId() {
        return NodeTypeIds.ORIENTATION_WARPING;
    }

    /**
     * The settings fields that are ordinary scalar rows.
     *
     * <p>⚠️ Separate from {@link #settingsFields()}, which the guard test reads: {@code spineBones}
     * and {@code ikFootBones} are settings fields too, but they are row lists with an editor of
     * their own. Defining them through {@link SettingsRows} as well would declare the same option
     * twice.
     */
    private static List<String> scalarFields() {
        List<String> fields = new ArrayList<>(SETTINGS_FIELDS);
        fields.addAll(INTERP_FIELDS);
        fields.addAll(EXPERIMENTAL_FIELDS);
        return fields;
    }

    @Override
    protected void defineOwnOptions(IOptionDefinitionContext context) {
        for (String field : scalarFields()) {
            rows.defineOptions(context, field);
        }
        for (String id : List.of("spineBones", "ikFootBones")) {
            context.addOption(id, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.orientation_warping." + id))
                    .withDefaultValue("")
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
        }
        // Unreal's CurrentAnimAsset, which its own graph wires by hand. What it is for is the
        // look-ahead (targetTime), and a node without one still warps — it just cannot see past the
        // frame it is on. ⚠️ It needs a row of its own: an option with neither a pin nor a
        // configurator is one an author can never set, and targetTime, preferFutureRootMotion and
        // the whole look-ahead branch are reachable only through it.
        //
        // A pin from the start, as Unreal's is (PinShownByDefault): the clip a warp looks ahead in
        // is usually whichever one is playing, which only the graph knows.
        PinnableOptions.define(
                context,
                "currentClip",
                TypeHandles.STRING,
                "",
                Codec.STRING,
                Component.translatable("es.orientation_warping.current_clip"),
                true,
                (get, set) ->
                        com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(group -> group.addConfigurator(
                                new com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator<>(
                                        "",
                                        get,
                                        set,
                                        com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE,
                                        com.lowdragmc.entitystudio.core.clip.Clip.class,
                                        ref -> com.lowdragmc.lowdraglib2.gui.texture.Icons.FILE))));
    }

    @Override
    protected void defineOwnCategories(IOptionDefinitionContext context) {
        rows.category(
                context,
                "settingsCategory",
                SETTINGS_CATEGORY,
                () -> rows.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS));
        rows.category(
                context,
                "spineCategory",
                SPINE_CATEGORY,
                () -> new RowListConfigurator<>(
                        SPINE_CATEGORY,
                        this::spineBones,
                        this::setSpineBones,
                        WarpBoneRow::new,
                        WarpBoneRow.class,
                        "es.orientation_warping.spine_bone",
                        row -> row.bone.name(),
                        this::previewSkeleton,
                        "es_orientation_warping_spine"));
        rows.category(
                context,
                "feetCategory",
                FEET_CATEGORY,
                () -> new RowListConfigurator<>(
                        FEET_CATEGORY,
                        this::ikFootBones,
                        this::setIkFootBones,
                        WarpBoneRow::new,
                        WarpBoneRow.class,
                        "es.orientation_warping.ik_foot_bone",
                        row -> row.bone.name(),
                        this::previewSkeleton,
                        "es_orientation_warping_foot"));
        rows.category(
                context, "interpCategory", INTERP_CATEGORY, () -> rows.group(INTERP_CATEGORY, true, INTERP_FIELDS));
        rows.category(
                context,
                "experimentalCategory",
                EXPERIMENTAL_CATEGORY,
                () -> rows.group(EXPERIMENTAL_CATEGORY, true, EXPERIMENTAL_FIELDS));
    }

    @Override
    protected void defineOwnPorts(IPortDefinitionContext context) {
        context.addInputPort("orientationAngle", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.orientation_angle"))
                .withDefaultValue(0f)
                .build();
        context.addInputPort("locomotionAngle", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.locomotion_angle"))
                .withDefaultValue(0f)
                .build();
        context.addInputPort("locomotionDirection", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.locomotion_direction"))
                .withDefaultValue(new Vector3f())
                .build();
        context.addInputPort("manualRootMotionVelocity", AnimTypeHandles.VECTOR)
                .withDisplayName(Component.translatable("es.node.port.manual_root_motion_velocity"))
                .withDefaultValue(new Vector3f())
                .build();
        PinnableOptions.definePort(
                context,
                this,
                "currentClip",
                com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP),
                "",
                Component.translatable("es.orientation_warping.current_clip"));
        context.addInputPort("clipTime", TypeHandles.FLOAT)
                .withDisplayName(Component.translatable("es.node.port.clip_time"))
                .withDefaultValue(0f)
                .build();
    }

    @Override
    protected List<String> ownExportedOptions() {
        List<String> ids = new ArrayList<>(rows.optionIds(scalarFields()));
        ids.add("spineBones");
        ids.add("ikFootBones");
        ids.add("currentClip");
        return ids;
    }

    /** Every {@link OrientationWarpingSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = scalarFields();
        fields.add("spineBones");
        fields.add("ikFootBones");
        return fields;
    }

    // ---- the two bone lists

    public List<WarpBoneRow> spineBones() {
        return spineRows.get();
    }

    public void setSpineBones(List<WarpBoneRow> bones) {
        spineRows.set(bones);
    }

    public List<WarpBoneRow> ikFootBones() {
        return footRows.get();
    }

    public void setIkFootBones(List<WarpBoneRow> bones) {
        footRows.set(bones);
    }

    @Override
    public List<BoneRef> boneReferences() {
        List<BoneRef> refs = new ArrayList<>();
        // ⚠️ rootBone is here for the reason the setting exists at all: a name that resolves to
        // nothing falls back to joint 0, which on a rig with several top-level bones is a helper
        // nobody is skinned to — the node then reports an angle and turns something invisible.
        // Unvalidated, a typo and an empty box produce the same silent success.
        refs.add(new BoneRef("rootBone", "es.orientation_warping.root_bone", boneOption("rootBone")));
        refs.add(new BoneRef(
                "ikFootRootBone", "es.orientation_warping.ik_foot_root_bone", boneOption("ikFootRootBone")));
        for (WarpBoneRow row : spineBones()) {
            refs.add(new BoneRef("spineBones", "es.orientation_warping.spine_bone", row.bone.name()));
        }
        for (WarpBoneRow row : ikFootBones()) {
            refs.add(new BoneRef("ikFootBones", "es.orientation_warping.ik_foot_bone", row.bone.name()));
        }
        return refs;
    }
}
