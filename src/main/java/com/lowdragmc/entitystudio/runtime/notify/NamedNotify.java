package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NamedNotifyTarget;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>A notify with a name and nothing else</b> — Unreal's skeleton notify, the kind "New Notify..."
 * creates ({@code SAnimNotifyPanel.cpp:1140}).
 *
 * <p>It goes to the Animation Blueprint: Unreal looks for a function called
 * {@code AnimNotify_<Name>} on the {@code UAnimInstance} ({@code AnimInstance.cpp:2071-2124});
 * here the Event Graph's {@code On Anim Notify} entries with a matching (or empty) filter run.
 * Nothing on the actor, nothing on a script — those are other types. A player with no Event Graph
 * (the single-clip component, a server) has no {@link NamedNotifyTarget}, and the notify reaches
 * nobody, which is what an {@code AnimNotify_} function that was never written does.
 */
public final class NamedNotify extends ConfiguredInstantNotify {

    public static final String ID = "es:notify";
    public static final NotifyType<NamedNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.INSTANT, NamedNotify::new).build());

    @Configurable(name = "es.notify.name", tips = "es.notify.name.tips")
    private String name = "";

    public NamedNotify() {
    }

    public NamedNotify(String name) {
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

    /** The name is the whole identity: the bar retypes it, "Add Notify..." offers it again. */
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
    public void notify(NotifyContext ctx) {
        NamedNotifyTarget target = ctx.namedTarget();
        if (target != null) {
            target.onNamedNotify(ctx);
        }
    }
}
