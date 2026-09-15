package com.lowdragmc.entitystudio.client;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.gui.editor.example.RibbonExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredSet;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

import static com.lowdragmc.lowdraglib2.client.ClientCommands.createLiteral;

@OnlyIn(Dist.CLIENT)
public class ClientCommands {

    @SuppressWarnings("unchecked")
    public static <S> List<LiteralArgumentBuilder<S>> createClientCommands() {
        return List.of(
                (LiteralArgumentBuilder<S>) exampleCommand(),
                (LiteralArgumentBuilder<S>) createLiteral("entitystudio_editor").executes(context -> {
                    if (Platform.getMinecraftServer() != null && !Platform.getMinecraftServer().isSingleplayer()) {
                        context.getSource().sendFailure(Component.literal("This command can only be used in singleplayer"));
                        return 0;
                    }
                    var minecraft = Minecraft.getInstance();
                    if (minecraft.player == null) return 0;
                    var ui = new ModularUI(UI.of(EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new).setId("es_editor")))
                            .shouldCloseOnEsc(false)
                            .shouldCloseOnKeyInventory(false);
                    minecraft.setScreen(new ModularUIScreen(ui, Component.empty()));
                    return 1;
                })
        );
    }

    /**
     * <b>{@code /entitystudio_example <character|sword|ribbon>} — builds an example into the open
     * project</b>, and says what to do with it.
     *
     * <p>Why a command exists at all: {@code CharacterExample.install} and its sword counterpart are
     * what the two example characters <i>are</i> — a recipe over the imported model rather than a
     * binary — and until this they were only ever called by the test scenarios. So the examples could
     * be asserted and not <b>tried</b>: there was no way for a person to get one into a world, which
     * is no way to ship an example.
     *
     * <p>Client-side, because building one writes assets into the editor's open project: the source
     * model has to be in that project's library already (import the {@code .glb} in the Resources
     * panel first). A source that is not there, or one missing a clip the recipe cannot do without,
     * comes back as a message naming it rather than as a stack trace in the log.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> exampleCommand() {
        return createLiteral("entitystudio_example")
                .then(createLiteral("character").executes(context -> install(context.getSource(), Which.CHARACTER)))
                .then(createLiteral("sword").executes(context -> install(context.getSource(), Which.SWORD)))
                .then(createLiteral("withered").executes(context -> install(context.getSource(), Which.WITHERED)))
                .then(createLiteral("ribbon").executes(context -> install(context.getSource(), Which.RIBBON)));
    }

    /**
     * Which example to build. A name rather than the {@code boolean} this was when there were two of
     * them — the third one is what makes "the other one" stop meaning anything.
     */
    private enum Which {
        CHARACTER, SWORD,
        /** The four-way locomotion set — see {@link WitheredExample}. */
        WITHERED,
        /**
         * The physics ribbon. ⚠️ The only one that needs <b>no imported source</b>: its rig and its mesh
         * are built from code, so it works in an empty project (see {@link RibbonExample}).
         */
        RIBBON
    }

    private static int install(CommandSourceStack source, Which which) {
        try {
            String prefab;
            String next;
            if (which == Which.RIBBON) {
                prefab = RibbonExample.install("Ribbon").toString();
                next = "spawn it and send it somewhere: /es spawn " + prefab + "  then  /es walk 4 — "
                        + "the ribbon has no animation at all, so everything it does is the solver "
                        + "reacting to the body being carried";
            } else if (which == Which.SWORD) {
                var built = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfMan", 180f);
                prefab = built.prefabRef().toString();
                // ⚠️ The perspective is part of the instructions, not a footnote: the combat context is
                // live in third person only (SwordInputExample.combat), so in first person the mouse is
                // vanilla's — which is the point, and which looks exactly like the example being broken
                // to somebody who was not told.
                // ⚠️⚠️ And the other half of it, which is the half a player hits first: that context
                // takes BOTH mouse buttons away from vanilla while it is live, so behind the shoulder
                // there is no mining, placing, chest opening or eating. Discovering that by trying to
                // open a door reads as the mod having broken the game.
                next = "press F5 first — in third person left click attacks (chain it), right click is "
                        + "the heavy, R draws and sheathes, V dodges; the mouse belongs to the character "
                        + "there, so mining, placing and using items are off until you press F5 back to "
                        + "first person";
                if (!built.missingClips().isEmpty()) {
                    source.sendSystemMessage(Component.literal(
                            "[es] built without " + built.missingClips() + " — whatever wanted them was left out"));
                }
            } else if (which == Which.WITHERED) {
                // ⚠️ 0, and it is the whole reason this character exists: the body is locked to the
                // camera, so the angle between where it faces and where it travels becomes a full
                // strafe axis and the 2D blend space has something to blend. The other two examples
                // pass 180 because neither has sideways clips.
                var built = WitheredExample.install("withered", WitheredSet.WITHERED, "Withered", 0f);
                prefab = built.prefabRef().toString();
                // ⚠️ The perspective first, and not as a footnote: the whole context is third-person
                // only (WitheredInputExample says why), so in first person WASD does nothing at all
                // — which looks exactly like the prefab being broken to somebody who was not told.
                next = "press F5 first — the controls are third person only. Then WASD walks in four "
                        + "directions (the body holds the camera, so strafing plays the sideways "
                        + "clips), space jumps, shift dodges whichever way you are holding, and left "
                        + "click starts a three-stage chain you continue by clicking again during each "
                        + "blow lands. ⚠️ Behind the shoulder the mouse belongs to the character, so "
                        + "mining, placing, using items and opening things are all off until you "
                        + "press F5 back to first person";
            } else {
                var built = CharacterExample.install("mc_man", ClipSet.MC_MAN, "McMan", 180f);
                prefab = built.prefabRef().toString();
                next = "WASD walks, space jumps, left click attacks";
            }
            source.sendSystemMessage(Component.literal("[es] built " + prefab));
            source.sendSystemMessage(Component.literal("[es] wear it:  /es mount @s body " + prefab + " replace"));
            source.sendSystemMessage(Component.literal("[es] or spawn one to look at:  /es spawn " + prefab));
            source.sendSystemMessage(Component.literal("[es] then: " + next));
            return 1;
        } catch (RuntimeException e) {
            // ⚠️ The message, not the stack: every way this fails is something the person can fix —
            // the source model is not in the project, or it has no clip for a role the recipe needs.
            source.sendFailure(Component.literal("[es] could not build the example: " + e.getMessage()));
            return 0;
        }
    }
}
