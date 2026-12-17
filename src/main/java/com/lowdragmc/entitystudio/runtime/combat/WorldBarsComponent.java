package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * How this body's bars look over its head on other players' screens, row by row ({@link WorldBarRow}) — or that it
 * has none. When they show is each player's own setting (the client config's World Bars): after the body is hurt,
 * while it is aimed at, or always. A body without this component shows them only to a player who turned on bars over
 * every body, in that player's preset.
 *
 * <p>Drawn by the client ({@code client/bars/WorldBars}); nothing in it is synced or runs on a server.
 */
public class WorldBarsComponent extends ESComponent {

    public static final String TYPE = "world_bars";

    @Configurable(name = "es.world_bars.shown", tips = "es.world_bars.shown.tips")
    private boolean shown = true;

    @Configurable(name = "es.world_bars.rows", tips = "es.world_bars.rows.tips")
    @ConfigList(configuratorMethod = "row", addDefaultMethod = "newRow")
    private List<WorldBarRow> rows = BarPresets.worldRows(BarPresets.PLAIN);

    @Configurable(name = "es.world_bars.show_name", tips = "es.world_bars.show_name.tips")
    private boolean showName;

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

    /** The rows, top first. */
    public List<WorldBarRow> rows() {
        return rows;
    }

    public void setRows(List<WorldBarRow> rows) {
        this.rows = rows == null ? new ArrayList<>() : new ArrayList<>(rows);
    }

    public void usePreset(String preset) {
        rows = BarPresets.worldRows(preset);
    }

    public String preset() {
        String preset = BarPresets.worldPresetOf(rows);
        return preset != null ? preset : BarPresets.CUSTOM;
    }

    /** Whether the body's name is written over its bars — unless Minecraft already shows it a name tag. */
    public boolean showsName() {
        return showName;
    }

    public void setShowName(boolean showName) {
        this.showName = showName;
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
        father.addConfigurator(
                BarPickers.preset("es.world_bars.preset.tips", BarPresets.world(), this::preset, this::usePreset));
        super.buildConfigurator(father);
    }

    private Configurator row(Supplier<WorldBarRow> getter, Consumer<WorldBarRow> setter) {
        return WorldBarRow.configurator(getter);
    }

    private WorldBarRow newRow() {
        return WorldBarRow.of(StatBars.HEALTH.id(), BarLooks.BAR);
    }
}
