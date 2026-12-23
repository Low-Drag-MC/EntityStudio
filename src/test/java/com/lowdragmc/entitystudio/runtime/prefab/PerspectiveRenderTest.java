package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.fx.EffectPerspectiveSettings;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import org.junit.jupiter.api.Test;

/**
 * What a renderer draws in each perspective (doc 67 §6.3): its own settings, which left alone are Minecraft's —
 * drawn in third person, hidden from inside the body.
 */
class PerspectiveRenderTest {

    /** A renderer with nothing but its perspective settings. */
    static final class Renderer extends ESComponent implements PerspectiveRenderer {
        final PerspectiveSettings settings = new PerspectiveSettings();

        @Override
        public String type() {
            return "test_renderer";
        }

        @Override
        public ThirdPersonRender thirdPersonRender() {
            return settings.thirdPerson;
        }

        @Override
        public FirstPersonRender firstPersonRender() {
            return settings.firstPerson;
        }
    }

    /** Something a mod drew that says nothing about perspectives. */
    static final class Unspoken extends ESComponent {
        @Override
        public String type() {
            return "test_unspoken";
        }
    }

    @Test
    void leftAloneARendererDrawsAsMinecraftDoes() {
        Renderer renderer = new Renderer();
        assertTrue(PerspectivePass.THIRD_PERSON.draws(renderer), "drawn in third person");
        assertFalse(PerspectivePass.FIRST_PERSON_WORLD.draws(renderer), "and not from inside the body");
        assertFalse(PerspectivePass.FIRST_PERSON_LAYER.draws(renderer));
    }

    /** A drawn component that is not a perspective renderer is drawn as Minecraft draws a body. */
    @Test
    void aRendererThatSaysNothingIsMinecraftsBody() {
        Unspoken other = new Unspoken();
        assertTrue(PerspectivePass.THIRD_PERSON.draws(other));
        assertFalse(PerspectivePass.FIRST_PERSON_WORLD.draws(other));
        assertFalse(PerspectivePass.FIRST_PERSON_LAYER.draws(other));
    }

    /**
     * The set-ups the settings are for: the body seen from inside, in the level or in the layer, and a first-person
     * model of its own that only the inside sees. Each first-person choice is in exactly one pass.
     */
    @Test
    void eachChoiceIsInItsOwnPass() {
        Renderer body = new Renderer();
        body.settings.firstPerson = FirstPersonRender.WORLD;
        assertTrue(PerspectivePass.THIRD_PERSON.draws(body));
        assertTrue(PerspectivePass.FIRST_PERSON_WORLD.draws(body));
        assertFalse(PerspectivePass.FIRST_PERSON_LAYER.draws(body));

        body.settings.firstPerson = FirstPersonRender.LAYER;
        assertFalse(PerspectivePass.FIRST_PERSON_WORLD.draws(body));
        assertTrue(PerspectivePass.FIRST_PERSON_LAYER.draws(body));

        Renderer arms = new Renderer();
        arms.settings.thirdPerson = ThirdPersonRender.HIDE;
        arms.settings.firstPerson = FirstPersonRender.LAYER;
        assertFalse(PerspectivePass.THIRD_PERSON.draws(arms), "the inside's alone");
        assertTrue(PerspectivePass.FIRST_PERSON_LAYER.draws(arms));
    }

    /**
     * An effect shown in the world from inside asks for the body to be drawn there, as a renderer would — or the body
     * is not drawn, not animated, and an effect on a bone hangs where the pose was last drawn.
     */
    @Test
    void anEffectShownFromInsideAsksForTheBodyInTheWorld() {
        PhotonFxPlayerComponent fx = new PhotonFxPlayerComponent();
        assertFalse(PerspectivePass.FIRST_PERSON_WORLD.draws(fx), "as it comes, nothing from inside");
        fx.perspectiveSettings().firstPerson = FirstPersonEffect.WORLD;
        assertTrue(PerspectivePass.FIRST_PERSON_WORLD.draws(fx));
        assertFalse(PerspectivePass.FIRST_PERSON_LAYER.draws(fx), "an effect has no first-person layer");
    }

    /** An effect is shown or hidden whole: as the body is drawn unless it says otherwise. */
    @Test
    void anEffectIsShownAsItsBodyIsDrawn() {
        EffectPerspectiveSettings effect = new EffectPerspectiveSettings();
        assertTrue(effect.shown(false), "shown in third person");
        assertFalse(effect.shown(true), "not from inside the body");
        effect.firstPerson = FirstPersonEffect.WORLD;
        assertTrue(effect.shown(true));
        effect.thirdPerson = ThirdPersonRender.HIDE;
        assertFalse(effect.shown(false));
    }
}
