package com.lowdragmc.entitystudio.runtime.navigation;

import net.minecraft.world.phys.Vec3;

import java.util.function.Supplier;

/**
 * <b>Something navigation data is built around</b> — Unreal's {@code UNavigationInvokerComponent}
 * (doc 50 §4.13 ③: by default, navigation is built only around these).
 *
 * <p>Two radii, as Unreal's: sections within {@link #generationRadius()} are built, and a section
 * already built is kept until it is farther than {@link #removalRadius()} from every invoker — so a
 * body pacing on the edge does not have the same sections built and thrown away over and over.
 */
public interface NavInvoker {

    /** Where it is now. Asked on the server thread, about once a second. */
    Vec3 position();

    /** Within this many blocks, sections are built. */
    double generationRadius();

    /** Beyond this many blocks from every invoker, built sections are dropped. Never less than the other. */
    double removalRadius();

    /** False once it is gone — it is then forgotten. */
    default boolean isValid() {
        return true;
    }

    /** One at a place that may move, with fixed radii. */
    static NavInvoker following(Supplier<Vec3> position, double generationRadius, double removalRadius,
                                Supplier<Boolean> valid) {
        return new NavInvoker() {
            @Override
            public Vec3 position() {
                return position.get();
            }

            @Override
            public double generationRadius() {
                return generationRadius;
            }

            @Override
            public double removalRadius() {
                return Math.max(removalRadius, generationRadius);
            }

            @Override
            public boolean isValid() {
                return valid.get();
            }
        };
    }

    /** One that stays where it is. */
    static NavInvoker at(Vec3 position, double generationRadius, double removalRadius) {
        return following(() -> position, generationRadius, removalRadius, () -> true);
    }
}
