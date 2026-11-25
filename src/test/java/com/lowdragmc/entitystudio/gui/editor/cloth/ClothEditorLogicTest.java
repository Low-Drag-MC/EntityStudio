package com.lowdragmc.entitystudio.gui.editor.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * What the cloth editor decides without drawing anything (doc 72 §5): the gradient's picked ends belong to one layer on
 * one part and go when either does; a new cloth's name has to be one a file can have; a mesh is the same mesh however
 * the library spells it.
 */
class ClothEditorLogicTest {

    private static ClothEditorState state() {
        SubMesh sheet = GridSheet.build(0, 3, 3, 1, 1, new Matrix4f(), 0);
        Mesh mesh = new Mesh("cloth", new String[] {"root"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {sheet});
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        asset.masks.add(new ClothMask("Drag", ClothTarget.DRAG, true, new float[asset.particleCount()]));
        return new ClothEditorState(new ClothDocument(asset), true);
    }

    @Test
    void theGradientsEndsGoWhenTheClothIsPutBack() {
        ClothEditorState state = state();
        state.gradientLows().add(3);
        state.gradientHighs().add(8);
        // an undo, a Remap Paint, a change of part: the points may be other points now, or none
        state.notifyReloaded();
        assertTrue(state.gradientLows().isEmpty());
        assertTrue(state.gradientHighs().isEmpty());
    }

    @Test
    void theGradientsEndsBelongToTheLayerAndThePartTheyWerePickedOn() {
        ClothEditorState state = state();
        ClothMask first = state.asset().masks.get(0),
                second = state.asset().masks.get(1);
        Object part = new Object(), rebuilt = new Object();
        state.gradientOn(first, part);
        state.gradientLows().add(3);
        state.gradientOn(first, part);
        assertTrue(state.gradientLows().contains(3), "the same layer on the same part: kept");
        state.gradientOn(first, rebuilt);
        assertTrue(state.gradientLows().isEmpty(), "the part made again (another part picked, a reimport)");
        state.gradientOn(first, rebuilt);
        state.gradientHighs().add(4);
        // the selected layer deleted: the one after it is at its place now
        state.gradientOn(second, rebuilt);
        assertTrue(state.gradientHighs().isEmpty(), "another layer");
    }

    @Test
    void aNewClothsNameIsOneAFileCanHave() {
        assertNull(NewClothDialog.nameProblem("Cape_cloth"));
        assertNull(NewClothDialog.nameProblem("cape cloth 2"));
        assertNull(NewClothDialog.nameProblem(""), "nothing typed: the default name");
        for (String bad :
                new String[] {"cape/one", "cape\\one", "a:b", "what?", "x*", "<cape>", "a|b", "\"q\"", ".."}) {
            assertNotNull(NewClothDialog.nameProblem(bad), bad);
        }
    }

    @Test
    void aMeshIsTheSameHoweverItIsSpelled() {
        // picked from the panel's registered folder, and written in Java by its id
        assertTrue(ClothParts.sameMeshRef("built-in(registered:es_player_slim)", "es_player_slim"));
        assertTrue(ClothParts.sameMeshRef("es_player_slim", "built-in(registered:es_player_slim)"));
        assertTrue(ClothParts.sameMeshRef("es_player_slim", "es_player_slim"));
        assertFalse(ClothParts.sameMeshRef("es_player_slim", "es_player_wide"));
        assertFalse(ClothParts.sameMeshRef("built-in(registered:es_player_slim)", "es_player_wide"));
    }

    @Test
    void theSkinBlendIsChosenLikeALayerAndSurvivesAnUndo() {
        ClothEditorState state = state();
        assertEquals(0, state.layerIndex());
        state.selectSkinBlend();
        assertTrue(state.paintingSkinBlend());
        assertNull(state.layer(), "not a layer");
        assertTrue(state.hasPaintTarget());
        state.notifyReloaded();
        assertTrue(state.paintingSkinBlend(), "still what is painted after an undo");
        state.selectLayer(1);
        assertFalse(state.paintingSkinBlend());
        assertEquals(ClothTarget.DRAG, state.layer().target);
    }
}
