package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * Which parts of the mesh the cloth is (doc 72 §5): the part drawn as cloth, the part simulated (the same, or a coarser
 * stand-in that drives it), whether the stand-in is drawn, the physics asset the cloth hits, and how the drawn part
 * follows the simulated one. Picking another part carries the paint over by where it is on the mesh.
 */
final class ClothPartsPanel extends UIElement {

    /** The simulated part's choice for "the part drawn as cloth" */
    private static final int SAME = -1;

    private final ClothEditorState state;
    private final ClothEdits edits;
    private final Inspector inspector = new Inspector();

    ClothPartsPanel(ClothEditorState state, ClothEdits edits) {
        this.state = state;
        this.edits = edits;
        addClass("es-cloth-parts");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(inspector);
        rebuild();
    }

    void rebuild() {
        inspector.inspect(IConfigurable.create(this::build));
    }

    private void build(ConfiguratorGroup father) {
        ClothAsset asset = state.asset();
        Mesh mesh = ClothParts.mesh(asset.mesh);
        // the mesh is what the cloth is made for: shown, not changed — another mesh is another cloth
        AssetRefConfigurator<Mesh> meshRow = new AssetRefConfigurator<>(
                "es.cloth.parts.mesh",
                () -> asset.mesh,
                ref -> {},
                MeshResource.INSTANCE,
                Mesh.class,
                ref -> MeshResource.INSTANCE.getIcon());
        meshRow.setTips("es.cloth.parts.mesh.tips");
        meshRow.readOnly();
        father.addConfigurator(ConfiguratorLayouts.shrinkLabel(meshRow));
        if (mesh == null) {
            return;
        }
        List<Integer> parts = new ArrayList<>();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            parts.add(s);
        }
        SelectorConfigurator<Integer> render = new SelectorConfigurator<>(
                "es.cloth.parts.render",
                () -> asset.renderSubmesh,
                part -> changeParts(mesh, part, asset.simSubmesh < 0 ? SAME : asset.simSubmesh),
                asset.renderSubmesh,
                true,
                parts,
                part -> ClothParts.label(asset.mesh, mesh, part).getString());
        render.setTips("es.cloth.parts.render.tips");
        father.addConfigurator(writable(ConfiguratorLayouts.shrinkLabel(render)));

        List<Integer> sims = new ArrayList<>();
        sims.add(SAME);
        sims.addAll(parts);
        SelectorConfigurator<Integer> sim = new SelectorConfigurator<>(
                "es.cloth.parts.sim",
                () -> asset.simSubmesh < 0 ? SAME : asset.simSubmesh,
                part -> changeParts(mesh, asset.renderSubmesh, part),
                SAME,
                true,
                sims,
                part -> part == SAME
                        ? Component.translatable("es.cloth.parts.sim.same").getString()
                        : ClothParts.label(asset.mesh, mesh, part).getString());
        sim.setTips("es.cloth.parts.sim.tips");
        father.addConfigurator(writable(ConfiguratorLayouts.shrinkLabel(sim)));

        BooleanConfigurator hide = new BooleanConfigurator(
                "es.cloth.parts.hide_sim",
                () -> asset.hideSimMesh,
                v -> edit("es.cloth.edit.parts", () -> asset.hideSimMesh = v),
                true,
                true);
        hide.setTips("es.cloth.parts.hide_sim.tips");
        father.addConfigurator(writable(ConfiguratorLayouts.shrinkLabel(hide)));

        AssetRefConfigurator<PhysicsAsset> physics = new AssetRefConfigurator<>(
                "es.cloth.parts.physics",
                () -> asset.physicsAsset,
                ref -> edit("es.cloth.edit.physics", () -> asset.physicsAsset = ref == null ? "" : ref),
                PhysicsAssetResource.INSTANCE,
                PhysicsAsset.class,
                ref -> PhysicsAssetResource.INSTANCE.getIcon());
        physics.setTips("es.cloth.parts.physics.tips");
        if (!state.writable) {
            physics.readOnly();
        }
        father.addConfigurator(ConfiguratorLayouts.shrinkLabel(physics));

        ConfiguratorGroup mapping = new ConfiguratorGroup("es.cloth.parts.mapping", true);
        mapping.setTips("es.cloth.parts.mapping.tips");
        BooleanConfigurator multiple = new BooleanConfigurator(
                "es.cloth.parts.multiple",
                () -> asset.useMultipleInfluences,
                v -> edit("es.cloth.edit.parts", () -> asset.useMultipleInfluences = v),
                false,
                true);
        multiple.setTips("es.cloth.parts.multiple.tips");
        mapping.addConfigurator(writable(ConfiguratorLayouts.shrinkLabel(multiple)));
        NumberConfigurator radius = new NumberConfigurator(
                "es.cloth.parts.radius",
                () -> asset.skinningKernelRadius,
                v -> edit("es.cloth.edit.parts", () -> asset.skinningKernelRadius = v.floatValue()),
                1f,
                true);
        radius.setRange(0.01f, 10f).setWheel(0.05f).setType(ConfigNumber.Type.FLOAT);
        radius.setTips("es.cloth.parts.radius.tips");
        mapping.addConfigurator(writable(ConfiguratorLayouts.shrinkLabel(radius)));
        BooleanConfigurator smooth = new BooleanConfigurator(
                "es.cloth.parts.smooth_transition",
                () -> asset.smoothTransition,
                v -> edit("es.cloth.edit.parts", () -> asset.smoothTransition = v),
                false,
                true);
        smooth.setTips("es.cloth.parts.smooth_transition.tips");
        mapping.addConfigurator(writable(ConfiguratorLayouts.shrinkLabel(smooth)));
        father.addConfigurator(mapping);
    }

    /** Another part drawn or simulated: the paint carried over to it by position, as one undo step. */
    private void changeParts(Mesh mesh, int render, int sim) {
        ClothAsset asset = state.asset();
        int simIndex = sim == SAME || sim == render ? -1 : sim;
        if (render == asset.renderSubmesh && simIndex == asset.simSubmesh) {
            return;
        }
        edit("es.cloth.edit.parts", () -> {
            asset.renderSubmesh = render;
            asset.simSubmesh = simIndex;
            asset.remapTo(mesh);
        });
        state.notifyReloaded();
    }

    private void edit(String name, Runnable mutation) {
        if (state.writable) {
            edits.asset(Component.translatable(name), null, mutation);
        }
    }

    private <T extends Configurator> T writable(T row) {
        row.setActive(state.writable);
        return row;
    }
}
