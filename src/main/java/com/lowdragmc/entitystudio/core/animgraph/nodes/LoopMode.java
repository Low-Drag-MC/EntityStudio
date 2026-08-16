package com.lowdragmc.entitystudio.core.animgraph.nodes;

/** Sequence Player loop override: respect the clip's own flag, or force looping/one-shot. */
public enum LoopMode {
    USE_CLIP,
    LOOP,
    ONCE;

    public static LoopMode parse(String value, LoopMode fallback) {
        if (value == null) return fallback;
        return switch (value) {
            case "UseClip", "use_clip" -> USE_CLIP;
            case "Loop", "loop" -> LOOP;
            case "Once", "once" -> ONCE;
            default -> fallback;
        };
    }
}
