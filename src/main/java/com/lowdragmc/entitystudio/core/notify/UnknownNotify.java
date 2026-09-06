package com.lowdragmc.entitystudio.core.notify;

import net.minecraft.nbt.CompoundTag;

/**
 * A notify of a type this build has not registered — an addon's, or a client-only kind on a
 * dedicated server.
 *
 * <p>It keeps the id and the bytes so that saving the asset again writes exactly what was read,
 * and it never fires: the dispatcher skips it, the editor draws it in the unknown colour and lets
 * the author move or delete it but not edit it. Whether it was a window is remembered from the
 * duration it came with, which is the one thing about it that can still be known.
 */
public final class UnknownNotify extends Notify {

    private final String typeId;
    private final NotifyType<UnknownNotify> type;
    private CompoundTag data = new CompoundTag();

    public UnknownNotify(String typeId, NotifyKind kind) {
        this.typeId = typeId;
        this.type = NotifyType.unknown(typeId, kind);
    }

    /** The id the asset named. */
    public String typeId() {
        return typeId;
    }

    @Override
    public NotifyType<?> type() {
        return type;
    }

    @Override
    public String label() {
        return typeId;
    }

    @Override
    public CompoundTag save() {
        return data.copy();
    }

    @Override
    public void load(CompoundTag tag) {
        this.data = tag == null ? new CompoundTag() : tag.copy();
    }
}
