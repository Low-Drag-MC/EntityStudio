package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.ui.RegistrySearchComponent;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Add Entity, from the Runtime pane's + (doc 65 §10.8): an entity of any type — a vanilla mob, another mod's — wearing
 * nothing, put down where the Game view's camera looks, as a prefab dropped on the pane is. In a scene's edit level it
 * is one of the scene's objects.
 */
public final class AddEntityDialog {

    private static final float WIDTH = 220;

    /** One open at a time. */
    @Nullable
    private static Dialog open;
    /** Offered again: adding a few of a kind is the usual. */
    private static EntityType<?> last = EntityType.PIG;

    private AddEntityDialog() {}

    public static void show(UIElement from) {
        ModularUI ui = from.getModularUI();
        if (ui == null || open != null && open.getModularUI() != null || !ClientSimulation.editsWorld()) {
            return;
        }
        EntityType<?>[] picked = {last};
        Dialog dialog = new Dialog();
        dialog.setId("es_add_entity_dialog");
        dialog.setTitle("es.runtime.add_entity");
        // room for a long name, as another mod's may be
        dialog.width(TaffyDimension.length(WIDTH));
        var type = new RegistrySearchComponent<EntityType<?>>(
                "es.runtime.add_entity.type",
                () -> picked[0],
                value -> {
                    if (value != null) {
                        picked[0] = value;
                    }
                },
                EntityType.PIG,
                true,
                BuiltInRegistries.ENTITY_TYPE,
                UIElementProvider.iconText(AddEntityDialog::icon, value -> value.getDescription()));
        type.setFilter(AddEntityDialog::offered).setTranslator(value -> I18n.get(value.getDescriptionId()));
        type.setId("es_add_entity_type");
        type.layout(l -> l.widthPercent(100));
        dialog.addContent(type);

        Button add = new Button();
        add.setId("es_add_entity_confirm");
        add.setText("es.runtime.add_entity.confirm").setOnClick(e -> {
            Vec3 at = GameSelection.dropAt(0.5, 0.5);
            if (at != null) {
                last = picked[0];
                ClientSimulation.requestSpawn(picked[0], at);
            }
            dialog.close();
        });
        Button cancel = new Button();
        cancel.setId("es_add_entity_cancel");
        cancel.setText("es.runtime.add_entity.cancel").setOnClick(e -> dialog.close());
        dialog.addButton(add);
        dialog.addButton(cancel);
        // from the row's tick, not the button's: LDLib2 does not tick an element that is not active
        type.addEventListener(UIEvents.TICK, e -> {
            if (from.getModularUI() == null || !ClientSimulation.editsWorld()) {
                dialog.close();
            }
            // nowhere to put it before the Game view has drawn the picture once
            add.setActive(GameSelection.dropAt(0.5, 0.5) != null);
        });
        dialog.addEventListener(UIEvents.REMOVED, e -> {
            if (open == dialog) {
                open = null;
            }
        });
        open = dialog;
        dialog.show(ui);
    }

    /**
     * What the list offers: what the server takes, less the bodies prefabs are worn by — those come from a prefab — and
     * a scene's anchor, added from the + menu of its own.
     */
    private static boolean offered(EntityType<?> type) {
        return Simulations.canSpawn(type)
                && type != ESEntities.STUDIO_ENTITY.get()
                && type != ESEntities.STUDIO_LIVING.get()
                && type != ESEntities.SCENE_ANCHOR.get();
    }

    private static IGuiTexture icon(EntityType<?> type) {
        SpawnEggItem egg = SpawnEggItem.byId(type);
        return egg == null ? IGuiTexture.EMPTY : new ItemStackTexture(egg);
    }
}
