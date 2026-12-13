package com.lowdragmc.entitystudio.gui.editor.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * An open sequence's channels follow what they are listed from when it is saved again elsewhere, and only then: the
 * editor's tick asks every time ({@code SequenceEditorView}).
 */
class SequenceAssetWatchTest {

    private static final ShaderDescription PLAIN = new ShaderDescription(
            "estest:watch_plain", List.of(MaterialParam.scalar("Glow", 0.25f, 0f, 1f)), BuiltinShaders.LIT.defaults());

    private static final ShaderDescription MORE = new ShaderDescription(
            "estest:watch_more",
            List.of(MaterialParam.scalar("Glow", 0.25f, 0f, 1f), MaterialParam.scalar("Extra", 0f, 0f, 1f)),
            BuiltinShaders.LIT.defaults());

    private static final String BODY = "estest:watch_body";
    private static final String BONES = "estest:watch_bones";

    @BeforeAll
    static void registerTheShaders() {
        Shaders.register(PLAIN);
        Shaders.register(MORE);
    }

    @AfterEach
    void takeTheLibraryOut() {
        ESAssets.installClient(null);
    }

    @Test
    void aMaterialSavedAgainWithAnotherParameterListsItsChannelsAgain() {
        Mesh mesh = oneSlot();
        ESObject body = withRenderer();
        install(mesh, material(PLAIN), body);
        SequenceDocument document = document();
        Slot slot = stoodInBy(document, BODY);
        Row row = materialRow(document, slot);
        SequenceAssetWatch watch = new SequenceAssetWatch();

        assertFalse(watch.poll(document), "the first look: what opening listed");
        assertFalse(watch.poll(document), "nothing saved");
        assertEquals(List.of("Glow"), labels(row));

        install(mesh, material(MORE), body);
        assertTrue(watch.poll(document), "⭐ the material saved on a shader with another parameter");
        assertEquals(List.of("Glow", "Extra"), labels(row));
        assertFalse(watch.poll(document), "and once only");

        install(mesh, material(MORE), body);
        assertFalse(watch.poll(document), "saved again as it was: nothing to list again");
        install(oneSlot(), material(MORE), body);
        assertFalse(watch.poll(document), "the mesh imported again, the same slots: no rows built again");
    }

    @Test
    void aBuiltInBodyIsMadeOnceNotEveryTick() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("estest", "watch_built_in");
        int[] made = {0};
        Prefabs.register(id, () -> {
            made[0]++;
            return new ESObject("built_in");
        });
        try {
            install(oneSlot(), material(PLAIN), new ESObject("unused"));
            SequenceDocument document = document();
            Slot slot = stoodInBy(document, id.toString());
            Row row = SequenceRowTypes.create(SequenceRowTypes.MATERIAL_PARAMETERS);
            SequenceRowTypes.putComponent(row.settings, new ComponentPath("", "mesh_renderer", 0));
            document.addRow(slot, row);
            SequenceAssetWatch watch = new SequenceAssetWatch();
            watch.poll(document);
            int afterFirst = made[0];
            for (int i = 0; i < 5; i++) {
                assertFalse(watch.poll(document));
            }
            assertEquals(afterFirst, made[0], "⭐ code makes it anew on every ask: asked once");
        } finally {
            Prefabs.unregister(id);
        }
    }

    @Test
    void aSkeletonSavedAgainListsAnFkRigsControlsAgain() {
        ESObject body = new ESObject("body");
        body.addComponent(new AnimationComponent()).setSkeletonRef(BONES);
        ESAssets.installClient(ESAssets.builder()
                .put(ESAssetKinds.SKELETON, BONES, bones("root", "spine", "arm"))
                .put(ESAssetKinds.PREFAB, BODY, body)
                .build());
        SequenceDocument document = document();
        Slot slot = stoodInBy(document, BODY);
        Row rig = SequenceRowTypes.create(SequenceRowTypes.CONTROL_RIG);
        document.addRow(slot, rig);
        SequenceControlRigs.syncSlot(slot);
        assertEquals(List.of("root", "spine", "arm"), controls(rig));
        SequenceAssetWatch watch = new SequenceAssetWatch();
        assertFalse(watch.poll(document));

        ESAssets.installClient(ESAssets.builder()
                .put(ESAssetKinds.SKELETON, BONES, bones("root", "spine", "arm", "hand"))
                .put(ESAssetKinds.PREFAB, BODY, body)
                .build());
        assertTrue(watch.poll(document), "⭐ the skeleton saved again with a bone more");
        assertEquals(List.of("root", "spine", "arm", "hand"), controls(rig));
    }

    // ---- fixtures

    private static SequenceDocument document() {
        return SequenceDocument.of(Sequence.builder().duration(4f).build());
    }

    private static Slot stoodInBy(SequenceDocument document, String prefab) {
        Slot slot = document.addSlot(SequenceBinding.Kind.ROLE, "actor");
        slot.prefab = prefab;
        return slot;
    }

    /** All the renderer's materials, as the + menu adds it. */
    private static Row materialRow(SequenceDocument document, Slot slot) {
        Row row = SequenceRowTypes.create(SequenceRowTypes.MATERIAL_PARAMETERS);
        SequenceRowTypes.putComponent(
                row.settings, SequenceMaterialRows.renderersOf(slot).getFirst());
        row.settings.put(SequenceRowTypes.MATERIAL_SLOT, MeshRendererBase.ALL_SLOTS);
        document.addRow(slot, row);
        SequenceMaterialRows.syncSlot(slot);
        return row;
    }

    private static void install(Mesh mesh, MaterialData material, ESObject body) {
        ESAssets.installClient(ESAssets.builder()
                .put(ESAssetKinds.MESH, "watch_mesh", mesh)
                .put(ESAssetKinds.MATERIAL, "watch_material", material)
                .put(ESAssetKinds.PREFAB, BODY, body)
                .build());
    }

    private static ESObject withRenderer() {
        ESObject body = new ESObject("body");
        MeshRendererComponent renderer = body.addComponent(new MeshRendererComponent());
        renderer.setMeshName("watch_mesh");
        renderer.setMaterials(new String[] {"watch_material"});
        return body;
    }

    private static MaterialData material(ShaderDescription shader) {
        return new MaterialData(
                "watch_material", shader.id(), Map.of("Glow", MaterialValue.scalar(0.5f)), RenderStateOverrides.NONE);
    }

    private static Mesh oneSlot() {
        float[] positions = {0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f};
        SubMesh only = new SubMesh(0, positions, new float[9], new float[6], null, null, null, new int[] {0, 1, 2});
        return new Mesh("watch_mesh", new String[0], new Matrix4f[0], new SubMesh[] {only});
    }

    /** A chain, each bone a step up from the one before. */
    private static Skeleton bones(String... names) {
        LocalPose bind = new LocalPose(names.length);
        Joint[] joints = new Joint[names.length];
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], i - 1);
            if (i > 0) {
                bind.setTranslation(i, 0f, 1f, 0f);
            }
        }
        return new Skeleton(joints, bind);
    }

    private static List<String> labels(Row track) {
        return track.children.stream().map(child -> child.label).toList();
    }

    private static List<String> controls(Row track) {
        return track.children.stream()
                .filter(child -> child.type != SequenceRowTypes.RIG_WEIGHT)
                .map(child -> child.label)
                .toList();
    }
}
