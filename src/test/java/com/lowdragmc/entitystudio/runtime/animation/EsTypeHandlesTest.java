package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertNotSame;

import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import org.junit.jupiter.api.Test;

class EsTypeHandlesTest {

    /** An Axis 2D input action's Value pin is drawn with a type icon, as the scalar pins beside it are. */
    @Test
    void theVector2DPinHasAnIcon() {
        EsTypeHandles.init();
        assertNotSame(IGuiTexture.EMPTY, KGTypeHandles.VEC2.getIcon());
    }
}
