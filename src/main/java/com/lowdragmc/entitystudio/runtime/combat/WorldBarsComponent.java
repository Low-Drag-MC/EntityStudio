package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * How this body's bars look over its head on other players' screens — a UI, built of {@link StatBarElement}s or
 * anything else — or that it has none. When they show is each player's own setting (the client config's World Bars):
 * after the body is hurt, while it is aimed at, or always. A body without this component shows them only to a player
 * who turned on bars over every body, in that player's chosen UI.
 *
 * <p>Drawn by the client ({@code client/bars/WorldBars}), as wide as the body and smaller further away; nothing in it
 * is synced or runs on a server.
 */
public class WorldBarsComponent extends ESComponent {

    public static final String TYPE = "world_bars";

    @Configurable(name = "es.world_bars.shown", tips = "es.world_bars.shown.tips")
    private boolean shown = true;

    @Configurable(name = "es.world_bars.template", tips = "es.world_bars.template.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef template = AssetRef.of(BarTemplates.WORLD_PLAIN);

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

    /** The UI over the head, its root as wide as the bars are drawn; {@link BarTemplates#WORLD} are built in. */
    public AssetRef template() {
        return template;
    }

    public void setTemplate(AssetRef template) {
        this.template = template == null ? AssetRef.EMPTY : template;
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
}
