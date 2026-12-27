package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.BlobShadowComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/** How wide a blob shadow is: a ring round the prefab's feet, where the game draws it, wherever its object is. */
public class BlobShadowGizmo implements IComponentGizmo<BlobShadowComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.blob_shadows";

    private static final int SEGMENTS = 48;

    @Override
    public void draw(BlobShadowComponent shadow, ESObject owner, GizmoContext context) {
        float radius = shadow.drawnRadius();
        if (!(radius > 0f)) {
            return;
        }
        Matrix4f feet = owner.transform()
                .localToWorld()
                .invert(new Matrix4f())
                .mulLocal(context.poseStack().last().pose());
        VertexConsumer lines = context.lines();
        float grey = context.selected() ? 0.9f : 0.45f;
        for (int i = 0; i < SEGMENTS; i++) {
            float from = i * Mth.TWO_PI / SEGMENTS;
            float to = (i + 1) * Mth.TWO_PI / SEGMENTS;
            RenderBufferUtils.drawLine(
                    feet,
                    lines,
                    Mth.cos(from) * radius,
                    0f,
                    Mth.sin(from) * radius,
                    Mth.cos(to) * radius,
                    0f,
                    Mth.sin(to) * radius,
                    grey,
                    grey,
                    grey,
                    1f,
                    grey,
                    grey,
                    grey,
                    1f);
        }
    }
}
