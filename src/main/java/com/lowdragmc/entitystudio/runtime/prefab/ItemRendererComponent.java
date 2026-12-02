package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.RegistrySearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.util.List;
import lombok.NonNull;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Draws one item the author chose at its object's transform: a torch on a belt, a lantern on a hook. The stack is part
 * of the prefab, so every entity spawned from it carries the same one; that is the difference from
 * {@link InventoryRendererComponent}.
 */
public class ItemRendererComponent extends ItemRendererBase {

    public static final String TYPE = "item_renderer";

    /**
     * The item it draws, with its data components — damage, enchantments, a custom name: a glowing sword and a
     * plain one are different pictures. Empty draws nothing. A script reads and writes a copy, so a graph holding it
     * can change it without changing what is drawn.
     */
    // Persisted with its data components, or an inspector that could only pick an item could not author the glowing
    // sword. ItemStack.EMPTY rather than null, and never null afterwards: "nothing chosen" is a stack that draws
    // nothing, so the inspector has something to show and no accessor a null to guard. The cost: naming that constant
    // in a field initialiser loads the item registry on construction, so this type cannot be built in a JVM that
    // never bootstrapped Minecraft (see ESComponent's note on field initialisers); do not construct the whole shipped
    // set from a plain unit test.
    @NonNull
    @Configurable(name = "es.renderer.item", tips = "es.renderer.item.tips")
    @ScriptProperty(name = "item", getter = "itemCopy", setter = "setItemCopy", category = "es_rendering")
    private ItemStack stack = ItemStack.EMPTY;

    @Override
    public String type() {
        return TYPE;
    }

    /** What the author chose, empty for "nothing chosen". Not a copy: do not write to it. */
    @NonNull
    public ItemStack stack() {
        return stack;
    }

    public void setStack(@NonNull ItemStack stack) {
        this.stack = stack;
        markStateDirty();
    }

    /** The item it draws as a script reads it: a copy, so a graph holding it cannot change what is drawn. */
    public ItemStack itemCopy() {
        return stack.copy();
    }

    public void setItemCopy(@Nullable ItemStack item) {
        setStack(item == null ? ItemStack.EMPTY : item.copy());
    }

    /** The item, data components and all, while Replicates is on. */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(ItemRendererComponent.class)
                .custom("item", ESStateField.OPT_IN, ItemRendererComponent::writeItem, ItemRendererComponent::readItem);
    }

    /** The item's network form, against this side's registries: an enchantment is a holder of a datapack registry. */
    private void writeItem(ESStateOut out) {
        ByteBuf raw = Unpooled.buffer();
        ItemStack.OPTIONAL_STREAM_CODEC.encode(new RegistryFriendlyByteBuf(raw, registries()), stack);
        byte[] bytes = ByteBufUtil.getBytes(raw);
        out.bytes(bytes, 0, bytes.length);
    }

    private void readItem(ESStateIn in) {
        byte[] bytes = in.bytes();
        try {
            setStack(ItemStack.OPTIONAL_STREAM_CODEC.decode(
                    new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), registries())));
        } catch (RuntimeException e) {
            // an item this side does not have: keep drawing the last one rather than lose the rest of the message
            WarnOnce.warn("replicated-item", e, "An item renderer was sent an item it cannot read");
        }
    }

    private RegistryAccess registries() {
        Level level = level();
        return level != null ? level.registryAccess() : ESRegistries.lookup();
    }

    @Override
    public ItemStack stackFor(@Nullable Entity host) {
        return stack;
    }

    /**
     * The Item row's search box moved onto the row's own line, so an item is picked without unfolding it; the fold
     * keeps the count and the data components.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        for (Configurator row : father.getConfigurators()) {
            Field field = row.getSourceField();
            if (!(row instanceof ConfiguratorGroup stackRow)
                    || field == null
                    || field.getDeclaringClass() != ItemRendererComponent.class
                    || !field.getName().equals("stack")
                    || stackRow.getConfigurators().isEmpty()) {
                continue;
            }
            // the item search, which the stack's accessor puts first
            Configurator itemRow = stackRow.getConfigurators().getFirst();
            if (!(itemRow instanceof RegistrySearchComponent)) {
                continue;
            }
            stackRow.removeConfigurator(itemRow);
            itemRow.label.setDisplay(false);
            itemRow.layout(layout -> layout.flex(1));
            // not a click on the line, which would fold or unfold the group
            itemRow.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
            List<UIElement> inline = stackRow.inlineContainer.getChildren();
            // in place of the spacer between the item's slot and the inventory button
            if (inline.size() == 3) {
                stackRow.inlineContainer.removeChild(inline.get(1));
            }
            stackRow.inlineContainer.addChildAt(itemRow, Math.min(1, inline.size()));
        }
    }
}
