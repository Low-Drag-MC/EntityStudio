package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Draws <b>whatever the wearer is carrying in one slot</b>, at its object's transform.
 *
 * <p>The equipment case, and the reason it is a component rather than a feature of the character:
 * "the sword on this character's back" is an object in the tree like any other, parented to whatever
 * bone should carry it, and it follows that bone because its parent does. Swap the sword in the
 * entity's hand and the drawing follows on the next frame — nothing caches the stack, because the
 * question is asked once per frame anyway and an inventory changes without telling anybody.
 *
 * <p>Nothing is drawn when the slot is empty, which is the point: an author places this once, and a
 * character with an empty hand has an empty hand.
 *
 * <h2>In the editor there is no entity</h2>
 *
 * <p>So the drawer substitutes the local player ({@code client/prefab/ItemDrawer}) — the preview
 * shows whatever <i>you</i> are holding. That makes the row worth looking at while authoring instead
 * of permanently blank, and it is a preview substitution only: a tree in the world with no host
 * draws nothing.
 *
 * <p>⚠️ See {@link EntityItemSlot} for the one thing that will surprise an author: a client knows
 * only the equipment slots of an entity that is not its own player.
 */
public class InventoryRendererComponent extends ItemRendererBase {

    public static final String TYPE = "inventory_renderer";

    @Configurable(name = "entitystudio.renderer.item_slot", tips = "entitystudio.renderer.item_slot.tips")
    private EntityItemSlot slot = EntityItemSlot.MAIN_HAND;

    /**
     * Which slot of the entity's inventory, when {@link #slot} is {@link EntityItemSlot#CONTAINER}.
     *
     * <p>Persisted but not annotated as configurable: the row only exists for that one choice, so it
     * is built in {@link #buildConfigurator} instead. A number box that does nothing for seven of the
     * eight choices is exactly the kind of row this project has paid for before.
     */
    @Persisted
    private int containerSlot;

    @Override
    public String type() {
        return TYPE;
    }

    public EntityItemSlot slot() {
        return slot;
    }

    /** ⚠️ Rebuilds the inspector: the container-index row exists for one value of this and not the others. */
    @ConfigSetter(field = "slot")
    public void setSlot(EntityItemSlot slot) {
        EntityItemSlot next = slot == null ? EntityItemSlot.MAIN_HAND : slot;
        if (next == this.slot) {
            return;
        }
        this.slot = next;
        InspectorRefresh.request();
    }

    public int containerSlot() {
        return containerSlot;
    }

    public void setContainerSlot(int containerSlot) {
        this.containerSlot = Math.max(0, containerSlot);
    }

    @Override
    public ItemStack stackFor(@Nullable Entity host) {
        return slot.from(host, containerSlot);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        if (slot != EntityItemSlot.CONTAINER) {
            return;
        }
        NumberConfigurator row = new NumberConfigurator("entitystudio.renderer.container_slot",
                () -> containerSlot, value -> setContainerSlot(value.intValue()), 0, false);
        row.setType(ConfigNumber.Type.INTEGER);
        row.setRange(0, Integer.MAX_VALUE);
        row.setWheel(1);
        row.setTips(net.minecraft.network.chat.Component
                .translatable("entitystudio.renderer.container_slot.tips"));
        father.addConfigurator(row);
    }
}
