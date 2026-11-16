package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Draws whatever the wearer carries in one slot, at its object's transform: "the sword on this character's back" as an
 * object in the tree, parented to the bone that should carry it.
 *
 * <p>Nothing caches the stack: the slot is read at the draw, because an inventory changes without telling anybody and
 * the question costs a lookup. An empty slot draws nothing.
 *
 * <p>In the editor there is no entity, so the local player stands in ({@code VanillaDrawing.hostFor}). See
 * {@link EntityItemSlot} for what will surprise an author: a client knows only the equipment slots of an entity that is
 * not its own player.
 */
public class InventoryRendererComponent extends ItemRendererBase {

    public static final String TYPE = "inventory_renderer";

    /**
     * Which of the wearer's slots it draws — a hand, an armour slot, or one of its container's. A client knows only
     * the equipment slots of an entity that is not its own player.
     */
    @Configurable(name = "es.renderer.item_slot", tips = "es.renderer.item_slot.tips")
    @ScriptProperty(getter = "slot", setter = "setSlot", category = "es_rendering")
    private EntityItemSlot slot = EntityItemSlot.MAIN_HAND;

    /** Which of the container's slots, when Item Slot is Container; from 0. */
    // persisted but not configurable: the row exists for that one choice and is built in buildConfigurator, rather than
    // a number box that does nothing for seven of the eight choices
    @Persisted
    @ScriptProperty(getter = "containerSlot", setter = "setContainerSlot", category = "es_rendering")
    private int containerSlot;

    @Override
    public String type() {
        return TYPE;
    }

    public EntityItemSlot slot() {
        return slot;
    }

    /** Rebuilds the inspector: the container-index row exists for one value of this and not the others. */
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

    /** The hand the slot is, on this body — what {@link ItemDisplay#HELD} draws the item as held in. */
    @Override
    @Nullable
    protected HumanoidArm armOn(@Nullable Entity host) {
        return slot.armOn(host);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        if (slot != EntityItemSlot.CONTAINER) {
            return;
        }
        NumberConfigurator row = new NumberConfigurator(
                "es.renderer.container_slot",
                () -> containerSlot,
                value -> setContainerSlot(value.intValue()),
                0,
                false);
        row.setType(ConfigNumber.Type.INTEGER);
        row.setRange(0, Integer.MAX_VALUE);
        row.setWheel(1);
        row.setTips(Component.translatable("es.renderer.container_slot.tips"));
        father.addConfigurator(row);
    }
}
