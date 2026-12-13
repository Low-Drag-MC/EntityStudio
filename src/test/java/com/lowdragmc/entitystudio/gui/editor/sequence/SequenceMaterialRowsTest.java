package com.lowdragmc.entitystudio.gui.editor.sequence;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceMaterialRows.Keyed;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceMaterialRows.Listed;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ParameterKind;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * What a material parameters or custom data row lists from its renderer's materials, and how its channels follow the
 * list. The rows on a body's renderer in the editor, and a first key starting from the value listed, are the uitest's
 * ({@code es_sequence_material}): the body is a prefab from the editor's library.
 */
class SequenceMaterialRowsTest {

    private static final ShaderDescription FIRST = new ShaderDescription(
            "estest:seq_rows_first",
            List.of(
                    MaterialParam.scalar("Glow", 0.25f, 0f, 1f),
                    MaterialParam.color("Tint", 0.2f, 0.4f, 0.6f, 1f),
                    new MaterialParam("Offset", MaterialParamType.VEC3, MaterialValue.vec3(1f, 2f, 3f), 0f, 0f, null),
                    new MaterialParam("Wind", MaterialParamType.VEC2, MaterialValue.vec2(0.5f, 0.5f), 0f, 0f, null),
                    MaterialParam.texture(BuiltinShaders.BASE_COLOR),
                    MaterialParam.bool("Lit", true),
                    new MaterialParam("Fade", MaterialParamType.FLOAT, MaterialValue.scalar(0f), 0f, 0f, null, "", 4),
                    new MaterialParam(
                            "Shade", MaterialParamType.COLOR, MaterialValue.color(1f, 1f, 1f, 1f), 0f, 0f, null, "", 8),
                    new MaterialParam(
                            "Sway", MaterialParamType.VEC2, MaterialValue.vec2(0f, 0f), 0f, 0f, null, "", 34)),
            BuiltinShaders.LIT.defaults());

    private static final ShaderDescription SECOND = new ShaderDescription(
            "estest:seq_rows_second",
            List.of(
                    MaterialParam.scalar("Glow", 0.9f, 0f, 1f),
                    MaterialParam.color("Rim", 1f, 0f, 0f, 1f),
                    new MaterialParam("Pulse", MaterialParamType.FLOAT, MaterialValue.scalar(0f), 0f, 0f, null, "", 4)),
            BuiltinShaders.LIT.defaults());

    private static final ShaderDescription OVERLAY = new ShaderDescription(
            "estest:seq_rows_overlay",
            List.of(
                    MaterialParam.scalar("Flash", 1f, 0f, 1f),
                    // a colour of a name the slots' materials have as a number: the renderer keeps the two apart
                    MaterialParam.color("Glow", 0f, 0f, 0f, 1f),
                    new MaterialParam("Fade", MaterialParamType.FLOAT, MaterialValue.scalar(0f), 0f, 0f, null, "", 4)),
            BuiltinShaders.LIT.defaults());

    private static final String BODY = "estest:seq_rows_body";

    @BeforeEach
    void installTheLibrary() {
        Shaders.register(FIRST);
        Shaders.register(SECOND);
        Shaders.register(OVERLAY);
        ESAssets.installClient(library(twoSlots()).build());
    }

    private static ESAssets.Builder library(Mesh mesh) {
        return ESAssets.builder()
                .put(ESAssetKinds.MESH, "two_slots", mesh)
                .put(
                        ESAssetKinds.MATERIAL,
                        "first",
                        new MaterialData(
                                "first",
                                FIRST.id(),
                                Map.of("Glow", MaterialValue.scalar(0.5f)),
                                RenderStateOverrides.NONE))
                .put(
                        ESAssetKinds.MATERIAL,
                        "second",
                        new MaterialData("second", SECOND.id(), Map.of(), RenderStateOverrides.NONE))
                .put(
                        ESAssetKinds.MATERIAL,
                        "overlay",
                        new MaterialData("overlay", OVERLAY.id(), Map.of(), RenderStateOverrides.NONE));
    }

    @AfterEach
    void takeItOut() {
        ESAssets.installClient(null);
    }

    /**
     * Two slots, the first's material setting its Glow itself, the second's its own; an overlay over both. In no tree,
     * as a body's prefab template is in the editor: it resolves nothing itself, and is read through the library.
     */
    private static MeshRendererComponent renderer() {
        MeshRendererComponent renderer = new MeshRendererComponent();
        renderer.setMeshName("two_slots");
        renderer.setMaterials(new String[] {"first", "second"});
        renderer.setOverlayMaterials(List.of("overlay"), false, 0);
        assertTrue(
                renderer.mesh() == null && renderer.materialForSlot(0) == null,
                "in no tree, it resolves nothing itself");
        return renderer;
    }

    private static Mesh twoSlots() {
        float[] positions = {0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f};
        SubMesh first = new SubMesh(0, positions, new float[9], new float[6], null, null, null, new int[] {0, 1, 2});
        SubMesh second = new SubMesh(1, positions, new float[9], new float[6], null, null, null, new int[] {0, 1, 2});
        return new Mesh("two_slots", new String[0], new Matrix4f[0], new SubMesh[] {first, second});
    }

    private static List<String> names(List<Listed> listed) {
        return listed.stream().map(Listed::name).toList();
    }

    @Test
    void aSlotListsWhatItsSectionsAreDrawnWithAndAllOfThemEverything() {
        MeshRendererComponent renderer = renderer();
        assertEquals(2, SequenceMaterialRows.slotCount(renderer));

        List<Listed> first = SequenceMaterialRows.materialParameters(renderer, 0);
        assertEquals(
                List.of("Glow", "Tint", "Offset", "Flash", "Glow"),
                names(first),
                "⭐ the slot's material then the overlay over it; no two-number vector, texture, switch, or number"
                        + " read from custom data");
        assertEquals(
                List.of(
                        ParameterKind.SCALAR,
                        ParameterKind.COLOR,
                        ParameterKind.VECTOR3,
                        ParameterKind.SCALAR,
                        ParameterKind.COLOR),
                first.stream().map(Listed::kind).toList(),
                "a colour named as a number is: the renderer keeps the two apart");
        assertArrayEquals(new float[] {0.5f}, first.get(0).own(), "the material's own value, over its shader's");
        assertArrayEquals(new float[] {0.2f, 0.4f, 0.6f, 1f}, first.get(1).own());
        assertArrayEquals(new float[] {1f, 2f, 3f}, first.get(2).own());

        List<Listed> second = SequenceMaterialRows.materialParameters(renderer, 1);
        assertEquals(List.of("Glow", "Rim", "Flash", "Glow"), names(second));
        assertArrayEquals(new float[] {0.9f}, second.get(0).own(), "its own material's");

        List<Listed> all = SequenceMaterialRows.materialParameters(renderer, MeshRendererBase.ALL_SLOTS);
        assertEquals(
                List.of("Glow", "Tint", "Offset", "Flash", "Glow", "Rim"),
                names(all),
                "each once, the first material's value for one both have");
        assertArrayEquals(new float[] {0.5f}, all.get(0).own());
        assertEquals(List.of(), SequenceMaterialRows.materialParameters(renderer, 5), "a slot the mesh has not got");
    }

    @Test
    void customDataIsListedOnceARunByWhereItStartsNamedByWhatReadsIt() {
        MeshRendererComponent renderer = renderer();
        renderer.setCustomPrimitiveDataFloat(4, 0.7f);
        List<Listed> listed = SequenceMaterialRows.customData(renderer);
        assertEquals(List.of(4, 8, 34), listed.stream().map(Listed::index).toList());
        assertEquals(
                List.of("Fade, Pulse", "Shade", "Sway"),
                names(listed),
                "⭐ one run read by two parameters is one channel, each name once though the overlay reads it too");
        assertEquals(
                List.of(ParameterKind.SCALAR, ParameterKind.COLOR, ParameterKind.VECTOR2),
                listed.stream().map(Listed::kind).toList());
        assertArrayEquals(new float[] {0.7f}, listed.get(0).own(), "what the renderer holds there");
        assertArrayEquals(new float[] {0f, 0f, 0f, 0f}, listed.get(1).own(), "nothing held, nothing");
    }

    @Test
    void theChannelsFollowTheListKeepingWhatIsKeyed() {
        Row track = SequenceRowTypes.create(SequenceRowTypes.MATERIAL_PARAMETERS);
        Listed glow = new Listed("Glow", ParameterKind.SCALAR, -1, new float[] {0.5f});
        Listed tint = new Listed("Tint", ParameterKind.COLOR, -1, new float[] {1f, 1f, 1f, 1f});
        assertTrue(SequenceMaterialRows.order(track, List.of(glow, tint)));
        assertEquals(
                List.of("Glow", "Tint"),
                track.children.stream().map(row -> row.label).toList());
        assertEquals("material_scalar", track.children.get(0).type.id());
        assertFalse(SequenceMaterialRows.order(track, List.of(glow, tint)), "nothing to change");

        Row keyedGlow = track.children.get(0);
        keyedGlow.add(new Point(1f));
        Row emptyTint = track.children.get(1);
        Listed rim = new Listed("Rim", ParameterKind.COLOR, -1, new float[] {1f, 0f, 0f, 1f});
        Listed glowColour = new Listed("Glow", ParameterKind.COLOR, -1, new float[] {0f, 0f, 0f, 1f});
        assertTrue(SequenceMaterialRows.order(track, List.of(rim, glowColour)));
        assertEquals(
                List.of("Rim", "Glow", "Glow"),
                track.children.stream().map(row -> row.label).toList(),
                "⭐ the list first, then the keyed one it no longer has; the empty one it has not got dropped");
        assertEquals("material_color", track.children.get(1).type.id(), "a colour of the name is another channel");
        assertSame(keyedGlow, track.children.get(2), "the keyed one kept as it was");
        assertFalse(track.children.contains(emptyTint));
    }

    @Test
    void customDataChannelsAreWhereTheyStartAndSaySo() {
        Row track = SequenceRowTypes.create(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA);
        Row keyed = SequenceRowTypes.customDataChannel(ParameterKind.COLOR, 8);
        keyed.add(new Point(0f));
        track.children.add(keyed);
        Listed shade = new Listed("Shade", ParameterKind.COLOR, 8, new float[] {1f, 1f, 1f, 1f});
        Listed fade = new Listed("Fade, Pulse", ParameterKind.SCALAR, 4, new float[] {0f});
        assertTrue(SequenceMaterialRows.order(track, List.of(fade, shade)));
        assertEquals(
                List.of("[4] Fade, Pulse", "[8] Shade"),
                track.children.stream().map(row -> row.label).toList());
        assertSame(keyed, track.children.get(1), "found by where it starts, named by what reads it");
        assertTrue(SequenceMaterialRows.order(track, List.of(fade)), "renamed, though the rows are the same");
        assertEquals(
                List.of("[4] Fade, Pulse", "[8]"),
                track.children.stream().map(row -> row.label).toList(),
                "keyed, it stays when nothing reads it any more, named by where it starts alone");
        Listed renamed = new Listed("Shadow", ParameterKind.COLOR, 8, new float[] {1f, 1f, 1f, 1f});
        assertTrue(SequenceMaterialRows.order(track, List.of(fade, renamed)));
        assertEquals("[8] Shadow", track.children.get(1).label);
    }

    /**
     * A renderer and slot another row of the kind keys is offered by neither the + menu nor Details; what Details
     * compares every tick to list them again moves with the body and the other rows of the kind, and with nothing else.
     */
    @Test
    void whatAnotherRowKeysIsNotOfferedAndTheListFollowsTheBody() {
        Mesh mesh = twoSlots();
        ESObject body = new ESObject("body");
        body.addComponent(renderer());
        body.addComponent(renderer());
        ESAssets.installClient(
                library(mesh).put(ESAssetKinds.PREFAB, BODY, body).build());
        Slot slot = SequenceDocument.of(Sequence.builder().duration(4f).build())
                .addSlot(SequenceBinding.Kind.ROLE, "actor");
        slot.prefab = BODY;
        List<ComponentPath> renderers = SequenceMaterialRows.renderersOf(slot);
        assertEquals(2, renderers.size());
        ComponentPath first = renderers.get(0);

        Row one = materialRow(slot, first, 0);
        Row all = materialRow(slot, first, MeshRendererBase.ALL_SLOTS);
        Row data = SequenceRowTypes.create(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA);
        SequenceRowTypes.putComponent(data.settings, first);
        slot.rows.add(data);

        assertEquals(
                Set.of(new Keyed(first, MeshRendererBase.ALL_SLOTS)),
                SequenceMaterialRows.keyedByOthers(slot, one.settings, SequenceRowTypes.MATERIAL_PARAMETERS),
                "⭐ the other row's, not its own");
        assertEquals(
                Set.of(new Keyed(first, 0), new Keyed(first, MeshRendererBase.ALL_SLOTS)),
                SequenceMaterialRows.keyedByOthers(slot, null, SequenceRowTypes.MATERIAL_PARAMETERS),
                "the + menu's: every row's");
        assertEquals(
                Set.of(new Keyed(first, MeshRendererBase.ALL_SLOTS)),
                SequenceMaterialRows.keyedByOthers(slot, null, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA),
                "a data row keys its renderer whole");
        assertEquals(
                Set.of(),
                SequenceMaterialRows.keyedByOthers(slot, data.settings, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA));

        MeshRendererBase drawn = SequenceMaterialRows.rendererOf(slot, first);
        List<Object> listed = SequenceMaterialRows.offeredFrom(slot, one.settings, drawn);
        assertEquals(listed, SequenceMaterialRows.offeredFrom(slot, one.settings, drawn), "nothing changed");
        SequenceRowTypes.putComponent(data.settings, renderers.get(1));
        assertEquals(
                listed,
                SequenceMaterialRows.offeredFrom(slot, one.settings, drawn),
                "a row of another kind changes nothing it offers");

        all.settings.put(SequenceRowTypes.MATERIAL_SLOT, 1);
        List<Object> otherMoved = SequenceMaterialRows.offeredFrom(slot, one.settings, drawn);
        assertNotEquals(listed, otherMoved, "⭐ another row of its kind chose another slot");

        Mesh again = twoSlots();
        ESAssets.installClient(
                library(again).put(ESAssetKinds.PREFAB, BODY, body).build());
        List<Object> reimported = SequenceMaterialRows.offeredFrom(slot, one.settings, drawn);
        assertNotEquals(otherMoved, reimported, "⭐ the mesh imported again, maybe with other slots");

        ESObject saved = new ESObject("body");
        saved.addComponent(renderer());
        ESAssets.installClient(
                library(again).put(ESAssetKinds.PREFAB, BODY, saved).build());
        List<Object> resaved = SequenceMaterialRows.offeredFrom(slot, one.settings, drawn);
        assertNotEquals(reimported, resaved, "⭐ the body's prefab saved again");

        slot.prefab = "estest:seq_rows_other";
        assertNotEquals(resaved, SequenceMaterialRows.offeredFrom(slot, one.settings, drawn), "another stand-in");
    }

    private static Row materialRow(Slot slot, ComponentPath renderer, int at) {
        Row row = SequenceRowTypes.create(SequenceRowTypes.MATERIAL_PARAMETERS);
        SequenceRowTypes.putComponent(row.settings, renderer);
        row.settings.put(SequenceRowTypes.MATERIAL_SLOT, at);
        slot.rows.add(row);
        return row;
    }
}
