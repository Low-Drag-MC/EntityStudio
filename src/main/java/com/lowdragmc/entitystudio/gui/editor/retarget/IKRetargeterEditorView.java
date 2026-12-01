package com.lowdragmc.entitystudio.gui.editor.retarget;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetBake;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetSolver;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Editor view for an {@link IKRetargeter} asset (Tier 2 retargeting): picks source &amp; target {@link IKRig}s, edits
 * chain mappings and retarget pose offsets via LDLib2's native {@link ArrayConfiguratorGroup} (built-in
 * add/remove/reorder), and provides offline {@link IKRetargetBake} export.
 */
public class IKRetargeterEditorView extends View implements DocumentSave {

    public static final class EditableMapping {
        public String sourceChain;
        public String targetChain;
        public boolean enableFk;
        public boolean enableIk;
        public float blendToSource;

        public EditableMapping(
                String sourceChain, String targetChain, boolean enableFk, boolean enableIk, float blendToSource) {
            this.sourceChain = sourceChain;
            this.targetChain = targetChain;
            this.enableFk = enableFk;
            this.enableIk = enableIk;
            this.blendToSource = blendToSource;
        }
    }

    public static final class EditablePoseOffset {
        public String bone;
        public float rxDeg;
        public float ryDeg;
        public float rzDeg;

        public EditablePoseOffset(String bone, float rxDeg, float ryDeg, float rzDeg) {
            this.bone = bone;
            this.rxDeg = rxDeg;
            this.ryDeg = ryDeg;
            this.rzDeg = rzDeg;
        }
    }

    private String sourceIkRigRef;
    private String targetIkRigRef;
    private float rootHeightScaleOverride;
    private float strideScale;
    private final List<EditableMapping> mappings = new ArrayList<>();
    private final List<EditablePoseOffset> poseOffsets = new ArrayList<>();
    private String bakeClipRef = "";

    private final boolean writable;
    private final Predicate<IKRetargeter> onSave;

    @Nullable
    private final Consumer<Clip> onBakedClip;

    private int version;
    private int savedVersion;
    private String lastBakeMessage = "";

    private final Inspector inspector = new Inspector();
    private final Button saveButton = new Button();

    public IKRetargeterEditorView(IKRetargeter initial, boolean writable, Predicate<IKRetargeter> onSave) {
        this(initial, writable, onSave, null);
    }

    public IKRetargeterEditorView(
            IKRetargeter initial,
            boolean writable,
            Predicate<IKRetargeter> onSave,
            @Nullable Consumer<Clip> onBakedClip) {
        super("es.ik_retargeter.title", ESIcons.IK_RETARGETER);
        this.writable = writable;
        this.onSave = onSave;
        this.onBakedClip = onBakedClip;
        this.sourceIkRigRef = initial.sourceIkRigRef();
        this.targetIkRigRef = initial.targetIkRigRef();
        this.rootHeightScaleOverride = initial.rootHeightScaleOverride();
        this.strideScale = initial.strideScale();
        for (IKRetargeter.ChainMapping m : initial.chainMappings()) {
            mappings.add(new EditableMapping(
                    m.sourceChain(), m.targetChain(), m.enableFk(), m.enableIk(), m.blendToSource()));
        }
        Vector3f euler = new Vector3f();
        for (var e : initial.targetRetargetPoseOffsets().entrySet()) {
            e.getValue().getEulerAnglesXYZ(euler);
            poseOffsets.add(new EditablePoseOffset(
                    e.getKey(), (float) Math.toDegrees(euler.x), (float) Math.toDegrees(euler.y), (float)
                            Math.toDegrees(euler.z)));
        }

        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        addChild(buildToolbar());
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(inspector);
        rebuildInspector();
    }

    public IKRetargeter toAsset() {
        List<IKRetargeter.ChainMapping> out = new ArrayList<>(mappings.size());
        for (EditableMapping m : mappings) {
            if (!m.sourceChain.isBlank() && !m.targetChain.isBlank()) {
                out.add(new IKRetargeter.ChainMapping(
                        m.sourceChain, m.targetChain, m.enableFk, m.enableIk, m.blendToSource));
            }
        }
        Map<String, Quaternionf> offsets = new LinkedHashMap<>();
        for (EditablePoseOffset o : poseOffsets) {
            if (o.bone != null && !o.bone.isBlank()) {
                Quaternionf q = new Quaternionf()
                        .rotationXYZ((float) Math.toRadians(o.rxDeg), (float) Math.toRadians(o.ryDeg), (float)
                                Math.toRadians(o.rzDeg))
                        .normalize();
                offsets.put(o.bone.trim(), q);
            }
        }
        return new IKRetargeter(sourceIkRigRef, targetIkRigRef, out, offsets, rootHeightScaleOverride, strideScale);
    }

    public boolean isDirty() {
        return version != savedVersion;
    }

    private void markDirty() {
        version++;
        saveButton.setActive(writable && isDirty());
    }

    public boolean saveDocument() {
        if (!writable) {
            return false;
        }
        if (onSave.test(toAsset())) {
            savedVersion = version;
            saveButton.setActive(false);
            return true;
        }
        return false;
    }

    /** Automatically maps chains with matching names between the resolved source and target {@link IKRig}s. */
    public int autoMapChains(@Nullable IKRig sourceRig, @Nullable IKRig targetRig) {
        if (sourceRig == null || targetRig == null) {
            return 0;
        }
        int added = 0;
        for (IKRig.Chain src : sourceRig.chains()) {
            IKRig.Chain tgt = targetRig.chain(src.name());
            if (tgt == null) {
                continue;
            }
            boolean exists = mappings.stream()
                    .anyMatch(m -> m.sourceChain.equals(src.name()) && m.targetChain.equals(tgt.name()));
            if (!exists) {
                mappings.add(new EditableMapping(src.name(), tgt.name(), true, tgt.hasIkGoal(), 1f));
                added++;
            }
        }
        if (added > 0) {
            markDirty();
            rebuildInspector();
        }
        return added;
    }

    /** Bakes {@code bakeClipRef} through the current retargeter into a standalone target {@link Clip}. */
    @Nullable
    public Clip bakeSelectedClip(ESAssets assets) {
        if (bakeClipRef.isEmpty() || sourceIkRigRef.isEmpty() || targetIkRigRef.isEmpty()) {
            lastBakeMessage = "Select source rig, target rig and clip first.";
            return null;
        }
        IKRig srcRig = assets.get(ESAssetKinds.IK_RIG, sourceIkRigRef);
        IKRig tgtRig = assets.get(ESAssetKinds.IK_RIG, targetIkRigRef);
        Clip srcClip = assets.get(ESAssetKinds.CLIP, bakeClipRef);
        if (srcRig == null || tgtRig == null || srcClip == null) {
            lastBakeMessage = "Could not resolve rigs or clip.";
            return null;
        }
        Skeleton srcSkel = assets.get(ESAssetKinds.SKELETON, srcRig.skeletonRef());
        Skeleton tgtSkel = assets.get(ESAssetKinds.SKELETON, tgtRig.skeletonRef());
        if (srcSkel == null || tgtSkel == null) {
            lastBakeMessage = "Could not resolve source or target skeleton.";
            return null;
        }
        IKRetargetSolver solver = IKRetargetSolver.compile(toAsset(), srcRig, srcSkel, tgtRig, tgtSkel);
        Clip baked = IKRetargetBake.bake(srcClip, solver, tgtRig.skeletonRef());
        lastBakeMessage = "Baked " + baked.name();
        if (onBakedClip != null) {
            onBakedClip.accept(baked);
        }
        return baked;
    }

    public String lastBakeMessage() {
        return lastBakeMessage;
    }

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.layout(l -> {
            l.widthPercent(100);
            l.height(18);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });
        saveButton.setText("es.skeleton.save").setOnClick(e -> saveDocument()).setId("es_ik_retargeter_save");
        saveButton.setActive(false);
        row.addEventListener(UIEvents.TICK, e -> saveButton.setActive(writable && isDirty()));

        Button autoMap = new Button();
        autoMap.setId("es_ik_retargeter_automap");
        autoMap.setText("es.ik_retargeter.automap");
        autoMap.setOnClick(e -> {
            if (!writable) {
                return;
            }
            ESAssets assets = ESAssets.installed(true);
            IKRig src = sourceIkRigRef.isEmpty() ? null : assets.get(ESAssetKinds.IK_RIG, sourceIkRigRef);
            IKRig tgt = targetIkRigRef.isEmpty() ? null : assets.get(ESAssetKinds.IK_RIG, targetIkRigRef);
            autoMapChains(src, tgt);
        });

        Label status = new Label();
        status.setId("es_ik_retargeter_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                writable
                        ? (isDirty() ? "es.skeleton.status.unsaved" : "es.skeleton.status.saved")
                        : "es.skeleton.status.read_only")));
        status.textStyle(style -> style.textColor(writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(saveButton, autoMap, status);
        return row;
    }

    private void rebuildInspector() {
        inspector.clear();
        inspector.inspect(IConfigurable.create(father -> {
            var srcRow =
                    AssetPickers.row("es.ik_retargeter.source_rig", ESAssetKinds.IK_RIG, () -> sourceIkRigRef, ref -> {
                        if (writable) {
                            sourceIkRigRef = ref == null ? "" : ref;
                            markDirty();
                        }
                    });
            srcRow.setId("es_ik_retargeter_source");
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(srcRow));

            var tgtRow =
                    AssetPickers.row("es.ik_retargeter.target_rig", ESAssetKinds.IK_RIG, () -> targetIkRigRef, ref -> {
                        if (writable) {
                            targetIkRigRef = ref == null ? "" : ref;
                            markDirty();
                        }
                    });
            tgtRow.setId("es_ik_retargeter_target");
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(tgtRow));

            NumberConfigurator rootScale = new NumberConfigurator(
                    "es.ik_retargeter.root_scale",
                    () -> rootHeightScaleOverride,
                    v -> {
                        if (writable) {
                            rootHeightScaleOverride = v.floatValue();
                            markDirty();
                        }
                    },
                    rootHeightScaleOverride,
                    true);
            rootScale.setRange(0f, 10f).setWheel(0.05f);
            rootScale.setId("es_ik_retargeter_root_scale");
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(rootScale));

            NumberConfigurator stride = new NumberConfigurator(
                    "es.ik_retargeter.stride_scale",
                    () -> strideScale,
                    v -> {
                        if (writable) {
                            strideScale = v.floatValue();
                            markDirty();
                        }
                    },
                    strideScale,
                    true);
            stride.setRange(0.1f, 5f).setWheel(0.05f);
            stride.setId("es_ik_retargeter_stride_scale");
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(stride));

            ArrayConfiguratorGroup<EditableMapping> mappingArray = new ArrayConfiguratorGroup<>(
                    "es.ik_retargeter.mappings", false, () -> mappings, this::mappingRow, true);
            mappingArray.setId("es_ik_retargeter_mappings");
            mappingArray.setAddDefault(() -> new EditableMapping("Spine", "Spine", true, false, 1f));
            mappingArray.setCanAdd(writable);
            mappingArray.setCanRemove(writable);
            mappingArray.setCanReorder(writable);
            mappingArray.setOnUpdate(list -> {
                if (writable) {
                    mappings.clear();
                    mappings.addAll(list);
                    markDirty();
                }
            });
            mappingArray.addButton.setId("es_ik_retargeter_mapping_add");
            mappingArray.removeButton.setId("es_ik_retargeter_mapping_remove");
            father.addConfigurator(mappingArray);

            ArrayConfiguratorGroup<EditablePoseOffset> offsetArray = new ArrayConfiguratorGroup<>(
                    "es.ik_retargeter.pose_offsets", true, () -> poseOffsets, this::poseOffsetRow, true);
            offsetArray.setId("es_ik_retargeter_pose_offsets");
            offsetArray.setAddDefault(() -> new EditablePoseOffset("", 0f, 0f, 0f));
            offsetArray.setCanAdd(writable);
            offsetArray.setCanRemove(writable);
            offsetArray.setCanReorder(writable);
            offsetArray.setOnUpdate(list -> {
                if (writable) {
                    poseOffsets.clear();
                    poseOffsets.addAll(list);
                    markDirty();
                }
            });
            father.addConfigurator(offsetArray);

            ConfiguratorGroup bakeGroup = new ConfiguratorGroup("es.ik_retargeter.bake", false);
            bakeGroup.setId("es_ik_retargeter_bake_group");
            var clipRow = AssetPickers.row("es.ik_retargeter.bake.clip", ESAssetKinds.CLIP, () -> bakeClipRef, ref -> {
                bakeClipRef = ref == null ? "" : ref;
            });
            bakeGroup.addConfigurator(ConfiguratorLayouts.shrinkLabel(clipRow));
            Button bakeBtn = new Button();
            bakeBtn.setId("es_ik_retargeter_bake");
            bakeBtn.setText("es.ik_retargeter.bake.button");
            bakeBtn.setOnClick(e -> bakeSelectedClip(ESAssets.installed(true)));
            bakeBtn.layout(l -> l.widthPercent(100));
            bakeGroup.addConfigurator(new PanelConfigurator(bakeBtn));

            Label bakeStatus = new Label();
            bakeStatus.setId("es_ik_retargeter_bake_status");
            bakeStatus.bindDataSource(SupplierDataSource.of(() -> Component.literal(lastBakeMessage)));
            bakeStatus.textStyle(style -> style.textColor(0xFF9A9A9A));
            bakeStatus.layout(l -> l.widthPercent(100));
            bakeGroup.addConfigurator(new PanelConfigurator(bakeStatus));
            father.addConfigurator(bakeGroup);
        }));
    }

    private Configurator mappingRow(Supplier<EditableMapping> get, Consumer<EditableMapping> set) {
        EditableMapping initial = get.get();
        String title = initial == null ? "Mapping" : (initial.sourceChain + " -> " + initial.targetChain);
        ConfiguratorGroup group = new ConfiguratorGroup(title, false);
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_retargeter.mapping.source",
                () -> get.get().sourceChain,
                v -> {
                    if (writable) {
                        EditableMapping m = get.get();
                        m.sourceChain = v == null ? "" : v;
                        set.accept(m);
                    }
                },
                initial == null ? "" : initial.sourceChain,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_retargeter.mapping.target",
                () -> get.get().targetChain,
                v -> {
                    if (writable) {
                        EditableMapping m = get.get();
                        m.targetChain = v == null ? "" : v;
                        set.accept(m);
                    }
                },
                initial == null ? "" : initial.targetChain,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new BooleanConfigurator(
                "es.ik_retargeter.mapping.fk",
                () -> get.get().enableFk,
                v -> {
                    if (writable) {
                        EditableMapping m = get.get();
                        m.enableFk = v;
                        set.accept(m);
                    }
                },
                initial == null || initial.enableFk,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new BooleanConfigurator(
                "es.ik_retargeter.mapping.ik",
                () -> get.get().enableIk,
                v -> {
                    if (writable) {
                        EditableMapping m = get.get();
                        m.enableIk = v;
                        set.accept(m);
                    }
                },
                initial != null && initial.enableIk,
                true)));
        return group;
    }

    private Configurator poseOffsetRow(Supplier<EditablePoseOffset> get, Consumer<EditablePoseOffset> set) {
        EditablePoseOffset initial = get.get();
        ConfiguratorGroup group =
                new ConfiguratorGroup(initial == null || initial.bone.isEmpty() ? "Bone Offset" : initial.bone, false);
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_retargeter.pose_offset.bone",
                () -> get.get().bone,
                v -> {
                    if (writable) {
                        EditablePoseOffset o = get.get();
                        o.bone = v == null ? "" : v;
                        set.accept(o);
                    }
                },
                initial == null ? "" : initial.bone,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(eulerField("X", () -> get.get().rxDeg, v -> {
            EditablePoseOffset o = get.get();
            o.rxDeg = v;
            set.accept(o);
        })));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(eulerField("Y", () -> get.get().ryDeg, v -> {
            EditablePoseOffset o = get.get();
            o.ryDeg = v;
            set.accept(o);
        })));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(eulerField("Z", () -> get.get().rzDeg, v -> {
            EditablePoseOffset o = get.get();
            o.rzDeg = v;
            set.accept(o);
        })));
        return group;
    }

    private NumberConfigurator eulerField(String axis, Supplier<Float> get, Consumer<Float> set) {
        NumberConfigurator field = new NumberConfigurator(
                axis,
                get::get,
                v -> {
                    if (writable) {
                        set.accept(v.floatValue());
                    }
                },
                get.get(),
                true);
        field.setRange(-180f, 180f).setWheel(5f);
        return field;
    }
}
