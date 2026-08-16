package com.lowdragmc.entitystudio.core.animgraph.expr;

import org.jetbrains.annotations.Nullable;

/**
 * The functions {@code core} can supply on its own: pure maths over floats and vectors, needing no
 * host and no Minecraft.
 *
 * <p>They exist as functions rather than instructions on purpose — each one is a node the library
 * gains for free, and the machine stays the size it is. Anything that has to <i>ask the world</i>
 * something (velocity, yaw, a bone's position) cannot live here; the host registers those.
 */
public final class NativeMath {

    private NativeMath() {
    }

    /** Idempotent — the host may call it on every setup without accumulating anything. */
    public static void registerAll() {
        register("es.lerp", new int[]{1, 1, 1}, 1, (host, regs, a, dst) -> {
            float t = regs[a + 2];
            regs[dst] = regs[a] + (regs[a + 1] - regs[a]) * (t < 0f ? 0f : Math.min(t, 1f));
        });
        register("es.distance", new int[]{3, 3}, 1, (host, regs, a, dst) -> {
            float dx = regs[a] - regs[a + 3];
            float dy = regs[a + 1] - regs[a + 4];
            float dz = regs[a + 2] - regs[a + 5];
            regs[dst] = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        });
        /* Signed, in degrees, about the Y axis — the question a locomotion graph actually asks
         * ("how far off my facing is my movement"), which an unsigned angle cannot answer. */
        register("es.yaw_between", new int[]{3, 3}, 1, (host, regs, a, dst) -> {
            float from = (float) Math.toDegrees(Math.atan2(-regs[a], regs[a + 2]));
            float to = (float) Math.toDegrees(Math.atan2(-regs[a + 3], regs[a + 5]));
            float difference = (to - from) % 360f;
            if (difference >= 180f) {
                difference -= 360f;
            }
            if (difference < -180f) {
                difference += 360f;
            }
            regs[dst] = difference;
        });
        register("es.cross", new int[]{3, 3}, 3, (host, regs, a, dst) -> {
            float ax = regs[a], ay = regs[a + 1], az = regs[a + 2];
            float bx = regs[a + 3], by = regs[a + 4], bz = regs[a + 5];
            // read every component before writing any: dst may overlap the arguments
            regs[dst] = ay * bz - az * by;
            regs[dst + 1] = az * bx - ax * bz;
            regs[dst + 2] = ax * by - ay * bx;
        });
        /** The horizontal part of a vector — what "speed" means when jumping must not count. */
        register("es.flatten", new int[]{3}, 3, (host, regs, a, dst) -> {
            float x = regs[a];
            float z = regs[a + 2];
            regs[dst] = x;
            regs[dst + 1] = 0f;
            regs[dst + 2] = z;
        });
    }

    private static void register(String name, int[] argWidths, int resultWidth, Body body) {
        NativeFunctions.register(new NativeFunction() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public int[] argWidths() {
                return argWidths.clone();
            }

            @Override
            public int resultWidth() {
                return resultWidth;
            }

            @Override
            public void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase) {
                body.invoke(host, regs, argsBase, dstBase);
            }
        });
    }

    private interface Body {
        void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase);
    }
}
