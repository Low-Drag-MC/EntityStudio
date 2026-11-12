package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.ChatMarkup;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A command in the example command's lines copies itself on click</b>, as vanilla's {@code /seed} does, and goes into
 * the chat box on shift-click. Here rather than beside the rest of {@code ChatMarkupTest}: its hover text needs the
 * game's registries.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ChatMarkupGameTest {

    private ChatMarkupGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCommandCopiesItselfOnClickAndGoesIntoTheChatBoxOnShiftClick(GameTestHelper helper) {
        List<Component> commands =
                all(ChatMarkup.line("spawn one: {c:/es spawn entitystudio:a/b}, then {c:/es walk 4}")).stream()
                        .filter(c -> c.getStyle().getClickEvent() != null)
                        .toList();
        helper.assertTrue(commands.size() == 2, "two commands, found " + commands.size());
        Component spawn = commands.get(0);
        ClickEvent click = spawn.getStyle().getClickEvent();
        helper.assertValueEqual(spawn.getString(), "/es spawn entitystudio:a/b", "the command shown");
        helper.assertValueEqual(click.getAction(), ClickEvent.Action.COPY_TO_CLIPBOARD, "what a click does");
        helper.assertValueEqual(click.getValue(), "/es spawn entitystudio:a/b", "what a click copies");
        helper.assertValueEqual(
                spawn.getStyle().getInsertion(), "/es spawn entitystudio:a/b", "what shift-click types");
        helper.assertTrue(
                spawn.getStyle().getHoverEvent() != null
                        && spawn.getStyle().getHoverEvent().getAction() == HoverEvent.Action.SHOW_TEXT,
                "it says so when hovered");
        helper.assertValueEqual(
                spawn.getStyle().getColor(), TextColor.fromLegacyFormat(ChatFormatting.GREEN), "colour");
        helper.assertValueEqual(
                Objects.requireNonNull(commands.get(1).getStyle().getClickEvent())
                        .getValue(),
                "/es walk 4",
                "the second command copied");
        helper.succeed();
    }

    private static List<Component> all(Component root) {
        List<Component> found = new ArrayList<>();
        collect(root, found);
        return found;
    }

    private static void collect(Component component, List<Component> found) {
        found.add(component);
        if (component.getContents() instanceof TranslatableContents translatable) {
            for (Object arg : translatable.getArgs()) {
                if (arg instanceof Component inner) {
                    collect(inner, found);
                }
            }
        }
        component.getSiblings().forEach(sibling -> collect(sibling, found));
    }
}
