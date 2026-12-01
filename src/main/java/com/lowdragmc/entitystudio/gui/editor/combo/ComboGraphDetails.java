package com.lowdragmc.entitystudio.gui.editor.combo;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.combo.ComboWindows;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.CooldownRows;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.EffectEntryRows;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * What the combo graph tab's Details pane shows (doc 57 §11.3): the selected move's fields, or the selected way on's.
 * Every row writes straight into the tab's graph and then records the edit ({@link ComboGraphEditorView#commit}).
 */
final class ComboGraphDetails {

    private ComboGraphDetails() {}

    /** A move: what it plays, where it may be cut, what it costs and holds, whether anything follows it. */
    static IConfigurable move(ComboGraphEditorView host, ComboMove move) {
        return IConfigurable.create(father -> {
            ConfiguratorGroup group = new ConfiguratorGroup("es.combo.move", false);
            group.setId("es_combo_move_details");
            // not re-read from the move as it is typed: the move keeps the name stripped, and a field put back
            // to that on every keystroke eats the space before the next word, and snaps a cleared field back to
            // the old name
            StringConfigurator name = new StringConfigurator(
                    "es.combo.move.name",
                    move::name,
                    edit(host, "es.combo.undo.rename_move", value -> {
                        if (value != null && !value.isBlank()) {
                            move.setName(value.strip());
                        }
                    }),
                    "Move",
                    false);
            name.setTips("es.combo.move.name.tips");
            name.textField.setId("es_combo_move_name");
            // another move's name shows red and is not taken: a start by name finds only the first of two
            name.textField.setTextValidator(
                    text -> text == null || text.isBlank() || nameFree(host.graph(), move, text.strip()));
            var montage = AssetPickers.row(
                    "es.combo.move.montage",
                    ESAssetKinds.MONTAGE,
                    move::montage,
                    edit(host, "es.combo.undo.edit", move::setMontage));
            montage.setTips("es.combo.move.montage.tips");
            NumberConfigurator rate = new NumberConfigurator(
                    "es.combo.move.play_rate",
                    move::playRate,
                    edit(host, "es.combo.undo.edit", value -> move.setPlayRate(value.floatValue())),
                    1f,
                    true);
            rate.setRange(0.05f, 10f).setWheel(0.05f);
            rate.setTips("es.combo.move.play_rate.tips");
            // where it goes on to the next: which of its montage's Combo Cancel Points — the markers are set on the
            // montage's timeline, the move picks one by name, as a way on picks a combo window
            AtomicReference<List<String>> points = new AtomicReference<>(cancelPointNames(move));
            SelectorConfigurator<String> cancelAt = new SelectorConfigurator<>(
                    "es.combo.move.cancel_at",
                    move::cancelPointName,
                    edit(host, "es.combo.undo.edit", move::setCancelPointName),
                    "",
                    true,
                    points.get(),
                    point -> point.isEmpty() ? "es.combo.move.cancel_at.earliest" : point);
            cancelAt.selector.setId("es_combo_move_cancel_point");
            Label cancelPoint = new Label();
            cancelPoint.setId("es_combo_move_cancel_at");
            cancelPoint.setValue(cancelPointText(move));
            cancelPoint.addEventListener(UIEvents.TICK, e -> {
                cancelPoint.setValue(cancelPointText(move));
                // markers added or renamed on the montage while this is up: offered at once
                List<String> now = cancelPointNames(move);
                if (!now.equals(points.get())) {
                    points.set(now);
                    cancelAt.selector.setCandidates(now);
                }
            });
            cancelAt.addInlineChild(cancelPoint);
            cancelAt.setTips("es.combo.move.cancel_at.tips");
            var latePress = new SelectorConfigurator<>(
                    "es.combo.move.late_press",
                    move::latePress,
                    edit(host, "es.combo.undo.edit", move::setLatePress),
                    ComboLatePress.NOTHING,
                    true,
                    List.of(ComboLatePress.values()),
                    EnumAccessor::getEnumDisplayKey);
            latePress.setTips("es.combo.move.late_press.tips");
            latePress.selector.setId("es_combo_move_late_press");
            // only a move with keys of its own has a press after its windows to answer; on the group, which ticks
            // while the row is hidden
            latePress.setDisplay(hasOwnKeys(host.graph(), move));
            group.addEventListener(UIEvents.TICK, e -> latePress.setDisplay(hasOwnKeys(host.graph(), move)));
            BooleanConfigurator finisher = new BooleanConfigurator(
                    "es.combo.move.finisher",
                    move::finisher,
                    edit(host, "es.combo.undo.edit", move::setFinisher),
                    false,
                    true);
            finisher.setTips("es.combo.move.finisher.tips");
            // how its play takes the body — Play Montage And Wait's two pins, for one move
            var mix = new SelectorConfigurator<>(
                    "es.combo.move.mix_mode",
                    move::mixMode,
                    edit(host, "es.combo.undo.edit", move::setMixMode),
                    MoveMixMode.OVERRIDE_ALL,
                    true,
                    List.of(MoveMixMode.values()),
                    EnumAccessor::getEnumDisplayKey);
            mix.setTips("es.combo.move.mix_mode.tips");
            var turn = new SelectorConfigurator<>(
                    "es.combo.move.turn",
                    move::turn,
                    edit(host, "es.combo.undo.edit", move::setTurn),
                    RootMotionTurn.MOVER_SETTING,
                    true,
                    List.of(RootMotionTurn.values()),
                    EnumAccessor::getEnumDisplayKey);
            turn.setTips("es.combo.move.turn.tips");
            group.addConfigurators(name, montage, rate, cancelAt, latePress, finisher, mix, turn);

            ConfiguratorGroup costs = new ConfiguratorGroup("es.combo.move.group.effects", false);
            // the cost and the cooldown as an ability's are laid out
            costs.addConfigurators(EffectEntryRows.entry(
                    "es.combo.move.cost",
                    "es.combo.move.cost.tips",
                    move::cost,
                    edit(host, "es.combo.undo.edit", move::setCost),
                    "es_combo_move_cost"));
            costs.addConfigurators(CooldownRows.of(
                            new CooldownRows.Keys(
                                    "es.combo.move.cooldown_seconds",
                                    "es.combo.move.cooldown_seconds.tips",
                                    "es.combo.move.cooldown_tags",
                                    "es.combo.move.cooldown_tags.tips",
                                    "es.combo.move.cooldown_custom",
                                    "es.combo.move.cooldown_custom.tips",
                                    "es.combo.move.cooldown",
                                    "es.combo.move.cooldown.tips"),
                            "es_combo_move_cooldown",
                            move::cooldownSeconds,
                            ComboGraphDetails.<Number>edit(
                                    host, "es.combo.undo.edit", value -> move.setCooldownSeconds(value.floatValue())),
                            move::cooldownTags,
                            edit(host, "es.combo.undo.edit", move::setCooldownTags),
                            move::cooldownEffect,
                            edit(host, "es.combo.undo.edit", move::setCooldownEffect),
                            move::cooldownEffectRef)
                    .toArray(Configurator[]::new));
            var effects = EffectEntryRows.list(
                    "es.combo.move.start_effects",
                    "es.combo.move.start_effects.tips",
                    "es.combo.move.start_effect",
                    "es.combo.move.start_effect.tips",
                    move::startEffects,
                    edit(host, "es.combo.undo.edit", move::setStartEffects),
                    "es_combo_move_start_effect");
            costs.addConfigurators(effects);

            ConfiguratorGroup tags = new ConfiguratorGroup("es.combo.move.group.tags", false);
            tags.addConfigurators(
                    GameplayTagContainerConfigurator.of(
                                    "es.combo.move.cancel_tags",
                                    move::cancelAbilitiesWithTag,
                                    edit(host, "es.combo.undo.edit", move::setCancelAbilitiesWithTag),
                                    true)
                            .setTips("es.combo.move.cancel_tags.tips"),
                    GameplayTagContainerConfigurator.of(
                                    "es.combo.move.owned_tags",
                                    move::ownedTags,
                                    edit(host, "es.combo.undo.edit", move::setOwnedTags),
                                    true)
                            .setTips("es.combo.move.owned_tags.tips"),
                    GameplayTagContainerConfigurator.of(
                                    "es.combo.move.committed_tags",
                                    move::committedTags,
                                    edit(host, "es.combo.undo.edit", move::setCommittedTags),
                                    true)
                            .setTips("es.combo.move.committed_tags.tips"));
            father.addConfigurators(group, costs, tags);
        });
    }

    /**
     * What the move's cancel point row says: the seconds the marker it picks is at, or that the move plays out — the
     * montage marking none, or none by the name it picks.
     */
    private static Component cancelPointText(ComboMove move) {
        ComboWindows windows = windowsOf(move);
        String name = move.cancelPointName();
        if (windows != null && windows.marksCancelPoint(name)) {
            return Component.translatable(
                    "es.combo.move.cancel_at.at", String.format(Locale.ROOT, "%.2f", windows.cancelPoint(name)));
        }
        return name.isEmpty()
                ? Component.translatable("es.combo.move.cancel_at.none")
                : Component.translatable("es.combo.move.cancel_at.missing").withStyle(ChatFormatting.RED);
    }

    /**
     * The markers a move may pick: the earliest, whatever it is called, and every name on its montage's — and the name
     * already picked, should the montage not have it (yet), so choosing does not lose it.
     */
    private static List<String> cancelPointNames(ComboMove move) {
        List<String> names = new ArrayList<>();
        names.add("");
        ComboWindows windows = windowsOf(move);
        if (windows != null) {
            names.addAll(windows.cancelPointNames());
        }
        if (!names.contains(move.cancelPointName())) {
            names.add(move.cancelPointName());
        }
        return names;
    }

    /** Whether {@code move} may be called {@code name}: no other move of the graph is. */
    static boolean nameFree(ComboGraph graph, ComboMove move, String name) {
        ComboMove holder = graph.moveNamed(name);
        return holder == null || holder == move;
    }

    /** Ways on of its own, or the entry's way to it: the keys After Its Windows is about (ComboRules.decide). */
    private static boolean hasOwnKeys(ComboGraph graph, ComboMove move) {
        if (!graph.linksFrom(move.id()).isEmpty()) {
            return true;
        }
        for (ComboLink entry : graph.linksFrom(null)) {
            if (move.id().equals(entry.to())) {
                return true;
            }
        }
        return false;
    }

    private static ComboWindows windowsOf(ComboMove move) {
        Montage asset =
                move.montage().isEmpty() ? null : AssetLookup.findByRef(MontageResource.INSTANCE, move.montage());
        return asset == null ? null : ComboWindows.of(asset);
    }

    /**
     * A way on: the press it takes, the window of the move it leaves it must be pressed in, what the body must hold, and
     * where it is tried among its move's ways for one press.
     */
    static IConfigurable link(ComboGraphEditorView host, ComboLink link) {
        ComboGraph graph = host.graph();
        ComboMove from = graph.move(link.from());
        ComboMove to = graph.move(link.to());
        String title = (from == null ? Component.translatable("es.node.entry").getString() : from.name()) + " → "
                + (to == null ? "?" : to.name());
        return IConfigurable.create(father -> {
            ConfiguratorGroup group = new ConfiguratorGroup(title, false);
            group.setId("es_combo_link_details");
            GameplayTagConfigurator input = new GameplayTagConfigurator(
                    "es.combo.link.input",
                    () -> link.input().name(),
                    edit(host, "es.combo.undo.edit", value -> {
                        // an author still typing has not named a tag yet
                        GameplayTag tag =
                                value == null || value.isEmpty() ? GameplayTag.NONE : GameplayTag.tryOf(value);
                        if (tag != null) {
                            link.setInput(tag);
                        }
                    }),
                    true);
            input.setTips("es.combo.link.input.tips");
            input.setId("es_combo_link_input");
            group.addConfigurator(input);
            NumberConfigurator minHeld = new NumberConfigurator(
                    "es.combo.link.min_held",
                    link::minHeldSeconds,
                    edit(host, "es.combo.undo.edit", value -> link.setMinHeldSeconds(value.floatValue())),
                    0f,
                    true);
            minHeld.setRange(0f, 30f).setWheel(0.1f);
            minHeld.setTips("es.combo.link.min_held.tips");
            minHeld.textField.setId("es_combo_link_min_held");
            minHeld.setDisplay(link.timing() == ComboTiming.RELEASE);
            // a hold from the entry would start nothing
            // an entry link written as a hold (in a file, from Java) is still listed, so it shows and can be changed
            List<ComboTiming> timings = from == null && link.timing() != ComboTiming.HOLD
                    ? List.of(ComboTiming.PRESS, ComboTiming.RELEASE)
                    : List.of(ComboTiming.values());
            SelectorConfigurator<ComboTiming> timing = new SelectorConfigurator<>(
                    "es.combo.link.timing",
                    link::timing,
                    edit(host, "es.combo.undo.edit", chosen -> {
                        link.setTiming(chosen);
                        minHeld.setDisplay(link.timing() == ComboTiming.RELEASE);
                    }),
                    ComboTiming.PRESS,
                    true,
                    timings,
                    chosen -> "es.combo.link.timing." + chosen.name().toLowerCase(Locale.ROOT));
            timing.setTips("es.combo.link.timing.tips");
            timing.selector.setId("es_combo_link_timing");
            group.addConfigurator(timing);
            group.addConfigurator(minHeld);
            if (from != null) {
                AtomicReference<List<String>> windows = new AtomicReference<>(windowNames(from, link.window()));
                SelectorConfigurator<String> window = new SelectorConfigurator<>(
                        "es.combo.link.window",
                        link::window,
                        edit(host, "es.combo.undo.edit", link::setWindow),
                        "",
                        true,
                        windows.get(),
                        name -> name.isEmpty() ? "es.combo.link.window.whole" : name);
                window.setTips("es.combo.link.window.tips");
                window.selector.setId("es_combo_link_window");
                // a window renamed or taken off the montage: the way can never be taken, as the cancel point says of
                // a marker that is gone
                Label missing = new Label();
                missing.setId("es_combo_link_window_missing");
                missing.setValue(
                        Component.translatable("es.combo.link.window.missing").withStyle(ChatFormatting.RED));
                missing.setDisplay(
                        !link.window().isEmpty() && !montageWindowNames(from).contains(link.window()));
                // windows added or renamed on the montage while this is up: offered at once, not on the next select.
                // Heard on the row, not the label: a hidden element does not tick, so it could never show itself
                window.addEventListener(UIEvents.TICK, e -> {
                    List<String> now = windowNames(from, link.window());
                    if (!now.equals(windows.get())) {
                        windows.set(now);
                        window.selector.setCandidates(now);
                    }
                    missing.setDisplay(!link.window().isEmpty()
                            && !montageWindowNames(from).contains(link.window()));
                });
                window.addInlineChild(missing);
                group.addConfigurator(window);
                BooleanConfigurator immediate = new BooleanConfigurator(
                        "es.combo.link.immediate",
                        link::immediate,
                        edit(host, "es.combo.undo.edit", link::setImmediate),
                        false,
                        true);
                immediate.setTips("es.combo.link.immediate.tips");
                group.addConfigurator(immediate);
            }
            // the row writes into the requirements' own two containers in place and hands the same one back: only
            // the edit is left to record
            group.addConfigurators(
                    GameplayTagContainerConfigurator.of(
                                    "es.combo.link.require_tags",
                                    () -> link.requirements().require(),
                                    edit(host, "es.combo.undo.edit", tags -> {}),
                                    true)
                            .setTips("es.combo.link.require_tags.tips"),
                    GameplayTagContainerConfigurator.of(
                                    "es.combo.link.ignore_tags",
                                    () -> link.requirements().ignore(),
                                    edit(host, "es.combo.undo.edit", tags -> {}),
                                    true)
                            .setTips("es.combo.link.ignore_tags.tips"),
                    // the requirements' third part, which the runtime checks too (ComboRun.met)
                    new GameplayTagQueryConfigurator(
                                    "es.combo.link.query",
                                    () -> link.requirements().query().write(),
                                    edit(host, "es.combo.undo.edit", text -> {
                                        GameplayTagQuery query = GameplayTagQuery.tryParse(text);
                                        if (query != null) {
                                            GameplayTagRequirements was = link.requirements();
                                            link.setRequirements(
                                                    new GameplayTagRequirements(was.require(), was.ignore(), query));
                                        }
                                    }),
                                    true)
                            .setTips("es.combo.link.query.tips"));
            int siblings = graph.linksFrom(link.from()).size();
            if (siblings > 1) {
                NumberConfigurator order = new NumberConfigurator(
                        "es.combo.link.order",
                        () -> orderOf(host.graph(), link) + 1,
                        edit(host, "es.combo.undo.edit", value -> reorder(host.graph(), link, value.intValue() - 1)),
                        1,
                        true);
                order.setRange(1, siblings).setWheel(1);
                order.setTips("es.combo.link.order.tips");
                order.textField.setId("es_combo_link_order");
                group.addConfigurator(order);
            }
            father.addConfigurator(group);
        });
    }

    /**
     * The windows a way from {@code from} may name: the whole move, and every combo window on its montage — and the name
     * already set, should the montage not have it (yet), so choosing does not lose it.
     */
    private static List<String> windowNames(ComboMove from, String current) {
        List<String> names = new ArrayList<>();
        names.add("");
        for (String name : montageWindowNames(from)) {
            if (!names.contains(name)) {
                names.add(name);
            }
        }
        if (!names.contains(current)) {
            names.add(current);
        }
        return names;
    }

    /** The names of the combo windows on {@code from}'s montage; an unnamed one is the whole move to a way. */
    private static List<String> montageWindowNames(ComboMove from) {
        List<String> names = new ArrayList<>();
        Montage montage =
                from.montage().isEmpty() ? null : AssetLookup.findByRef(MontageResource.INSTANCE, from.montage());
        if (montage != null) {
            for (ComboWindows.Window window : ComboWindows.of(montage).windows()) {
                if (!window.name().isEmpty() && !names.contains(window.name())) {
                    names.add(window.name());
                }
            }
        }
        return names;
    }

    /** Where {@code link} is among its move's ways, from 0. */
    private static int orderOf(ComboGraph graph, ComboLink link) {
        return Math.max(0, graph.linksFrom(link.from()).indexOf(link));
    }

    /** Puts {@code link} at {@code index} among its move's ways — before the sibling there, or after the last. */
    private static void reorder(ComboGraph graph, ComboLink link, int index) {
        List<ComboLink> siblings = graph.linksFrom(link.from());
        int from = siblings.indexOf(link);
        int to = Math.max(0, Math.min(index, siblings.size() - 1));
        if (from < 0 || from == to) {
            return;
        }
        // the sibling's place in the whole list: taken out first, a link moving later lands just after it (everything
        // behind it shifted up one), one moving earlier just before it
        graph.moveLink(link.id(), graph.links().indexOf(siblings.get(to)));
    }

    /**
     * {@code setter}, then the edit recorded as an undo step named {@code nameKey} — one row's: each call is one row, and
     * its run of changes (a number typed, a picker browsed) is one step.
     */
    private static <T> Consumer<T> edit(ComboGraphEditorView host, String nameKey, Consumer<T> setter) {
        Object row = new Object();
        return value -> {
            setter.accept(value);
            host.commit(nameKey, row);
        };
    }
}
