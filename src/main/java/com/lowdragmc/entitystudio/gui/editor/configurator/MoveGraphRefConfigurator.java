package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.script.BuiltInMoveGraphs;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Move Graph row: the asset library <b>plus</b> Unreal's shipped layered moves, which are Java
 * ({@link BuiltInMoveGraphs}) and have no file to browse to — the shape {@link BlueprintRefConfigurator}
 * has for blueprints, and for the same reason: a built-in is a second source of choices for this field,
 * not a synthetic entry in an author's library.
 */
public class MoveGraphRefConfigurator extends AssetRefConfigurator<CompoundTag> {

    public MoveGraphRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(name, supplier, onUpdate, MoveGraphResource.INSTANCE, CompoundTag.class, ref -> Icons.NODE);
    }

    @Override
    protected List<ResourceLocation> builtIns() {
        return BuiltInMoveGraphs.ids();
    }

    @Override
    protected void showSelectorDialog(UIEvent event) {
        List<ResourceLocation> builtIns = builtIns();
        if (builtIns.isEmpty()) {
            super.showSelectorDialog(event);
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf(Icons.NODE, Component.translatable("es.move_graph.browse"),
                () -> super.showSelectorDialog(event));
        menu.crossLine();
        menu.branch(Component.translatable("es.move_graph.built_in"), branch -> {
            for (ResourceLocation id : builtIns) {
                String ref = id.toString();
                // literal, not a lang key: the id belongs to whoever registered it
                branch.leaf(IGuiTexture.EMPTY, Component.literal(ref), () -> updateValueActively(ref));
            }
        });
        showMenu(menu, event);
    }

    private void showMenu(TreeBuilder.Menu menu, UIEvent event) {
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        var offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
        var contextMenu = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        contextMenu.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(contextMenu.getLayout(), l -> l.left(offset.x).top(offset.y));
        mui.ui.rootElement.addChild(contextMenu);
    }
}
