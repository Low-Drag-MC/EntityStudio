package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * Tools — UE's Tools tab: how bodies are generated from the preview model, and one button that does what the
 * selection asks (UE's three): nothing selected, generate all; bones with no body, add bodies on them; bodies, generate them
 * again. Generating everything again keeps what was edited by hand (doc 56 §17.2, the provenance layer); a body asked for by
 * name is fitted afresh.
 */
public class PhysicsToolsPanel extends UIElement {

    /** The generator's settings, the same for every tab and kept for the next session (UE keeps them per user) */
    static final GeneratorSettings SETTINGS = load();

    private static final String PREF = "physics.generator";
    private static final String[] ROWS = {
        "shapeType",
        "minBoneSize",
        "vertexWeighting",
        "useTriangles",
        "orientToVertices",
        "includeChildBones",
        "bodyForAll",
        "createConstraints",
        "angularLimits",
        "defaultLimit",
        "disableCollisionsByDefault",
        "maxHullVertices",
        "hullCount"
    };

    /** What the button does for the selection as it is */
    public enum Mode {
        GENERATE_ALL,
        ADD_BODIES,
        REGENERATE_BODIES
    }

    private final PhysicsAssetEditorState state;
    private final PhysicsPreviewPanel preview;
    private FieldRows.Edits edits = (name, source, mutation) -> mutation.run();
    private final Button generate = new Button();
    private Mode shown = Mode.GENERATE_ALL;

    public PhysicsToolsPanel(PhysicsAssetEditorState state, PhysicsPreviewPanel preview) {
        this.state = state;
        this.preview = preview;
        addClass("es-physics-tools");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        Inspector inspector = new Inspector();
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        // the generator's settings are no part of the asset: written straight, no undo, saved for next time
        FieldRows.Edits remembered = (name, source, mutation) -> {
            mutation.run();
            EditorPrefs.setCompound(PREF, write(SETTINGS));
        };
        // the simulation's options are no part of the asset either; what runs takes them on at once
        FieldRows.Edits simulating = (name, source, mutation) -> {
            mutation.run();
            preview.simulation().optionsChanged();
        };
        inspector.inspect(IConfigurable.create(father -> {
            // UE's simulation options (its viewport's Physics menu), kept for the next session as UE keeps them
            ConfiguratorGroup simulation = new ConfiguratorGroup("es.physics.tools.simulation", false);
            for (String row : SimulationOptions.ROWS) {
                simulation.addConfigurator(FieldRows.row(
                        SimulationOptions.class, row, () -> List.of(PhysicsSimulation.OPTIONS), simulating));
            }
            father.addConfigurator(simulation);
            ConfiguratorGroup generation = new ConfiguratorGroup("es.physics.tools.generation", false);
            for (String row : ROWS) {
                generation.addConfigurator(
                        FieldRows.row(GeneratorSettings.class, row, () -> List.of(SETTINGS), remembered));
            }
            father.addConfigurator(generation);
        }));
        addChild(inspector);

        generate.setText(label(shown)).setOnClick(e -> generate()).setId("es_physics_generate");
        generate.style(style -> style.tooltips(Component.translatable(label(shown) + ".tips")));
        generate.layout(l -> l.widthPercent(100).flexShrink(0).marginTop(2));
        addChild(generate);
        addEventListener(UIEvents.TICK, e -> {
            Mode now = mode();
            if (now != shown) {
                shown = now;
                generate.setText(label(now));
                generate.style(style -> style.tooltips(Component.translatable(label(now) + ".tips")));
            }
        });
    }

    public PhysicsToolsPanel setEdits(FieldRows.Edits edits) {
        this.edits = edits;
        return this;
    }

    private static String label(Mode mode) {
        return "es.physics.tools." + mode.name().toLowerCase(Locale.ROOT);
    }

    /**
     * UE's rule (the Tools tab's button, {@code FPhysicsAssetEditorToolsSummoner::CreateTabBody}): selected bodies are
     * generated again, else selected bones are given bodies — a bone that already has one has it made again — else
     * everything is generated.
     */
    public Mode mode() {
        if (!state.selectedBodies().isEmpty()) {
            return Mode.REGENERATE_BODIES;
        }
        return selectedBones().isEmpty() ? Mode.GENERATE_ALL : Mode.ADD_BODIES;
    }

    private List<String> selectedBones() {
        List<String> bones = new ArrayList<>();
        for (PhysicsSelection item : state.selection()) {
            if (item instanceof PhysicsSelection.Bone bone) {
                bones.add(bone.bone());
            }
        }
        return bones;
    }

    /** What the button does: see {@link #mode}. One undo step; what was made or fitted again is selected. */
    public void generate() {
        Skeleton skeleton = preview.previewedSkeleton();
        if (skeleton == null) {
            Dialog.showNotification(label(Mode.GENERATE_ALL), "es.physics.asset.no_preview", null)
                    .show(this);
            return;
        }
        List<Mesh> meshes = preview.previewedMeshes();
        Mode mode = mode();
        List<String> bones =
                switch (mode) {
                    case REGENERATE_BODIES -> new ArrayList<>(state.selectedBodies());
                    case ADD_BODIES -> selectedBones();
                    case GENERATE_ALL -> List.of();
                };
        edits.edit(Component.translatable("es.physics.edit.generate"), new Object(), () -> {
            PhysicsAsset asset = state.asset();
            PhysicsAsset result =
                    switch (mode) {
                        case GENERATE_ALL ->
                            asset.bodies.isEmpty()
                                    ? PhysicsAssetGenerator.generate(skeleton, meshes, SETTINGS)
                                    : PhysicsAssetGenerator.regenerate(asset, skeleton, meshes, SETTINGS);
                        case ADD_BODIES, REGENERATE_BODIES ->
                            PhysicsAssetGenerator.generateBones(asset, skeleton, meshes, SETTINGS, bones);
                    };
            asset.set(result);
        });
        if (mode != Mode.GENERATE_ALL) {
            List<PhysicsSelection> made = new ArrayList<>();
            for (String bone : bones) {
                if (state.asset().body(bone) != null) {
                    made.add(new PhysicsSelection.Body(bone));
                }
            }
            state.select(made);
        }
    }

    // ------------------------------------------------------------------ the settings, kept

    private static GeneratorSettings load() {
        GeneratorSettings settings = new GeneratorSettings();
        try {
            read(EditorPrefs.compound(PREF), settings);
        } catch (RuntimeException unreadable) {
            // a file from another version, or none: the defaults
        }
        return settings;
    }

    static CompoundTag write(GeneratorSettings s) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("minBoneSize", s.minBoneSize);
        tag.putString("shapeType", s.shapeType.name());
        tag.putString("vertexWeighting", s.vertexWeighting.name());
        tag.putBoolean("useTriangles", s.useTriangles);
        tag.putBoolean("orientToVertices", s.orientToVertices);
        tag.putBoolean("includeChildBones", s.includeChildBones);
        tag.putBoolean("createConstraints", s.createConstraints);
        tag.putBoolean("bodyForAll", s.bodyForAll);
        tag.putBoolean("disableCollisionsByDefault", s.disableCollisionsByDefault);
        tag.putString("angularLimits", s.angularLimits.name());
        tag.putFloat("defaultLimit", s.defaultLimit);
        tag.putInt("maxHullVertices", s.maxHullVertices);
        tag.putInt("hullCount", s.hullCount);
        return tag;
    }

    static void read(CompoundTag tag, GeneratorSettings s) {
        if (tag.isEmpty()) {
            return;
        }
        s.minBoneSize = tag.getFloat("minBoneSize");
        s.shapeType = GeneratorSettings.ShapeType.valueOf(tag.getString("shapeType"));
        s.vertexWeighting = GeneratorSettings.VertexWeighting.valueOf(tag.getString("vertexWeighting"));
        s.useTriangles = tag.getBoolean("useTriangles");
        s.orientToVertices = tag.getBoolean("orientToVertices");
        s.includeChildBones = tag.getBoolean("includeChildBones");
        s.createConstraints = tag.getBoolean("createConstraints");
        s.bodyForAll = tag.getBoolean("bodyForAll");
        s.disableCollisionsByDefault = tag.getBoolean("disableCollisionsByDefault");
        s.angularLimits = GeneratorSettings.AngularLimits.valueOf(tag.getString("angularLimits"));
        s.defaultLimit = tag.getFloat("defaultLimit");
        s.maxHullVertices = tag.getInt("maxHullVertices");
        s.hullCount = tag.getInt("hullCount");
    }
}
