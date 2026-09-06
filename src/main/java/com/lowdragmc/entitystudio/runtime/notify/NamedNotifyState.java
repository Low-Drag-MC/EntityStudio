package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NamedNotifyTarget;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * A named <b>window</b> for the Animation Blueprint: the Event Graph's
 * {@code On Anim Notify State Begin / Tick / End} entries with a matching (or empty) filter run.
 *
 * <p>⚠️ Unreal has no such thing — a skeleton notify is instant only, and a window needs a
 * {@code UAnimNotifyState} class (doc 27 §5-1). It is kept because the three entry nodes already
 * exist and an "is attacking" window in the graph should not cost the author a script asset.
 */
public final class NamedNotifyState extends ConfiguredStateNotify<Void> {

    public static final String ID = "es:notify_state";
    public static final NotifyType<NamedNotifyState> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, NamedNotifyState::new).build());

    @Configurable(name = "es.notify.name", tips = "es.notify.name.tips")
    private String name = "";

    public NamedNotifyState() {
    }

    public NamedNotifyState(String name) {
        this.name = name == null ? "" : name;
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return name;
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        String next = label == null ? "" : label;
        if (next.equals(name)) {
            return false;
        }
        name = next;
        return true;
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        forward(ctx);
        return null;
    }

    @Override
    public void tick(NotifyContext ctx, @Nullable Void state) {
        forward(ctx);
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {
        forward(ctx);
    }

    private static void forward(NotifyContext ctx) {
        NamedNotifyTarget target = ctx.namedTarget();
        if (target != null) {
            target.onNamedNotify(ctx);
        }
    }
}
