package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>What an object shows in the Hierarchy is its first component's icon.</b>
 *
 * <p>The Hierarchy row used to choose between two textures with
 * {@code getComponent(SkinnedMeshRendererComponent.class) != null} — one kind of component it had
 * been told about, and everything else lumped together. This is the table that replaced it, and the
 * two answers worth pinning are the ones with logic in them: a type nobody gave an icon falls back
 * rather than drawing nothing, and an object with no components has no icon of its own to offer.
 *
 * <p>The "first component" rule is the other half: it is what makes the row follow
 * {@code ESObject.setComponentIndex}, so moving a component to the top is how an author says
 * "this is what this object is".
 */
class ComponentIconsTest {

    private static final IGuiTexture MARKER = IGuiTexture.EMPTY;

    private static ESComponentType iconed;
    private static ESComponentType plain;

    @BeforeAll
    static void registerTypes() {
        iconed = ESComponents.register(ESComponentType.of("icon_a", () -> new Marker("icon_a")));
        plain = ESComponents.register(ESComponentType.of("icon_b", () -> new Marker("icon_b")));
        ComponentIcons.register(iconed, MARKER);
    }

    @Test
    void aRegisteredKindAnswersWithItsOwnIcon() {
        assertSame(MARKER, ComponentIcons.of(iconed));
    }

    @Test
    void aKindNobodyGaveAnIconFallsBack() {
        assertSame(
                ComponentIcons.DEFAULT, ComponentIcons.of(plain), "no icon must mean the default, not nothing to draw");
        assertSame(
                ComponentIcons.DEFAULT,
                ComponentIcons.of(ESComponents.of("icon_never_registered")),
                "and a type nobody registered at all has no index to look up");
    }

    @Test
    void anObjectShowsItsFirstComponent() {
        ESObject object = new ESObject("body");
        object.addComponent(new Marker("icon_b"));
        object.addComponent(new Marker("icon_a"));

        assertSame(ComponentIcons.DEFAULT, ComponentIcons.ofFirstComponent(object), "the first one is the plain one");

        object.setComponentIndex(object.components().get(1), 0);

        assertSame(
                MARKER,
                ComponentIcons.ofFirstComponent(object),
                "moving one to the top is how an author says what the object is");
    }

    @Test
    void anObjectWithNoComponentsHasNoIconOfItsOwn() {
        assertNull(
                ComponentIcons.ofFirstComponent(new ESObject("empty")),
                "null, so the caller can pick what a bare object looks like");
    }

    static final class Marker extends ESComponent {
        private final String id;

        Marker(String id) {
            this.id = id;
        }

        @Override
        public String type() {
            return id;
        }
    }
}
