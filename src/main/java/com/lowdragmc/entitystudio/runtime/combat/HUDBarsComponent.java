package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The body's own bars on the screen of whoever looks through it — health, stamina, mana, poise — drawn in one of the
 * looks {@link BarStyles} names. Found as a {@link HUDComponent} is: on the camera entity, whichever of its mounts
 * carries it. A bar the body does not have is left out: no stamina bar without stamina.
 *
 * <p>Drawn by the client ({@code client/bars/HUDBars}); nothing in it is synced or runs on a server.
 */
public class HUDBarsComponent extends ESComponent {

    public static final String TYPE = "hud_bars";

    @Persisted
    private String style = BarStyles.CLASSIC;

    @Configurable(name = "es.hud_bars.bars", tips = "es.hud_bars.bars.tips")
    @ConfigList(configuratorMethod = "barRow", addDefaultMethod = "firstBar")
    private List<String> bars = StatBars.standard();

    @Configurable(name = "es.hud_bars.numbers", tips = "es.hud_bars.numbers.tips")
    private boolean numbers = true;

    @Configurable(name = "es.hud.hidden_layers", tips = "es.hud_bars.hidden_layers.tips")
    @ConfigList(configuratorMethod = "guiLayerRow", addDefaultMethod = "firstHiddenLayer")
    private List<String> hiddenGuiLayers = new ArrayList<>(List.of(HUDComponent.firstHiddenLayer()));

    @Override
    public String type() {
        return TYPE;
    }

    public String style() {
        return style;
    }

    public void setStyle(String style) {
        this.style = style == null || style.isEmpty() ? BarStyles.CLASSIC : style;
    }

    /** The kinds of bar to show, in order, by {@link StatBar#id}. */
    public List<String> bars() {
        return bars;
    }

    public void setBars(List<String> bars) {
        this.bars = bars == null ? new ArrayList<>() : new ArrayList<>(bars);
    }

    /** Whether looks that can write the values do. */
    public boolean numbers() {
        return numbers;
    }

    public void setNumbers(boolean numbers) {
        this.numbers = numbers;
    }

    /** The GUI layers not drawn while these bars are on the screen, by id — vanilla's hearts unless told otherwise. */
    public List<String> hiddenGuiLayers() {
        return hiddenGuiLayers;
    }

    public void setHiddenGuiLayers(List<String> layers) {
        this.hiddenGuiLayers = layers == null ? new ArrayList<>() : new ArrayList<>(layers);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurator(BarPickers.style(
                "es.bars.style", "es.hud_bars.style.tips", BarStyles.Kind.HUD, this::style, this::setStyle));
        super.buildConfigurator(father);
    }

    private Configurator barRow(Supplier<String> getter, Consumer<String> setter) {
        return BarPickers.bar(getter, setter);
    }

    private String firstBar() {
        return StatBars.HEALTH.id();
    }

    private Configurator guiLayerRow(Supplier<String> getter, Consumer<String> setter) {
        return HUDComponent.guiLayerPicker(getter, setter);
    }

    private String firstHiddenLayer() {
        return HUDComponent.firstHiddenLayer();
    }
}
