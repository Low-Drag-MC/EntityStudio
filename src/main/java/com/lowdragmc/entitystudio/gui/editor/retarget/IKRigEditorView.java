package com.lowdragmc.entitystudio.gui.editor.retarget;

import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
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
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * Editor view for an {@link IKRig} asset (Tier 2 retargeting): picks the target skeleton, sets the retarget root bone,
 * and authors semantic bone chains via LDLib2's native {@link ArrayConfiguratorGroup} (built-in add/remove/reorder).
 */
public class IKRigEditorView extends View implements DocumentSave {

    public static final class EditableChain {
        public String name;
        public String startBone;
        public String endBone;
        public String ikGoal;

        public EditableChain(String name, String startBone, String endBone, String ikGoal) {
            this.name = name;
            this.startBone = startBone;
            this.endBone = endBone;
            this.ikGoal = ikGoal;
        }
    }

    private String skeletonRef;
    private String retargetRoot;
    private final List<EditableChain> chains = new ArrayList<>();
    private final boolean writable;
    private final Predicate<IKRig> onSave;
    private int version;
    private int savedVersion;

    private final Inspector inspector = new Inspector();
    private final Button saveButton = new Button();

    public IKRigEditorView(IKRig initial, boolean writable, Predicate<IKRig> onSave) {
        super("es.ik_rig.title", ESIcons.IK_RIG);
        this.writable = writable;
        this.onSave = onSave;
        this.skeletonRef = initial.skeletonRef();
        this.retargetRoot = initial.retargetRoot();
        for (IKRig.Chain c : initial.chains()) {
            chains.add(new EditableChain(c.name(), c.startBone(), c.endBone(), c.ikGoal()));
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

    public IKRig toAsset() {
        List<IKRig.Chain> out = new ArrayList<>(chains.size());
        for (EditableChain c : chains) {
            if (c.name != null && !c.name.isBlank()) {
                out.add(new IKRig.Chain(c.name, c.startBone, c.endBone, c.ikGoal));
            }
        }
        return new IKRig(skeletonRef, retargetRoot, out);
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
        saveButton.setText("es.skeleton.save").setOnClick(e -> saveDocument()).setId("es_ik_rig_save");
        saveButton.setActive(false);
        row.addEventListener(UIEvents.TICK, e -> saveButton.setActive(writable && isDirty()));

        Label status = new Label();
        status.setId("es_ik_rig_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                writable
                        ? (isDirty() ? "es.skeleton.status.unsaved" : "es.skeleton.status.saved")
                        : "es.skeleton.status.read_only")));
        status.textStyle(style -> style.textColor(writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(saveButton, status);
        return row;
    }

    private void rebuildInspector() {
        inspector.clear();
        inspector.inspect(IConfigurable.create(father -> {
            var skelRow = AssetPickers.row("es.ik_rig.skeleton", ESAssetKinds.SKELETON, () -> skeletonRef, ref -> {
                if (writable) {
                    skeletonRef = ref == null ? "" : ref;
                    markDirty();
                }
            });
            skelRow.setId("es_ik_rig_skeleton");
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(skelRow));

            StringConfigurator rootField = new StringConfigurator(
                    "es.ik_rig.retarget_root",
                    () -> retargetRoot,
                    v -> {
                        if (writable) {
                            retargetRoot = v == null ? "" : v;
                            markDirty();
                        }
                    },
                    retargetRoot,
                    true);
            rootField.setId("es_ik_rig_root");
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(rootField));

            ArrayConfiguratorGroup<EditableChain> chainArray =
                    new ArrayConfiguratorGroup<>("es.ik_rig.chains", false, () -> chains, this::chainRow, true);
            chainArray.setId("es_ik_rig_chains");
            chainArray.setAddDefault(() -> new EditableChain("Chain" + (chains.size() + 1), "", "", ""));
            chainArray.setCanAdd(writable);
            chainArray.setCanRemove(writable);
            chainArray.setCanReorder(writable);
            chainArray.setOnUpdate(list -> {
                if (writable) {
                    chains.clear();
                    chains.addAll(list);
                    markDirty();
                }
            });
            chainArray.addButton.setId("es_ik_rig_chain_add");
            chainArray.removeButton.setId("es_ik_rig_chain_remove");
            father.addConfigurator(chainArray);
        }));
    }

    private Configurator chainRow(Supplier<EditableChain> get, Consumer<EditableChain> set) {
        EditableChain initial = get.get();
        ConfiguratorGroup group =
                new ConfiguratorGroup(initial == null || initial.name.isEmpty() ? "Chain" : initial.name, false);
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_rig.chain.name",
                () -> get.get().name,
                v -> {
                    if (writable) {
                        EditableChain c = get.get();
                        c.name = v == null ? "" : v;
                        set.accept(c);
                    }
                },
                initial == null ? "" : initial.name,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_rig.chain.start",
                () -> get.get().startBone,
                v -> {
                    if (writable) {
                        EditableChain c = get.get();
                        c.startBone = v == null ? "" : v;
                        set.accept(c);
                    }
                },
                initial == null ? "" : initial.startBone,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_rig.chain.end",
                () -> get.get().endBone,
                v -> {
                    if (writable) {
                        EditableChain c = get.get();
                        c.endBone = v == null ? "" : v;
                        set.accept(c);
                    }
                },
                initial == null ? "" : initial.endBone,
                true)));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.ik_rig.chain.ik_goal",
                () -> get.get().ikGoal,
                v -> {
                    if (writable) {
                        EditableChain c = get.get();
                        c.ikGoal = v == null ? "" : v;
                        set.accept(c);
                    }
                },
                initial == null ? "" : initial.ikGoal,
                true)));
        return group;
    }
}
