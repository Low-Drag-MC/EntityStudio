package com.lowdragmc.entitystudio.core.retarget;

import org.jetbrains.annotations.Nullable;

/**
 * Resolves {@link IKRetargeter} and {@link IKRig} assets at animation-graph bind time so {@code core/} remains
 * independent of {@code runtime/ESAssets}.
 */
public interface IKRetargetResolver {
    IKRetargetResolver NONE = new IKRetargetResolver() {
        @Override
        public @Nullable IKRetargeter resolveRetargeter(String ref) {
            return null;
        }

        @Override
        public @Nullable IKRig resolveRig(String ref) {
            return null;
        }
    };

    @Nullable
    IKRetargeter resolveRetargeter(String ref);

    @Nullable
    IKRig resolveRig(String ref);
}
