package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationTweaks;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.ref.WeakReference;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * The most used of the runtime settings, on the Game view's bar while simulating (doc 63 §11.20): the game mode,
 * a heal, the time of day and the weather. The rest are in the Runtime Settings view.
 */
final class QuickTools extends UIElement {

    private static final int CHECK_TICKS = 10;
    private static final String KEY = "es.simulation.quick.";

    private final Selector<GameType> gameMode;
    private final Selector<SimulationTweaks.TimeOfDay> time;
    private final Map<SimulationTweaks.Weather, Toggle> weather = new EnumMap<>(SimulationTweaks.Weather.class);

    @Nullable
    private SimulationSettings.Context context;

    private int check;
    /** This client's player when last looked, weakly: a respawn is a new one, of the same id. */
    private WeakReference<LocalPlayer> lookedAs = new WeakReference<>(null);

    QuickTools() {
        layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.flexShrink(1);
            l.minWidth(0);
        });
        gameMode = selector(
                "game_mode",
                List.of(GameType.values()),
                mode -> Component.translatable(SimulationSettings.gameModeKey(mode)),
                70,
                (context, mode) -> SimulationTweaks.setGameMode(context.player(), mode));
        Button heal = new Button();
        heal.noText()
                .addPreIcon(SpriteTexture.of("minecraft:textures/gui/sprites/hud/heart/full.png"))
                .layout(l -> {
                    l.width(PlayButton.SIZE);
                    l.height(PlayButton.SIZE);
                    l.paddingAll(2);
                });
        heal.setId("es_quick_heal");
        heal.style(style -> style.tooltips(Component.translatable(KEY + "heal.tips")))
                .moveInlineAsDefault();
        heal.setOnClick(e -> write(context -> SimulationTweaks.heal(context.player())));
        time = selector(
                "time",
                List.of(SimulationTweaks.TimeOfDay.values()),
                each -> Component.translatable(each.translationKey()),
                50,
                (context, each) -> SimulationTweaks.setTimeOfDay(context.sandbox(), each.time));
        UIElement weathers = new UIElement();
        weathers.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.gapAll(1);
            l.flexShrink(0);
        });
        weathers.setId("es_quick_weather");
        var group = new Toggle.ToggleGroup();
        weathers.addChildren(
                weatherToggle(group, SimulationTweaks.Weather.CLEAR, ESIcons.WEATHER_CLEAR),
                weatherToggle(group, SimulationTweaks.Weather.RAIN, ESIcons.WEATHER_RAIN),
                weatherToggle(group, SimulationTweaks.Weather.THUNDER, ESIcons.WEATHER_THUNDER));
        addChildren(gameMode, heal, time, weathers);
    }

    /** The sandbox's weather in colour, the other two grey, as the select tool on the same bar shows its cursor. */
    private Toggle weatherToggle(Toggle.ToggleGroup group, SimulationTweaks.Weather each, SpriteTexture icon) {
        Toggle toggle = (Toggle) new Toggle()
                .setToggleGroup(group)
                .setText("")
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .setOnToggleChanged(on -> {
                    // the one the group turns off as another comes on says so too
                    if (on) {
                        write(context -> SimulationTweaks.setWeather(context.sandbox(), each));
                    }
                })
                .layout(l -> {
                    l.paddingAll(0);
                    l.width(PlayButton.SIZE);
                    l.height(PlayButton.SIZE);
                })
                .style(style -> style.tooltips(
                        Component.translatable(KEY + "weather.tips", Component.translatable(each.translationKey()))))
                .moveInlineAsDefault();
        toggle.toggleLabel.setDisplay(false);
        // after, and left inline: as a default the theme's tick would be drawn over it
        toggle.toggleStyle(style -> {
            style.unmarkTexture(icon.copy().setColor(ColorPattern.GRAY.color));
            style.markTexture(icon.copy());
        });
        toggle.setId("es_quick_weather_" + each.name().toLowerCase(Locale.ROOT));
        weather.put(each, toggle);
        return toggle;
    }

    private <T> Selector<T> selector(
            String name,
            List<T> candidates,
            Function<T, Component> label,
            int width,
            BiConsumer<SimulationSettings.Context, T> change) {
        Selector<T> selector = new Selector<T>()
                .setCandidates(candidates)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(candidate == null ? Component.literal("---") : label.apply(candidate)));
        selector.setOnValueChanged(picked -> {
            if (picked != null) {
                write(context -> change.accept(context, picked));
            }
        });
        selector.setId("es_quick_" + name);
        selector.layout(l -> {
            l.width(width);
            l.minWidth(32);
            l.flexShrink(1);
            l.height(PlayButton.SIZE);
        });
        selector.style(style -> style.tooltips(Component.translatable(KEY + name + ".tips")))
                .moveInlineAsDefault();
        return selector;
    }

    private void write(Consumer<SimulationSettings.Context> change) {
        SimulationSettings.Context on = context;
        if (on != null) {
            on.write(() -> change.accept(on));
        }
    }

    /** Looked for again at once on a respawn, not on the server's player being removed: dead, it is, till then. */
    void refresh() {
        LocalPlayer self = Minecraft.getInstance().player;
        if (--check <= 0 || lookedAs.get() != self) {
            check = CHECK_TICKS;
            lookedAs = new WeakReference<>(self);
            Optional<SimulationSettings.Context> now = ServerSide.ownSimulation();
            if (now != null) {
                context = now.orElse(null);
            }
        }
        SimulationSettings.Context on = context;
        if (on == null) {
            return;
        }
        setQuietly(gameMode, on.player().gameMode.getGameModeForPlayer());
        setQuietly(time, SimulationTweaks.TimeOfDay.nearest(SimulationTweaks.timeOfDay(on.sandbox())));
        Toggle current = weather.get(SimulationTweaks.weather(on.sandbox()));
        if (!current.isOn()) {
            current.setValue(true, false);
        }
    }

    private static <T> void setQuietly(Selector<T> selector, T value) {
        if (selector.getValue() != value) {
            selector.setValue(value, false);
        }
    }

    /** Not only when shown: held, the server's player and sandbox keep a closed sandbox's whole level alive. */
    void letGo() {
        context = null;
    }
}
