package com.lowdragmc.entitystudio.client;

import static com.lowdragmc.lowdraglib2.client.ClientCommands.createLiteral;

import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.lowdragmc.entitystudio.client.render.ClothOutlines;
import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.OutlineView;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.preload.PreloadHandle;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.photon.gui.editor.FXDocuments;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class ClientCommands {

    /**
     * The client half of {@code /es}; the server registers its own {@code /es} root in {@code ESCommands}.
     *
     * <p>Two roots of the same name work because NeoForge runs a command on the client only when the client tree
     * knows it, and sends an unknown command or first argument on to the server. So no first-level name may be
     * used on both sides: the client's would shadow the server's.
     *
     * <p>No permission level: each of these acts on this client only, or asks the server, which checks
     * ({@code SimulationNetwork.mayUse}, {@code DebugNetwork}). A development run adds {@code example} and
     * {@code feetlog} ({@code gui.editor.example.ExampleCommands}).
     */
    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return createLiteral("es")
                .then(editorCommand())
                .then(debuggerCommand())
                .then(spikesCommand())
                .then(preloadCommand())
                .then(clothCommand());
    }

    /**
     * {@code /es cloth show <view>} and {@code /es cloth hide <view>}: what F3+B draws over every cloth in the world
     * ({@link ClothOutlines}) — the cloth editor's debug views, named as its Show menu names them, for this session;
     * {@code /es cloth show} alone lists every view and which are on. Said in the player's language, as the editor's
     * menu is.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> clothCommand() {
        LiteralArgumentBuilder<CommandSourceStack> show = createLiteral("show").executes(context -> {
            sayClothViews(context.getSource());
            return 1;
        });
        LiteralArgumentBuilder<CommandSourceStack> hide = createLiteral("hide");
        for (ClothDebugLines.View view : ClothDebugLines.View.values()) {
            show.then(createLiteral(view.command()).executes(context -> clothView(context.getSource(), view, true)));
            hide.then(createLiteral(view.command()).executes(context -> clothView(context.getSource(), view, false)));
        }
        return createLiteral("cloth").then(show).then(hide);
    }

    private static int clothView(CommandSourceStack source, ClothDebugLines.View view, boolean on) {
        ClothOutlines.show(view, on);
        sayClothViews(source);
        if (!Minecraft.getInstance().getEntityRenderDispatcher().shouldRenderHitBoxes()
                || !OutlineView.current().cloth()) {
            point(source, I18n.get("es.command.cloth.hitboxes"));
        }
        return 1;
    }

    /** Every view, its command name, and whether F3+B draws it now. */
    private static void sayClothViews(CommandSourceStack source) {
        say(source, I18n.get("es.command.cloth.views"));
        for (ClothDebugLines.View view : ClothDebugLines.View.values()) {
            boolean on = ClothOutlines.shows(view);
            point(
                    source,
                    I18n.get(
                            on ? "es.command.cloth.view_on" : "es.command.cloth.view_off",
                            I18n.get(view.labelKey()),
                            view.command()));
        }
    }

    /**
     * {@code /es preload <prefab>}: preloads a prefab in the background (doc 66) — on this client, and on the server too
     * in a world played alone — and says when it is done; {@code /es preload unload <prefab>} unloads it on both;
     * {@code /es preload} says what is going on, and how many meshes and textures are on the GPU.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> preloadCommand() {
        return createLiteral("preload")
                .executes(context -> {
                    var client = ESPreload.client();
                    context.getSource()
                            .sendSystemMessage(Component.literal("[es] preload: " + client.pendingJobs()
                                    + " render-thread jobs queued; kept: " + client.kept() + "; resident: "
                                    + MeshRenderCache.size() + " meshes, " + ESTextureCache.size() + " textures"));
                    return 1;
                })
                .then(createLiteral("unload")
                        .then(RequiredArgumentBuilder.<CommandSourceStack, ResourceLocation>argument(
                                        "prefab", ResourceLocationArgument.id())
                                .executes(context -> {
                                    ResourceLocation prefab = context.getArgument("prefab", ResourceLocation.class);
                                    ESPreload.client().unload(prefab);
                                    var server = Minecraft.getInstance().getSingleplayerServer();
                                    if (server != null) {
                                        server.execute(() -> ESPreload.server().unload(prefab));
                                    }
                                    context.getSource().sendSystemMessage(Component.literal("[es] unloaded " + prefab));
                                    return 1;
                                })))
                .then(RequiredArgumentBuilder.<CommandSourceStack, ResourceLocation>argument(
                                "prefab", ResourceLocationArgument.id())
                        .executes(context -> {
                            ResourceLocation prefab = context.getArgument("prefab", ResourceLocation.class);
                            CommandSourceStack source = context.getSource();
                            long started = System.nanoTime();
                            var client = ESPreload.client().preload(prefab);
                            var server = Minecraft.getInstance().getSingleplayerServer();
                            CompletableFuture<PreloadHandle> serverSide = new CompletableFuture<>();
                            if (server == null) {
                                serverSide.complete(null);
                            } else {
                                server.execute(() ->
                                        serverSide.complete(ESPreload.server().preload(prefab)));
                            }
                            serverSide
                                    .thenCompose(handle -> handle == null
                                            ? client.done().thenApply(done -> (PreloadHandle) null)
                                            : CompletableFuture.allOf(client.done(), handle.done())
                                                    .thenApply(done -> handle))
                                    .thenAccept(handle -> Minecraft.getInstance()
                                            .execute(() -> source.sendSystemMessage(Component.literal(String.format(
                                                    "[es] preloaded %s in %.0f ms: %d assets here%s",
                                                    prefab,
                                                    (System.nanoTime() - started) / 1e6,
                                                    client.loaded(),
                                                    handle == null
                                                            ? ""
                                                            : ", " + handle.loaded() + " on the server")))));
                            source.sendSystemMessage(Component.literal("[es] preloading " + prefab + "..."));
                            return 1;
                        }));
    }

    /**
     * {@code /es editor}: opens the editor, or focuses it when it is already open.
     *
     * <p>Only in a world this game runs itself (single player, or hosting it on LAN): the editor works on the files in
     * this game's directory, and its sandbox and scene editing run on that world's server. Asked of the client, not of
     * {@code Platform.getMinecraftServer()}: joined to someone else's server this game runs none, and "no server
     * here" read as "not a multiplayer server" let the editor open there.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> editorCommand() {
        return createLiteral("editor").executes(context -> {
            var minecraft = Minecraft.getInstance();
            if (!minecraft.hasSingleplayerServer()) {
                context.getSource().sendFailure(Component.literal("This command can only be used in singleplayer"));
                return 0;
            }
            if (minecraft.player == null) return 0;
            // Asked before EditorWindow#open, which would build a second editor beside the one
            // already open: a window-hosted editor is not in the minimized map open() reads.
            var alreadyOpen = EditorWindow.osWindowOf(ESEditor.WINDOW_ID);
            if (alreadyOpen != null && alreadyOpen.isOpen()) {
                ensureEditor(alreadyOpen.getEditorWindow());
                alreadyOpen.window().focus();
                return 1;
            }
            var editorWindow = EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new);
            ensureEditor(editorWindow);
            // The id before it is shown: `elementsById` is filled when hosting registers the
            // tree, so an id set afterwards leaves "#es_editor" unfindable to the uitests.
            editorWindow.setId("es_editor");
            FXDocuments.makeRoomWhenDocked(editorWindow);
            // A window of its own where one can be opened, a game-window screen otherwise.
            editorWindow.show();
            return 1;
        });
    }

    /** Its window outlives the editor while an effect opened from it is still in a tab there. */
    private static void ensureEditor(EditorWindow window) {
        if (window.getEditors().keySet().stream().noneMatch(ESEditor.class::isInstance)) {
            window.createNewEditor(ESEditor::new);
        }
    }

    /**
     * {@code /es debugger} — the debugger (ability system, mover, and whatever else is
     * registered), in a window of its own.
     *
     * <p>Says so when it cannot open one. A second operating-system window is not guaranteed
     * (headless, or a platform that refuses), and a command that did nothing would be
     * indistinguishable from a broken one. {@code F3 + E} is the overlay that needs no window.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> debuggerCommand() {
        return createLiteral("debugger").executes(context -> {
            if (DebuggerWindow.open()) {
                return 1;
            }
            context.getSource()
                    .sendFailure(Component.literal(
                            "[es] no second window is available here — press F3+E for the overlay instead"));
            return 0;
        });
    }

    /**
     * {@code /es spikes [ms|off]}: records frames that took too long, and what this mod was doing during
     * them.
     *
     * <p>It exists because a slow frame was unobservable. Everything {@link StudioProfiler} reports is divided by the
     * frame count, so one 200 ms frame in a window of two hundred moves every number by a millisecond: the hitch a
     * player can see has no reading anywhere. F3 shows that a frame was slow; nothing showed whose it was.
     *
     * <p>What it answers first is "is it us": each line carries the whole frame's wall clock and our share of it side
     * by side. Then whose it is: under it stands what the frame was spent on, and in which code. The whole of it goes
     * into {@code logs/es_spikes.txt}, with the stacks.
     *
     * <p>Off unless asked, and off is not a cheaper path through the same code: the recording hangs off
     * {@code StudioProfiler.onFrame}, which returns on its {@code enabled} flag before reaching any of it. With no
     * threshold set, it changes nothing about a frame.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> spikesCommand() {
        return createLiteral("spikes")
                .executes(context -> report(context.getSource()))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("off").executes(context -> {
                    StudioProfiler.watchSpikes(0, null);
                    context.getSource().sendSystemMessage(Component.literal("[es] frame spikes: off"));
                    return 1;
                }))
                .then(RequiredArgumentBuilder.<CommandSourceStack, Double>argument(
                                "ms", DoubleArgumentType.doubleArg(1))
                        .executes(context -> {
                            double ms = DoubleArgumentType.getDouble(context, "ms");
                            StudioProfiler.watchSpikes(
                                    ms,
                                    Minecraft.getInstance()
                                            .gameDirectory
                                            .toPath()
                                            .resolve(SPIKES_LOG));
                            context.getSource()
                                    .sendSystemMessage(
                                            Component.literal("[es] frame spikes: watching for frames over " + ms
                                                    + " ms. Play until it stutters, then run "
                                                    + "/es spikes to read them back."));
                            return 1;
                        }));
    }

    private static final String SPIKES_LOG = "logs/es_spikes.txt";
    /** What each slow frame was mostly spent on. */
    private static final int CAUSES = 3;

    private static int report(CommandSourceStack source) {
        var spikes = StudioProfiler.spikes();
        if (!StudioProfiler.watchingSpikes() && spikes.isEmpty()) {
            source.sendSystemMessage(
                    Component.literal("[es] frame spikes: off. /es spikes <ms> to start — 50 is a good "
                            + "first threshold on a 60 fps target."));
            return 0;
        }
        if (spikes.isEmpty()) {
            source.sendSystemMessage(Component.literal("[es] frame spikes: watching, nothing over the threshold yet."));
            return 1;
        }
        source.sendSystemMessage(Component.literal("[es] " + spikes.size() + " slow frame(s), worst first:"));
        for (var spike : spikes) {
            source.sendSystemMessage(Component.literal("  " + spike));
            for (var cause : spike.causes().stream().limit(CAUSES).toList()) {
                source.sendSystemMessage(Component.literal("      " + cause).withStyle(ChatFormatting.GRAY));
            }
        }
        source.sendSystemMessage(Component.literal("[es] in full, with where in the code: " + SPIKES_LOG));
        return spikes.size();
    }

    private static final Component TAG = Component.literal("[es] ").withStyle(ChatFormatting.GRAY);
    private static final Component POINT = Component.literal("   • ").withStyle(ChatFormatting.GRAY);

    /** A line of {@link ChatMarkup} after the mod's tag. */
    public static void say(CommandSourceStack source, String markup) {
        source.sendSystemMessage(Component.empty().append(TAG).append(ChatMarkup.line(markup)));
    }

    /** A point under the line said before it. */
    public static void point(CommandSourceStack source, String markup) {
        source.sendSystemMessage(Component.empty().append(POINT).append(ChatMarkup.line(markup)));
    }
}
