package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDetailsPanel;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.notify.*;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>The four move windows in a montage's Details</b> (doc 57): each one inspected as the timeline inspects a notify,
 * its rows drawn — the Input Lock Window's checklist of the fields a lock can take out, a field ticked writing back to
 * the window — and a screenshot of each, to read the layout by. On the timeline, a Turn Window's bar names its mode as
 * its dropdown does.
 */
@LDLRegisterClient(
        name = "es_move_windows_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MoveWindowsEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioMoveWindows";

    private final InputLockWindowNotify lock = new InputLockWindowNotify();
    private final TurnWindowNotify turn = new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 45f);
    private final InterruptWindowNotify interrupt = new InterruptWindowNotify(List.of("ability.dodge"));
    private final ComboWindowNotify combo = new ComboWindowNotify(GameplayTag.of("combo.next"));
    private final InputContextWindowNotify context = new InputContextWindowNotify(BuiltinInputs.DEFAULT_CONTROLS);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "montage")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    private Montage montage() {
        return new Montage(
                NAME,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment("swing", 0f, 2f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[] {
                    NotifyEvent.state(1, 0f, 0.8f, 0, new InputLockWindowNotify()),
                    NotifyEvent.state(2, 0.2f, 0.6f, 1, new TurnWindowNotify(TurnMode.LOCKED, 360f)),
                    NotifyEvent.state(3, 1.0f, 1.0f, 2, new InterruptWindowNotify(List.of("ability.dodge"))),
                    NotifyEvent.state(4, 0.6f, 0.6f, 3, new ComboWindowNotify(GameplayTag.of("combo.next")))
                },
                new NotifyTrack[] {
                    new NotifyTrack("Lock"),
                    new NotifyTrack("Turn"),
                    new NotifyTrack("Interrupt"),
                    new NotifyTrack("Combo")
                });
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(300)
                .step(
                        "make the montage and open it",
                        ctx -> EsUiTest.addAndOpen(ctx, MontageResource.INSTANCE, NAME, montage()));
        s.waitUntil("its Details", ctx -> ctx.exists("#es_montage_details"));
        s.waitUntil("the Turn Window's bar names its mode as the dropdown does, not by its id", ctx -> {
            StringBuilder bars = new StringBuilder();
            for (UIElement bar : EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_montage_item_")) {
                bars.append(EsUiTest.textOf(bar)).append(" | ");
            }
            ctx.log("bars: " + bars);
            String locked = Component.translatable(TurnMode.class.getName() + "." + TurnMode.LOCKED.name())
                    .getString();
            return bars.toString().contains(locked) && !bars.toString().contains("locked");
        });

        s.group("an Input Lock Window: the fields a lock can take out, the four it locks ticked", g -> {
            inspect(g, lock);
            g.waitUntil(
                    "its checklist",
                    ctx -> ctx.exists("#es_input_lock_fields") && ctx.exists("#es_input_lock_field_es_character_jump"));
            g.check("Jump ticked", ctx -> row(ctx, "jump").getValue())
                    .check("Sprint not", ctx -> !row(ctx, "sprint").getValue())
                    .check(
                            "the view is not offered — the controller's look lock is",
                            ctx -> !ctx.exists("#es_input_lock_field_es_character_control_rotation"))
                    .screenshot("move_windows_01_input_lock");
            EsUiTest.clickPoint(g, "tick Sprint", ctx -> centre(row(ctx, "sprint").toggle.toggleButton));
            g.waitUntil("⭐ written back to the window", ctx -> lock.fields().contains(CharacterIntentBlock.SPRINT))
                    .check("and the rest kept", ctx -> lock.fields()
                            .containsAll(List.of(
                                    CharacterIntentBlock.MOVE,
                                    CharacterIntentBlock.JUMP,
                                    CharacterIntentBlock.CROUCH)));
        });

        s.group("a Turn Window: what turns the body, how fast, and for whom", g -> {
            inspect(g, turn);
            g.settleMs(300).screenshot("move_windows_02_turn");
        });

        s.group("an Interruptible Window: who may cut the move short", g -> {
            inspect(g, interrupt);
            g.settleMs(300).screenshot("move_windows_03_interrupt");
        });

        s.group("a Combo Window: the tag the next stage requires", g -> {
            inspect(g, combo);
            g.settleMs(300).screenshot("move_windows_04_combo");
        });

        s.group("an Input Context Window: the context the player's keys take on for the span", g -> {
            inspect(g, context);
            g.settleMs(300).screenshot("move_windows_05_input_context");
        });
    }

    private static void inspect(ScenarioBuilder g, IConfigurable notify) {
        g.step("inspect it", ctx -> ctx.el("#es_montage_details")
                .as(MontageDetailsPanel.class)
                .inspect(notify));
    }

    private static BooleanConfigurator row(TestContext ctx, String field) {
        return ctx.el("#es_input_lock_field_es_character_" + field).as(BooleanConfigurator.class);
    }

    private static float[] centre(UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }
}
