package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationTweaks;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * The runtime tools' groups (doc 63 §11.20): the player, the world, the game's speed and its rules, and what a mod adds
 * with {@link #register}. Rows read the server's own player and sandbox — the single-player server runs in this
 * process — and write on its thread through the executor their parent carries, as the Inspector's server copy does.
 * What the whole server shares is kept and put back when the simulation stops ({@code ServerWideValues}).
 */
public final class SimulationSettings {

    public record Context(ServerPlayer player, SandboxLevel sandbox) {

        public MinecraftServer server() {
            return player.server;
        }

        /**
         * {@code write} on the server's thread, if this is still the player's simulation there. ⚠️ A click can land after
         * the server ended it and before this side let go: a server-wide value changed then would stay in the world.
         */
        public void write(Runnable write) {
            ServerSide.writes(null).execute(() -> {
                if (Simulations.ownSandbox(player) == sandbox) {
                    write.run();
                }
            });
        }
    }

    public interface Group {

        /** Its title, as a translation key. */
        String name();

        /** Its rows, into {@code group}: already in the view, its writes already going to the server's thread. */
        void build(ConfiguratorGroup group, Context context);
    }

    private record Builtin(String name, BiConsumer<ConfiguratorGroup, Context> rows) implements Group {

        @Override
        public void build(ConfiguratorGroup group, Context context) {
            rows.accept(group, context);
        }
    }

    private static final String KEY = "entitystudio.simulation.settings.";

    private static final List<Group> GROUPS = new CopyOnWriteArrayList<>(List.of(
            new Builtin(KEY + "player", SimulationSettings::player),
            new Builtin(KEY + "world", SimulationSettings::world),
            new Builtin(KEY + "speed", SimulationSettings::speed),
            new Builtin(KEY + "rules", SimulationSettings::rules)));

    private SimulationSettings() {}

    public static void register(Group group) {
        GROUPS.add(group);
    }

    public static List<Group> groups() {
        return List.copyOf(GROUPS);
    }

    static IConfigurable of(Context context) {
        return new IConfigurable() {
            @Override
            public void buildConfigurator(ConfiguratorGroup father) {
                father.setWriteExecutor(context::write);
                for (Group group : groups()) {
                    // open: a few rows each, there to be reached for
                    var rows = new ConfiguratorGroup(group.name()).setCollapse(false);
                    // ⚠️ in place first: a row may write as it is built, and finds the server's thread through its
                    // parents
                    father.addConfigurators(rows);
                    group.build(rows, context);
                }
            }

            @Nullable
            @Override
            public IConfigurableHistory createHistoryRecorder() {
                return null;
            }
        };
    }

    private static void player(ConfiguratorGroup group, Context context) {
        ServerPlayer player = context.player();
        group.addConfigurators(
                id(
                        new SelectorConfigurator<>(
                                KEY + "game_mode",
                                () -> player.gameMode.getGameModeForPlayer(),
                                mode -> SimulationTweaks.setGameMode(player, mode),
                                GameType.SURVIVAL,
                                true,
                                List.of(GameType.values()),
                                SimulationSettings::gameModeKey),
                        "game_mode"),
                // ⚠️ no top read here: an attribute's value is worked out where it is read, written into the server's
                // own cache; the server keeps it under the most a body may have
                id(
                        new NumberConfigurator(
                                        KEY + "health",
                                        player::getHealth,
                                        health -> SimulationTweaks.setHealth(player, health.floatValue()),
                                        20f,
                                        true)
                                .setRange(1f, 1024f),
                        "health"),
                id(
                        new NumberConfigurator(
                                        KEY + "food",
                                        () -> player.getFoodData().getFoodLevel(),
                                        food -> SimulationTweaks.setFood(player, food.intValue()),
                                        20,
                                        true)
                                .setRange(0, 20),
                        "food"),
                id(
                        new BooleanConfigurator(
                                KEY + "invulnerable",
                                () -> player.getAbilities().invulnerable,
                                on -> SimulationTweaks.setInvulnerable(player, on),
                                false,
                                true),
                        "invulnerable"),
                actions(
                        group,
                        KEY + "actions",
                        button(KEY + "heal", "heal", () -> SimulationTweaks.heal(player)),
                        button(KEY + "feed", "feed", () -> SimulationTweaks.feed(player)),
                        button(KEY + "clear_effects", "clear_effects", () -> SimulationTweaks.clearEffects(player))));
    }

    private static void world(ConfiguratorGroup group, Context context) {
        SandboxLevel sandbox = context.sandbox();
        // ⚠️ one edit when typed — Enter or leaving it: the clock moves every tick, and a row reading it back each tick
        // types over what is being typed
        var time = id(
                CommitTextRow.row(KEY + "time", () -> String.valueOf(SimulationTweaks.timeOfDay(sandbox)), typed -> {
                    try {
                        long at = Long.parseLong(typed);
                        group.write(() -> SimulationTweaks.setTimeOfDay(sandbox, at));
                    } catch (NumberFormatException ignored) {
                        // the field shows the clock again once left
                    }
                }),
                "time");
        Action[] presets = new Action[SimulationTweaks.TimeOfDay.values().length];
        for (var each : SimulationTweaks.TimeOfDay.values()) {
            presets[each.ordinal()] = button(
                    each.translationKey(),
                    "time_" + each.name().toLowerCase(Locale.ROOT),
                    () -> SimulationTweaks.setTimeOfDay(sandbox, each.time));
        }
        group.addConfigurators(
                time,
                actions(group, KEY + "time_presets", presets),
                id(rule(KEY + "daylight_cycle", context, GameRules.RULE_DAYLIGHT), "daylight_cycle"),
                id(
                        new SelectorConfigurator<>(
                                KEY + "weather",
                                () -> SimulationTweaks.weather(sandbox),
                                weather -> SimulationTweaks.setWeather(sandbox, weather),
                                SimulationTweaks.Weather.CLEAR,
                                true,
                                List.of(SimulationTweaks.Weather.values()),
                                SimulationTweaks.Weather::translationKey),
                        "weather"),
                id(rule(KEY + "weather_cycle", context, GameRules.RULE_WEATHER_CYCLE), "weather_cycle"));
        group.setTips(Component.translatable(KEY + "world.tips"));
    }

    private static void speed(ConfiguratorGroup group, Context context) {
        group.addConfigurators(id(
                new SelectorConfigurator<>(
                        KEY + "game_speed",
                        () -> SimulationTweaks.speed(context.server()),
                        factor -> SimulationTweaks.setSpeed(context.player(), factor),
                        1f,
                        true,
                        SimulationTweaks.SPEEDS,
                        SimulationSettings::speedLabel),
                "game_speed"));
        group.setTips(Component.translatable(KEY + "shared.tips"));
    }

    private static void rules(ConfiguratorGroup group, Context context) {
        MinecraftServer server = context.server();
        group.addConfigurators(id(
                new SelectorConfigurator<>(
                        KEY + "difficulty",
                        () -> server.getWorldData().getDifficulty(),
                        difficulty -> SimulationTweaks.setDifficulty(context.player(), difficulty),
                        Difficulty.NORMAL,
                        true,
                        List.of(Difficulty.values()),
                        difficulty -> "options.difficulty." + difficulty.getKey()),
                "difficulty"));
        for (GameRules.Key<GameRules.BooleanValue> each : SimulationTweaks.RULES) {
            group.addConfigurators(id(rule(each.getDescriptionId(), context, each), "rule_" + each.getId()));
        }
        group.setTips(Component.translatable(KEY + "shared.tips"));
    }

    private static BooleanConfigurator rule(String name, Context context, GameRules.Key<GameRules.BooleanValue> rule) {
        return new BooleanConfigurator(
                name,
                () -> context.server().getGameRules().getBoolean(rule),
                on -> SimulationTweaks.setGameRule(context.player(), rule, on),
                false,
                true);
    }

    static String gameModeKey(GameType mode) {
        return "selectWorld.gameMode." + mode.getName();
    }

    static String speedLabel(float factor) {
        return "×" + (factor == (int) factor ? String.valueOf((int) factor) : String.valueOf(factor));
    }

    private static <T extends Configurator> T id(T row, String name) {
        row.setId("es_settings_" + name);
        return row;
    }

    private record Action(String text, String name, Runnable run) {}

    private static Action button(String text, String name, Runnable run) {
        return new Action(text, name, run);
    }

    /** A row of buttons, each done on the server's thread as the group's writes are. */
    private static Configurator actions(ConfiguratorGroup group, String name, Action... actions) {
        var row = new Configurator();
        row.setLabel(Component.translatable(name));
        for (Action each : actions) {
            var button = new Button();
            button.setText(Component.translatable(each.text()));
            button.setId("es_settings_" + each.name());
            button.setOnClick(e -> group.write(each.run()));
            button.layout(l -> {
                l.flexGrow(1);
                l.flexShrink(1);
                l.flexBasis(0);
                l.minWidth(0);
            });
            row.inlineContainer.addChild(button);
        }
        row.inlineContainer.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.gapAll(2);
        });
        return row;
    }
}
