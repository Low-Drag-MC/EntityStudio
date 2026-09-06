package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.InstantNotify;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;

/**
 * An {@link InstantNotify} whose settings are its {@code @Configurable} fields — Unreal's
 * {@code UAnimNotify} subclass with {@code UPROPERTY(EditAnywhere)} members. The editor draws the
 * rows from the fields and the file carries them, from one declaration; see {@link NotifyPersistence}.
 */
public abstract class ConfiguredInstantNotify extends InstantNotify implements IConfigurable, IPersistedSerializable {

    @Override
    public CompoundTag save() {
        return NotifyPersistence.save(this);
    }

    @Override
    public void load(CompoundTag tag) {
        NotifyPersistence.load(this, tag);
    }
}
