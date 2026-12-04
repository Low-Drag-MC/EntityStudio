package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What the Attach To dialog writes for the object picked: the game finds it by name, the first of that name depth
 * first, so a name another object has first would attach to that one.
 */
class AttachDialogTest {

    /** body / socket, arm / hand, and a second hand under the arm's sleeve. */
    private static ESObject body() {
        ESObject body = new ESObject("Body");
        body.addChild(new ESObject("socket"));
        ESObject arm = new ESObject("arm");
        arm.addChild(new ESObject("hand"));
        ESObject sleeve = new ESObject("sleeve");
        sleeve.addChild(new ESObject("hand"));
        arm.addChild(sleeve);
        body.addChild(arm);
        return body;
    }

    @Test
    void aNameOnlyOneObjectHasIsWrittenAsTheName() {
        ESObject body = body();
        ESObject socket = body.findByPath("socket");
        assertEquals("socket", AttachDialog.nameOf(body, socket));
        assertSame(socket, body.findByPath(AttachDialog.nameOf(body, socket)));
    }

    @Test
    void theRootIsWrittenBlank() {
        ESObject body = body();
        assertEquals("", AttachDialog.nameOf(body, body));
    }

    @Test
    void aNameAnotherObjectHasFirstIsWrittenAsAPathThatFindsThisOne() {
        ESObject body = body();
        ESObject second = body.findByPath("arm/sleeve/hand");
        String written = AttachDialog.nameOf(body, second);
        assertEquals("arm/sleeve/hand", written);
        assertSame(second, body.findByPath(written), "the path finds the hand picked, not the first hand");
        ESObject first = body.findByPath("arm/hand");
        assertEquals("hand", AttachDialog.nameOf(body, first), "the first of the name is still just its name");
    }

    @Test
    void anObjectOfAnotherTreeIsTheRoot() {
        assertEquals("", AttachDialog.nameOf(body(), new ESObject("elsewhere")));
    }

    @Test
    void aMountReadsAsItsPrefabAndItsId() {
        List<PreMount> pres = List.of(new PreMount("body", "es:player", ESMountFlags.SKIN));
        assertEquals("es:player@body", AttachDialog.label(pres, "body").getString());
        assertEquals("?@offhand", AttachDialog.label(pres, "offhand").getString(), "a mount no Pre-mount names");
        assertEquals(List.of("", "body", "offhand"), AttachDialog.mounts(pres, "offhand"));
        assertEquals(List.of("", "body"), AttachDialog.mounts(pres, ""));
    }
}
