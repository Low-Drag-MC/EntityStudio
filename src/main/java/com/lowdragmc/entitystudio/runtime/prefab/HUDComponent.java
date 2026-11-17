package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Shows a user interface over the game, on the screen of whoever looks through the body it is on — a HUD, drawn like
 * vanilla's health bar and hotbar.
 *
 * <p>Whose screen: the body the camera is on ({@code Minecraft.getCameraEntity()}) — your own, or whoever you spectate
 * — the rule vanilla's own HUD keeps ({@code Gui.getCameraPlayer}) and {@code CameraComponent} keeps. So a HUD on
 * another player is never on your screen, and is not even built on your machine.
 * Mounted on a player it stays through death and a reconnect, as the mount does.
 *
 * <p>The interface fills the screen: its root is laid out at the screen's size and stretched over all of it whatever
 * the template says. Placing things on the screen is the template's own layout.
 *
 * <p>This class holds the reference and how it is shown; the live interface is client state held against this
 * instance in {@code client/prefab/HUDs}, reached through {@link HUDWidgets} — {@link WorldUIComponent}'s
 * arrangement, for its reason ({@code ArchitectureGuardTest}). Two-sided like it, rather than {@code clientOnly()}: a
 * server knows who wears which HUD, which is what sending one its data will need (doc 68 §6).
 *
 * <p>Nothing here replicates: a HUD reads state its client already has — vanilla's, the attribute sets', replicated
 * component fields. From a script its settings are script properties and its calls script functions (doc 47); none
 * replicates either, so a server-side script that sets one changes a copy nothing draws.
 *
 * @implNote Unity's {@code Canvas} in {@code RenderMode.ScreenSpaceOverlay} on a player's prefab — any object's canvas
 *     is drawn on the screen, and the canvas drives its root's rect to the screen's. Unreal has no component for it:
 *     {@code UUserWidget::AddToViewport} ({@code UserWidget.h:336-342}, "fills the entire screen"), called by a pawn
 *     or a player controller once it is locally controlled.
 */
@ScriptClass(category = "es_hud")
public class HUDComponent extends ESComponent {

    public static final String TYPE = "hud";

    /** What a new row of Hidden GUI Layers starts on: the hearts, what a HUD of one's own replaces first. */
    private static final String FIRST_HIDDEN_LAYER = "minecraft:player_health";

    /** What to show. A {@code UITemplate} from the library — see {@code UIResource} — or one built in code. */
    @Configurable(name = "es.hud.template", tips = "es.hud.template.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef template = AssetRef.EMPTY;

    /**
     * Which of several HUDs in the same {@link #layer} is drawn over which: higher draws on top. Equal ones are drawn
     * in the order their bodies wear them.
     *
     * @implNote Unreal's {@code AddToViewport(ZOrder)}; Unity's {@code Canvas.sortingOrder}.
     */
    @Configurable(name = "es.hud.z_order", tips = "es.hud.z_order.tips")
    @ConfigNumber(range = {-1000, 1000})
    @ScriptProperty(getter = "zOrder", setter = "setZOrder")
    private int zOrder;

    /**
     * Where among vanilla's HUD it is drawn: over all of it — the crosshair, the hotbar, health, the boss bars — and
     * under the debug screen, titles and the chat; or under all of it, for what belongs behind the hotbar. Within one,
     * Z Order decides.
     *
     * @implNote The two places are {@link HUDLayer}'s.
     */
    @Configurable(name = "es.hud.layer", tips = "es.hud.layer.tips")
    @ScriptProperty(getter = "layer", setter = "setLayer")
    private HUDLayer layer = HUDLayer.ABOVE_VANILLA;

    /**
     * Which perspectives it shows in — a crosshair or a helmet's visor only in first person, say. Not shown is not
     * stopped: its interface keeps running and keeps what it holds.
     */
    @Configurable(name = "es.hud.perspective", tips = "es.hud.perspective.tips")
    @ScriptProperty(getter = "perspective", setter = "setPerspective")
    private PerspectiveFilter perspective = PerspectiveFilter.ANY;

    /**
     * Whether it is drawn while a screen is open over the game — the inventory, the chat, the pause menu, an editor:
     * under the screen, as vanilla's hotbar is, or not until the screen closes. Not shown is not stopped: its interface
     * keeps running and keeps what it holds.
     */
    @Configurable(name = "es.hud.show_under_screens", tips = "es.hud.show_under_screens.tips")
    @ScriptProperty(getter = "showUnderScreens", setter = "setShowUnderScreens")
    private boolean showUnderScreens = true;

    /**
     * The GUI layers not drawn while this HUD is — vanilla's hearts under a health bar of one's own, its crosshair under
     * a crosshair of one's own. By layer id, so another mod's layer can be hidden as well as vanilla's.
     *
     * <p>Only while this HUD is actually on the screen: in a perspective it does not show in, under a screen it is not
     * drawn under, on a body nobody looks through, or with no interface to show, vanilla's are left alone.
     */
    @Configurable(name = "es.hud.hidden_layers", tips = "es.hud.hidden_layers.tips")
    @ConfigList(configuratorMethod = "guiLayerRow", addDefaultMethod = "firstHiddenLayer")
    private List<String> hiddenGuiLayers = new ArrayList<>();

    @Override
    public String type() {
        return TYPE;
    }

    public AssetRef template() {
        return template;
    }

    public void setTemplate(AssetRef template) {
        this.template = template == null ? AssetRef.EMPTY : template;
    }

    public int zOrder() {
        return zOrder;
    }

    public void setZOrder(int zOrder) {
        this.zOrder = zOrder;
    }

    public HUDLayer layer() {
        return layer == null ? HUDLayer.ABOVE_VANILLA : layer;
    }

    public void setLayer(HUDLayer layer) {
        this.layer = layer == null ? HUDLayer.ABOVE_VANILLA : layer;
    }

    public PerspectiveFilter perspective() {
        return perspective == null ? PerspectiveFilter.ANY : perspective;
    }

    public void setPerspective(PerspectiveFilter perspective) {
        this.perspective = perspective == null ? PerspectiveFilter.ANY : perspective;
    }

    public boolean showUnderScreens() {
        return showUnderScreens;
    }

    public void setShowUnderScreens(boolean showUnderScreens) {
        this.showUnderScreens = showUnderScreens;
    }

    /** The ids of the GUI layers hidden while this HUD shows — a read-only view. */
    public List<String> hiddenGuiLayers() {
        return Collections.unmodifiableList(hiddenGuiLayers);
    }

    /** Replaces the GUI layers hidden while this HUD shows. Ids are kept as {@link #guiLayer} reads them. */
    public void setHiddenGuiLayers(Collection<String> layers) {
        List<String> ids = new ArrayList<>(layers.size());
        for (String layer : layers) {
            String id = layerId(layer);
            if (id != null && !ids.contains(id)) {
                ids.add(id);
            }
        }
        hiddenGuiLayers = ids;
    }

    /**
     * Hides a GUI layer while this HUD shows, or stops hiding it.
     *
     * @param layer  the layer's id — {@code minecraft:player_health}, {@code minecraft:hotbar}, {@code
     *               minecraft:crosshair}, or another mod's; {@code player_health} is the same layer
     * @param hidden hide it, or draw it again
     */
    @ScriptCallable(displayName = "Set GUI Layer Hidden")
    public void setGuiLayerHidden(@ScriptPin(name = "GUI Layer") String layer, boolean hidden) {
        String id = layerId(layer);
        if (id == null) {
            return;
        }
        if (!hidden) {
            // every way of writing it — a list read from a file holds whatever was typed there
            hiddenGuiLayers.removeIf(held -> id.equals(layerId(held)));
        } else if (!isGuiLayerHidden(id)) {
            hiddenGuiLayers.add(id);
        }
    }

    /**
     * Whether a GUI layer is hidden while this HUD shows.
     *
     * @param layer the layer's id — {@code minecraft:player_health} and the like
     */
    @ScriptCallable(displayName = "Is GUI Layer Hidden", pure = true)
    public boolean isGuiLayerHidden(@ScriptPin(name = "GUI Layer") String layer) {
        String id = layerId(layer);
        if (id == null) {
            return false;
        }
        for (String held : hiddenGuiLayers) {
            if (id.equals(layerId(held))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The GUI layer an id names — {@code player_health} is {@code minecraft:player_health} — or null for what is not an
     * id at all, which no layer could have. The one reading of an id: the client hides layers by it too, so asking and
     * hiding cannot disagree about which layer was meant.
     */
    @Nullable
    public static ResourceLocation guiLayer(@Nullable String layer) {
        return layer == null ? null : ResourceLocation.tryParse(layer.trim());
    }

    @Nullable
    private static String layerId(@Nullable String layer) {
        ResourceLocation id = guiLayer(layer);
        return id == null ? null : id.toString();
    }

    // ---- the live interface

    /**
     * The live interface this component shows.
     *
     * <p>What a script or a mod reaches into to change what the HUD says: find an element, set its text, bind it to
     * something — from a script, its Root into the UI nodes, Select By Id, Set Text and the rest. It is the very
     * interface on the screen, so a change shows on the next frame.
     *
     * <p>It lives as long as this component runs: not being shown (a perspective it is hidden in, a screen it is not
     * drawn under, the GUI hidden with F1, the HUDs switched off with their own key, a spectator looking through someone
     * else) never costs it its state. It is built the first time it is
     * asked for or shown, and built again only when the reference is repointed or the asset re-saved.
     *
     * @return nothing on a server, where nothing draws; on a component that is not running; on one in an editor's
     *     document; and when the reference names nothing this side can build
     * @implNote Named for Unreal's {@code GetUserWidgetObject}, the World UI's call.
     */
    @Nullable
    @ScriptCallable(name = "getUserWidgetObject", pure = true)
    public ModularUI userWidget() {
        HUDWidgets.Access access = HUDWidgets.current();
        return access == null ? null : access.userWidget(this);
    }

    /**
     * Shows an interface built elsewhere in place of the one the component's reference names. The reference itself is
     * left alone.
     *
     * <p>It is this side's alone and lasts as long as the component runs: nothing saves or sends it. Setting another
     * replaces it; unwired goes back to the interface the reference names. A HUD that should show nothing is switched
     * off.
     *
     * <p>A {@code UI} belongs to one interface: hand the same one to two components and they fight over one element
     * tree.
     *
     * @param widget the interface to show — Load UI Xml, Parse UI Xml, Make UI; unwired, the component's own again
     * @return false on a server, and on a component that is not running
     * @implNote The World UI's Set Widget, Unreal's {@code SetWidget}.
     */
    @ScriptCallable
    public boolean setWidget(@Nullable UI widget) {
        HUDWidgets.Access access = HUDWidgets.current();
        return access != null && access.setWidget(this, widget);
    }

    /**
     * Whether the HUD was on the screen on the last frame: worn by the body the camera is on, shown in the current
     * perspective, not under a screen it is not drawn under, with the GUI shown and the HUDs not switched off with
     * their own key. Always false on a server.
     *
     * @implNote Named for Unreal's {@code IsWidgetVisible}, the World UI's call.
     */
    @ScriptCallable(pure = true)
    public boolean isWidgetVisible() {
        HUDWidgets.Access access = HUDWidgets.current();
        return access != null && access.isWidgetVisible(this);
    }

    // ---- the Inspector's row for a hidden layer: a search over the layers this side draws

    private Configurator guiLayerRow(Supplier<String> getter, Consumer<String> setter) {
        return new SearchComponentConfigurator<>("", getter, setter, new GuiLayerSearch(), true);
    }

    private String firstHiddenLayer() {
        return FIRST_HIDDEN_LAYER;
    }

    /**
     * Lists the GUI layers by name — vanilla's with their own, any other by its id — over their ids, which are what is
     * saved and what a search matches.
     */
    private static final class GuiLayerSearch implements SearchComponentConfigurator.ISearchConfigurator<String> {

        @Override
        public String defaultValue() {
            return FIRST_HIDDEN_LAYER;
        }

        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        @Override
        public Component mapping(@NotNull String value) {
            return name(value).copy().append(Component.literal("  " + value));
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            HUDWidgets.Access access = HUDWidgets.current();
            if (access == null) {
                return;
            }
            String wanted = word.toLowerCase(Locale.ROOT);
            for (ResourceLocation layer : access.guiLayers()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                String id = layer.toString();
                if (id.contains(wanted)
                        || name(id).getString().toLowerCase(Locale.ROOT).contains(wanted)) {
                    handler.acceptResult(id);
                }
            }
        }

        /** {@code es.hud.gui_layer.<namespace>.<path>}, which vanilla's layers have; any other layer is its id. */
        private static Component name(String id) {
            return Component.translatableWithFallback("es.hud.gui_layer." + id.replace(':', '.'), id);
        }
    }
}
