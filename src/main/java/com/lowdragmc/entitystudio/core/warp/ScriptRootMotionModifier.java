package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.util.WarnOnce;

/**
 * Hands the tick's root motion to user code — Unreal's {@code URootMotionModifier_Blueprintable}
 * ({@code RootMotionModifier.h:521-537}), whose {@code BP_ProcessRootMotion} a Blueprint subclass
 * implements. Here the subclass is a script event by name, reached through the
 * {@link RootMotionProcessor} the runtime binds on the context; nothing bound means the root
 * motion passes through, said once.
 */
public final class ScriptRootMotionModifier extends RootMotionModifier {

    /** The script event that rewrites the motion. */
    public final String event;

    public ScriptRootMotionModifier(String event) {
        this.event = event == null ? "" : event;
    }

    @Override
    public String kind() {
        return "script";
    }

    @Override
    public void process(WarpContext ctx, State state, float[] delta) {
        if (state.phase != Phase.ACTIVE) {
            return;
        }
        RootMotionProcessor processor = ctx.scriptProcessor;
        if (processor == null || !processor.process(event, ctx, delta)) {
            WarnOnce.warn("script-root-motion:" + ctx.window.source() + ":" + event,
                    "a script root motion window on '{}' names event '{}' and nothing answered it; "
                            + "the root motion passes through", ctx.window.source(), event);
        }
    }
}
