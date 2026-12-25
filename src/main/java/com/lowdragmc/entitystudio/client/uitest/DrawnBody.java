package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.Consumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What Minecraft's drawing of a body hands over, from the body's own place.
 *
 * @param topX        the middle of the corners in the upper half of the model, which is where a lean shows
 * @param topZ        as {@code topX}
 * @param nameUpright whether its name was drawn as if nothing had tilted it, and nothing was left tilted after
 */
public record DrawnBody(int count, float lowest, float highest, float topX, float topZ, boolean nameUpright) {

    /** Has {@code body} drawn, as this frame would, and nothing of it shown. */
    public static DrawnBody of(TestContext ctx, LivingEntity body) {
        return of(ctx, body, ctx.mc().getTimer().getGameTimeDeltaPartialTick(false));
    }

    /** {@link #of(TestContext, LivingEntity)} that far into the tick: 1 is how a screen draws one. */
    public static DrawnBody of(TestContext ctx, LivingEntity body, float partial) {
        Corners corners = new Corners();
        Corners ignored = new Corners();
        MultiBufferSource into = type -> type.format() == DefaultVertexFormat.NEW_ENTITY ? corners : ignored;
        PoseStack stack = new PoseStack();
        Matrix4f[] named = {null};
        Consumer<RenderNameTagEvent> name = event -> {
            if (event.getEntity() == body) {
                named[0] = new Matrix4f(event.getPoseStack().last().pose());
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderNameTagEvent.class, name);
        try {
            ctx.mc()
                    .getEntityRenderDispatcher()
                    .getRenderer(body)
                    .render(body, body.getYRot(), partial, stack, into, LightTexture.FULL_BRIGHT);
        } finally {
            NeoForge.EVENT_BUS.unregister(name);
        }
        Matrix4f still = new Matrix4f();
        boolean upright = named[0] != null
                && named[0].equals(still, 1e-5f)
                && stack.clear()
                && stack.last().pose().equals(still, 1e-5f);
        Vector3f top = corners.upper == 0 ? new Vector3f() : corners.sum.div(corners.upper);
        return new DrawnBody(corners.count, corners.lowest, corners.highest, top.x, top.z, upright);
    }

    public Vector3f top() {
        return new Vector3f(topX, 0f, topZ);
    }

    public boolean isUpright() {
        return nameUpright && Math.abs(topX) < 0.35f && Math.abs(topZ) < 0.35f && lowest > -0.1f;
    }

    private static final class Corners implements VertexConsumer {
        int count;
        float lowest = Float.MAX_VALUE;
        float highest = -Float.MAX_VALUE;
        final Vector3f sum = new Vector3f();
        int upper;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            count++;
            lowest = Math.min(lowest, y);
            highest = Math.max(highest, y);
            if (y > 1.2f) {
                upper++;
                sum.add(x, y, z);
            }
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }
}
