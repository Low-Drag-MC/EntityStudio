package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The body's own bars on the screen of whoever looks through it, row by row ({@link HUDBarRow}): each its value, place
 * and look. Found as a {@link HUDComponent} is: on the camera entity, whichever of its mounts carries it. A row whose
 * value the body does not have is left out and takes no room: no stamina bar without stamina. A row of a value that
 * stands for a vanilla bar ({@link StatBar#replaces}) hides that bar while the body has the value.
 *
 * <p>Drawn by the client ({@code client/bars/HUDBars}); nothing in it is synced or runs on a server.
 */
public class HUDBarsComponent extends ESComponent {

    public static final String TYPE = "hud_bars";

    @Configurable(name = "es.hud_bars.rows", tips = "es.hud_bars.rows.tips")
    @ConfigList(configuratorMethod = "row", addDefaultMethod = "newRow")
    private List<HUDBarRow> rows = BarPresets.hudRows(BarPresets.COLUMNS);

    @Configurable(name = "es.hud.hidden_layers", tips = "es.hud_bars.hidden_layers.tips")
    @ConfigList(configuratorMethod = "guiLayerRow", addDefaultMethod = "firstHiddenLayer")
    private List<String> hiddenGuiLayers = new ArrayList<>();

    @Override
    public String type() {
        return TYPE;
    }

    /** The rows, in order: in each place the first is the nearest the hotbar or the crosshair. */
    public List<HUDBarRow> rows() {
        return rows;
    }

    public void setRows(List<HUDBarRow> rows) {
        this.rows = rows == null ? new ArrayList<>() : new ArrayList<>(rows);
    }

    /** Replaces the rows with a preset's ({@link BarPresets}). */
    public void usePreset(String preset) {
        rows = BarPresets.hudRows(preset);
    }

    /** The preset the rows are, or {@link BarPresets#CUSTOM}. */
    public String preset() {
        String preset = BarPresets.hudPresetOf(rows);
        return preset != null ? preset : BarPresets.CUSTOM;
    }

    /**
     * More GUI layers not drawn while these bars are on the screen, by id — on top of the vanilla bars the rows stand
     * for, which are hidden on their own.
     */
    public List<String> hiddenGuiLayers() {
        return hiddenGuiLayers;
    }

    public void setHiddenGuiLayers(List<String> layers) {
        this.hiddenGuiLayers = layers == null ? new ArrayList<>() : new ArrayList<>(layers);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurator(
                BarPickers.preset("es.hud_bars.preset.tips", BarPresets.hud(), this::preset, this::usePreset));
        super.buildConfigurator(father);
    }

    private Configurator row(Supplier<HUDBarRow> getter, Consumer<HUDBarRow> setter) {
        return HUDBarRow.configurator(getter);
    }

    private HUDBarRow newRow() {
        return HUDBarRow.of(StatBars.HEALTH.id(), HUDPlace.LEFT, BarLooks.BAR);
    }

    private Configurator guiLayerRow(Supplier<String> getter, Consumer<String> setter) {
        return HUDComponent.guiLayerPicker(getter, setter);
    }

    private String firstHiddenLayer() {
        return HUDComponent.firstHiddenLayer();
    }
}
