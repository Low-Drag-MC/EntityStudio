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
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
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
    /** Rows shown only while a separate part is simulated, asked each tick */
    private final List<Runnable> conditions = new ArrayList<>();

    ClothPartsPanel(ClothEditorState state, ClothEdits edits) {
        this.state = state;
        this.edits = edits;
        addClass("es-cloth-parts");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(inspector);
        rebuild();
        addEventListener(UIEvents.TICK, e -> conditions.forEach(Runnable::run));
    }

    void rebuild() {
        conditions.clear();
        inspector.inspect(IConfigurable.create(this::build));
    }

    private boolean separateSim() {
        return state.asset().simSubmesh >= 0;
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
        father.addConfigurator(share(meshRow));
        if (mesh == null) {
            return;
        }
        // only what can be cloth, by the New Cloth dialog's test: a part on no bone, or of no triangles, would never
        // build. The part the cloth names now is shown even when it is not one of them — missing since a reimport
        List<Integer> parts = ClothParts.clothParts(mesh);
        SelectorConfigurator<Integer> render = new SelectorConfigurator<>(
                "es.cloth.parts.render",
                () -> asset.renderSubmesh,
                part -> changeParts(mesh, part, asset.simSubmesh < 0 ? SAME : asset.simSubmesh),
                asset.renderSubmesh,
                true,
                parts,
                part -> ClothParts.label(asset.mesh, mesh, part).getString());
        render.setTips("es.cloth.parts.render.tips");
        father.addConfigurator(writable(share(render)));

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
        father.addConfigurator(writable(share(sim)));

        BooleanConfigurator hide = new BooleanConfigurator(
                "es.cloth.parts.hide_sim",
                () -> asset.hideSimMesh,
                v -> edit("es.cloth.edit.parts", () -> asset.hideSimMesh = v),
                true,
                true);
        hide.setTips("es.cloth.parts.hide_sim.tips");
        father.addConfigurator(writable(share(hide)));
        conditions.add(ClothParametersPanel.showWhile(hide, this::separateSim));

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
        father.addConfigurator(share(physics));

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
        conditions.add(ClothParametersPanel.showWhile(mapping, this::separateSim));
    }

    /**
     * Another part drawn or simulated: the paint carried over to it by position, as one undo step. A part the mesh no
     * longer has is not carried from: the simulated part becomes the cloth part's own, which a missing one is not.
     */
    private void changeParts(Mesh mesh, int render, int sim) {
        ClothAsset asset = state.asset();
        if (ClothAsset.partProblem(mesh, render) != null) {
            return;
        }
        int simIndex = sim == SAME || sim == render || ClothAsset.partProblem(mesh, sim) != null ? -1 : sim;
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

    /**
     * The name a share of the row, the value the larger rest: a part is told apart by its material name, with its
     * number and vertex count after, and a half of the row cut that at the default size.
     */
    private static <T extends Configurator> T share(T row) {
        return ConfiguratorLayouts.labelShare(row, 38, ASSET_FIELD_MIN);
    }

    /**
     * The least a row's value keeps, its name giving way first: an asset's field shares it with a button or two, and
     * still shows a name's first dozen letters
     */
    static final float ASSET_FIELD_MIN = 76;

    private <T extends Configurator> T writable(T row) {
        row.setActive(state.writable);
        return row;
    }
}
