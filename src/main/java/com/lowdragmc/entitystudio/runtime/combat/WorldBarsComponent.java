package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * How this body's bars look over its head on other players' screens — or that it has none. When they show is each
 * player's own setting (the client config's World Bars): after the body is hurt, while it is aimed at, or always. A
 * body without this component shows them only to a player who turned on bars over every body, in that player's
 * look.
 *
 * <p>Drawn by the client ({@code client/bars/WorldBars}); nothing in it is synced or runs on a server.
 */
public class WorldBarsComponent extends ESComponent {

    public static final String TYPE = "world_bars";

    @Configurable(name = "es.world_bars.shown", tips = "es.world_bars.shown.tips")
    private boolean shown = true;

    @Persisted
    private String style = BarStyles.PLAIN;

    @Configurable(name = "es.hud_bars.bars", tips = "es.world_bars.bars.tips")
    @ConfigList(configuratorMethod = "barRow", addDefaultMethod = "firstBar")
    private List<String> bars = StatBars.standard();

    @Configurable(name = "es.world_bars.height", tips = "es.world_bars.height.tips")
    @ConfigNumber(range = {-8, 32})
    private float height = 0.5f;

    @Override
    public String type() {
        return TYPE;
    }

    public boolean shown() {
        return shown;
    }

    public void setShown(boolean shown) {
        this.shown = shown;
    }

    public String style() {
        return style;
    }

    public void setStyle(String style) {
        this.style = style == null || style.isEmpty() ? BarStyles.PLAIN : style;
    }

    /** The kinds of bar to show, in order, by {@link StatBar#id}. */
    public List<String> bars() {
        return bars;
    }

    public void setBars(List<String> bars) {
        this.bars = bars == null ? new ArrayList<>() : new ArrayList<>(bars);
    }

    /** Blocks above the top of the body's box. */
    public float height() {
        return height;
    }

    public void setHeight(float height) {
        this.height = height;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurator(BarPickers.style(
                "es.bars.style", "es.world_bars.style.tips", BarStyles.Kind.WORLD, this::style, this::setStyle));
        super.buildConfigurator(father);
    }

    private Configurator barRow(Supplier<String> getter, Consumer<String> setter) {
        return BarPickers.bar(getter, setter);
    }

    private String firstBar() {
        return StatBars.HEALTH.id();
    }
}
