package com.lowdragmc.entitystudio.runtime.light;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LightComponentTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    @AfterEach
    void noBackend() {
        Lights.install(null);
    }

    @Test
    void aLightUnderAHiddenObjectGoesOutAndComesBackWithIt() {
        int[] lit = new int[1];
        Lights.install(() -> {
            lit[0]++;
            return new Lights.Light() {
                @Override
                public void set(
                        LightComponent component, double x, double y, double z, float dirX, float dirY, float dirZ) {}

                @Override
                public void remove() {
                    lit[0]--;
                }
            };
        });
        ESObject root = new ESObject("Root");
        ESObject lamp = new ESObject("Lamp");
        LightComponent light = new LightComponent();
        lamp.addComponent(light);
        root.addChild(lamp);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);

        light.updateFrame(0.05f);
        assertTrue(light.isDrawn());
        root.setVisible(false);
        light.updateFrame(0.05f);
        assertFalse(light.isDrawn());
        assertEquals(0, lit[0], "taken off what draws it, not only forgotten");
        root.setVisible(true);
        light.updateFrame(0.05f);
        assertTrue(light.isDrawn());
        assertEquals(1, lit[0]);
    }
}
