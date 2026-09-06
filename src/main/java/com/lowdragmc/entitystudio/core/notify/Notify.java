package com.lowdragmc.entitystudio.core.notify;

import net.minecraft.nbt.CompoundTag;

/**
 * One placed notify's <b>instance data and behaviour</b> — the object Unreal instantiates from a
 * {@code UAnimNotify} / {@code UAnimNotifyState} class and stores on the event
 * ({@code FAnimNotifyEvent::Notify} / {@code NotifyStateClass}, {@code AnimTypes.h:301-304}).
 *
 * <p>Two things live here and nothing else: the author's settings for this placement — a sound,
 * a bone name, an offset, a script — and what to do when the playhead reaches it, through
 * {@link InstantNotify#notify} or {@link StateNotify}'s three moments. Where it sits (time,
 * duration, track) and how it is filtered (weight, chance, server) are the {@link NotifyEvent}'s.
 *
 * <p><b>Shared by every entity playing the asset</b>, as Unreal's is a const object per class: a
 * notify keeps no per-entity state in its fields. What differs per entity arrives in the
 * {@link NotifyContext}; what a state needs to remember between its begin and its end it returns
 * from {@link StateNotify#begin} and gets back in {@link StateNotify#end}.
 *
 * <p>{@code core} cannot name LDLib2's configurator classes, so persistence is two abstract
 * methods here; {@code runtime}'s {@code ConfiguredNotify} implements them from
 * {@code @Configurable} fields, which is also what draws the Details rows.
 */
public abstract class Notify {

    public abstract NotifyType<?> type();

    public final NotifyKind kind() {
        return type().kind();
    }

    /**
     * What the timeline writes on this notify's bar — {@code UAnimNotify::GetNotifyName}
     * ({@code AnimNotify.cpp:50}): a named notify says its name, a sound its sound, a script its
     * script. Empty means "use the type's display name".
     */
    public String label() {
        return "";
    }

    /**
     * Whether {@link #relabel} means anything here: a notify whose identity is a name the author
     * types (a named notify, a montage notify, a script with a tag). The editor offers those
     * names again under "Add Notify..." and lets a double-click on the bar retype them.
     */
    public boolean canRelabel() {
        return false;
    }

    /**
     * Sets the name a {@link #canRelabel() relabelable} notify carries.
     *
     * @return whether anything changed
     */
    public boolean relabel(String label) {
        return false;
    }

    public abstract CompoundTag save();

    public abstract void load(CompoundTag tag);

    /** An independent instance with the same settings — what the editor's undo snapshot and paste hold. */
    public Notify copy() {
        Notify made = type().create();
        made.load(save());
        return made;
    }

    @Override
    public String toString() {
        String label = label();
        return label.isEmpty() ? type().id() : type().id() + "(" + label + ")";
    }
}
