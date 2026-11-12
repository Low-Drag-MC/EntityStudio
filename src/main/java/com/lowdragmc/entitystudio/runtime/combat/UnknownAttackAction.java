package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * An attack action of a kind this build has not registered — an addon's, or one registered on only one
 * side. It keeps the id and the bytes, so saving the window again writes exactly what was read, and it
 * does nothing when a hit lands but say so once.
 */
public final class UnknownAttackAction extends AttackAction {

    private final AttackActionTypes.Type<UnknownAttackAction> type;
    private CompoundTag data = new CompoundTag();

    UnknownAttackAction(String id) {
        this.type = new AttackActionTypes.Type<>(id, () -> new UnknownAttackAction(id));
    }

    @Override
    public AttackActionTypes.Type<?> type() {
        return type;
    }

    @Override
    public void run(Hit hit) {
        WarnOnce.warn(
                "attack-action-unknown-" + type.id(),
                "[es] the attack '{}' has an action of the kind '{}', which nothing registered here — "
                        + "the hit landed and that action did nothing",
                hit.window(),
                type.id());
    }

    @Override
    public CompoundTag save() {
        return data.copy();
    }

    @Override
    public void load(@Nullable CompoundTag tag) {
        data = tag == null ? new CompoundTag() : tag.copy();
    }
}
