package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * What an object draws in each perspective (doc 67 §6.3): its own setting, or the nearest ancestor's, or the root's
 * default — Minecraft's: drawn in third person, hidden from inside the body.
 */
class PerspectiveRenderTest {

    /** A body with a first-person rig under it, and a head under the body. */
    private record Tree(ESObject root, ESObject body, ESObject head, ESObject arms) {}

    private static Tree tree() {
        ESObject root = new ESObject("Root");
        ESObject body = new ESObject("Body");
        ESObject head = new ESObject("Head");
        ESObject arms = new ESObject("Arms");
        root.addChild(body);
        body.addChild(head);
        root.addChild(arms);
        return new Tree(root, body, head, arms);
    }

    @Test
    void leftAloneATreeDrawsAsMinecraftDoes() {
        Tree tree = tree();
        assertEquals(ThirdPersonRender.DRAW, tree.head().thirdPersonRenderInTree(), "drawn in third person");
        assertEquals(FirstPersonRender.HIDE, tree.head().firstPersonRenderInTree(), "and not from inside the body");
        assertTrue(PerspectivePass.THIRD_PERSON.draws(ThirdPersonRender.DRAW, FirstPersonRender.HIDE));
        assertFalse(PerspectivePass.FIRST_PERSON_WORLD.draws(ThirdPersonRender.DRAW, FirstPersonRender.HIDE));
        assertFalse(PerspectivePass.FIRST_PERSON_LAYER.draws(ThirdPersonRender.DRAW, FirstPersonRender.HIDE));
    }

    /**
     * The three set-ups the settings are for: the body seen from inside with its head left out, and a first-person rig
     * of its own that only the inside sees.
     */
    @Test
    void settingsPassDownAndAChildMaySayOtherwise() {
        Tree tree = tree();
        tree.body().setFirstPersonRender(FirstPersonRender.LAYER);
        tree.head().setFirstPersonRender(FirstPersonRender.HIDE);
        tree.arms().setThirdPersonRender(ThirdPersonRender.HIDE);
        tree.arms().setFirstPersonRender(FirstPersonRender.LAYER);

        assertEquals(FirstPersonRender.LAYER, tree.body().firstPersonRenderInTree());
        assertEquals(FirstPersonRender.HIDE, tree.head().firstPersonRenderInTree(), "the head says otherwise");
        assertEquals(ThirdPersonRender.DRAW, tree.head().thirdPersonRenderInTree(), "and inherits the rest");
        assertEquals(ThirdPersonRender.HIDE, tree.arms().thirdPersonRenderInTree(), "the rig is the inside's alone");

        ESObject hand = new ESObject("Hand");
        tree.arms().addChild(hand);
        assertEquals(FirstPersonRender.LAYER, hand.firstPersonRenderInTree(), "and what hangs off it goes with it");
        assertEquals(ThirdPersonRender.HIDE, hand.thirdPersonRenderInTree());
    }

    /** Saved and copied as the switches are — a prefab instantiated is a copy of its template. */
    @Test
    void theSettingsAreSavedAndCopied() {
        Tree tree = tree();
        tree.arms().setThirdPersonRender(ThirdPersonRender.HIDE);
        tree.arms().setFirstPersonRender(FirstPersonRender.LAYER);

        ESObject copy = tree.root().copy();
        ESObject arms = copy.childObjects().get(1);
        assertEquals("Arms", arms.name());
        assertEquals(ThirdPersonRender.HIDE, arms.thirdPersonRender());
        assertEquals(FirstPersonRender.LAYER, arms.firstPersonRender());
        assertEquals(ThirdPersonRender.INHERIT, copy.thirdPersonRender(), "left alone stays inheriting");

        ESObject applied = new ESObject("Other");
        applied.applyOwnProperties(tree.arms().ownProperties());
        assertEquals(FirstPersonRender.LAYER, applied.firstPersonRender(), "an override applies them too");
        CompoundTag plain = new ESObject("Plain").ownProperties();
        assertFalse(plain.contains("firstPerson"), "left alone, nothing is written, as a re-saved old file expects");
        applied.applyOwnProperties(plain);
        assertEquals(
                FirstPersonRender.INHERIT,
                applied.firstPersonRender(),
                "and absent applies as inheriting over a set one");
    }
}
