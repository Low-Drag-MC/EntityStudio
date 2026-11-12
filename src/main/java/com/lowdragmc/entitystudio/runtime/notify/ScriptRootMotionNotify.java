package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.ScriptRootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.WarpWindowSource;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Script Root Motion</b> — Unreal's {@code UAnimNotifyState_MotionWarping} carrying a
 * {@code URootMotionModifier_Blueprintable} ({@code RootMotionModifier.h:521-537}): the window over
 * which a script's {@code On Root Motion} entry of this {@link #event} name rewrites each tick's
 * travel through {@code Set Root Motion}. Nothing answering means the travel passes through, said
 * once.
 */
public final class ScriptRootMotionNotify extends ConfiguredStateNotify<Void>
        implements WarpWindowSource, RelabelableByName {

    public static final String ID = "es:script_root_motion";
    public static final NotifyType<ScriptRootMotionNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, ScriptRootMotionNotify::new)
                    .build());

    @Configurable(name = "es.notify.warp.event", tips = "es.notify.warp.event.tips")
    private String event = "";

    public ScriptRootMotionNotify() {}

    public ScriptRootMotionNotify(String event) {
        this.event = event == null ? "" : event;
    }

    @Override
    public RootMotionModifier warpModifier() {
        return new ScriptRootMotionModifier(event);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return event;
    }

    @Override
    public String name() {
        return event;
    }

    @Override
    public void setName(String name) {
        this.event = name == null ? "" : name;
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        return relabelName(label);
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        return null;
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {}
}
