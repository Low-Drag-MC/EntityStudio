package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.ScaleModifier;
import com.lowdragmc.entitystudio.core.warp.WarpWindowSource;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Root Motion Scale</b> — Unreal's {@code UAnimNotifyState_MotionWarping} carrying a
 * {@code URootMotionModifier_Scale} ({@code RootMotionModifier.h:492-519}): the window over which
 * the animation's travel is multiplied, per axis in its own space. No target: a lunge that goes
 * twice as far, a dodge that goes half.
 */
public final class RootMotionScaleNotify extends ConfiguredStateNotify<Void> implements WarpWindowSource {

    public static final String ID = "es:root_motion_scale";
    public static final NotifyType<RootMotionScaleNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, RootMotionScaleNotify::new).build());

    @Configurable(name = "es.notify.warp.scale", tips = "es.notify.warp.scale.tips")
    private Vector3f scale = new Vector3f(1f, 1f, 1f);

    public RootMotionScaleNotify() {
    }

    public RootMotionScaleNotify(float x, float y, float z) {
        this.scale = new Vector3f(x, y, z);
    }

    public Vector3f scale() {
        return new Vector3f(scale);
    }

    @Override
    public RootMotionModifier warpModifier() {
        return new ScaleModifier(scale == null ? new Vector3f(1f) : scale);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /**
     * {@code ×2} when all three axes agree, {@code ×2/1/0.5} when they do not.
     *
     * <p>⚠️ Both arms of this used to read {@code s.x}, so a window that halved the vertical travel
     * was drawn on the timeline as an ordinary uniform {@code ×2} and the only way to find out
     * otherwise was to open its Details.
     */
    @Override
    public String label() {
        Vector3f s = scale == null ? new Vector3f(1f) : scale;
        return s.x == s.y && s.x == s.z
                ? String.format("×%.2g", s.x)
                : String.format("×%.2g/%.2g/%.2g", s.x, s.y, s.z);
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        return null;
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {
    }
}
