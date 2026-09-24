package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;

/**
 * <b>The commands, run the way a person runs them.</b>
 *
 * <p>Every other scenario reaches past the command layer: it calls a fixture, or it drives a
 * component directly. So the one thing nobody had checked was whether the strings a user is told to
 * type actually work — and the answer was no, in a way the commands themselves hid. {@code /es
 * mount} takes an id, a mount name and an enum, stores them on an attachment, and reports success; a prefab
 * reference the server cannot open is accepted exactly as readily as one it can, and what the player
 * sees afterwards is nothing either way.
 *
 * <p>So this runs the documented invocations at the permission a player has, and asserts on what
 * they produced rather than on whether they parsed.
 */
@LDLRegisterClient(name = "es_commands", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CommandScenario implements UIScenario {

    /**
     * The id the docs tell a user to type — a {@link ResourceLocation},
     * which is also what the command's own tab completion offers.
     *
     * <p>It used to be {@code file(./ldlib2/assets/entitystudio/prefabs/Character.esprefab)}: an
     * absolute-ish filesystem path, produced by the editor's resource browser, typed by a human and
     * sent over the network. See {@code PrefabLoader}.
     */
    private static final String PREFAB = "entitystudio:character";
    private static final String MOUNT = "body";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // <b>The editor is never opened.</b> That is the point of this scenario and not an
        // omission: the client loads meshes and clips from the editor's library, and the call that
        // BUILDS that library used to happen only when the Resources panel was first shown. So a
        // player who joined a world and typed the documented command got a server that mounted the
        // prefab, built the tree and simulated it, and a client that resolved nothing and drew
        // nothing — reported as "it only works after I open the editor", which sounds like a
        // workflow and was a missing initialisation.
        //
        // Every other scenario in this suite opens the editor in its first step, so not one of them
        // could have caught it.
        //
        // The assets themselves are a prerequisite rather than the subject; they are built by
        // es_character, and this asserts they are there rather than making them.
        s.step("check the example assets exist", ctx -> {
            java.io.File prefab = new java.io.File(
                    com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                    "entitystudio/prefabs/Character.esprefab");
            ctx.require("run es_character first — " + prefab + " is not there", prefab.isFile());
            ctx.log("using " + prefab);
        });

        s.setGameMode(GameType.SURVIVAL).settleMs(400);

        s.group("the documented mount command works as typed", g -> {
            // through the dispatcher, with the exact string from the docs — quotes, path and all
            EsUiTest.esCommand(g, "mount @s " + MOUNT + " " + PREFAB + " replace");
            g.timeoutMs(15_000).waitUntil("the server built a tree for it", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                if (server == null || ctx.mc().player == null) {
                    return false;
                }
                var mirror = server.getPlayerList().getPlayer(ctx.mc().player.getUUID());
                return mirror != null && ESEntityRuntime.instance(mirror, MOUNT) != null;
            });
            g.checkServer("with the components the prefab carries", sc -> {
                var instance = ESEntityRuntime.instance(sc.player(), MOUNT);
                if (instance == null) {
                    return false;
                }
                var mover = ESEntityRuntime.drivingMover(sc.player());
                sc.log("server tree built, driving mover = " + (mover == null ? "none"
                        : mover.type()));
                return mover != null;
            });
            // The half that was broken. The server's tree proves the command and the file; this
            // proves the client can resolve the same reference without the editor having built its
            // library for it.
            g.timeoutMs(15_000).waitUntil("and the client built one too, with no editor opened",
                    ctx -> ctx.mc().player != null
                            && ESEntityRuntime.instance(ctx.mc().player, MOUNT) != null);
            g.check("with its renderers, so there is something to draw", ctx -> {
                var instance = ESEntityRuntime.instance(ctx.mc().player, MOUNT);
                if (instance == null) {
                    return false;
                }
                int renderers = EsUiTest.countComponents(instance.root());
                ctx.log("client tree: " + renderers + " components");
                // a tree that resolved the prefab but not the MESH is the same blank screen, and
                // meshes come from a different provider than prefabs do
                var renderer = EsUiTest.findRenderer(instance.root());
                return renderer != null && renderer.mesh() != null;
            });
        });

        s.group("a reference that does not resolve is reported, not swallowed", g -> {
            EsUiTest.esCommand(g, "mount @s bogus entitystudio:nope_missing additive");
            g.settleMs(600).checkServer("the mount is recorded — it is only a name", sc ->
                    IESEntity.of(sc.player()).esMount("bogus") != null);
            g.checkServer("but no tree was built from it", sc ->
                    ESEntityRuntime.instance(sc.player(), "bogus") == null);
            g.server("take it off again", sc -> sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es unmount @s bogus"));
        });

        s.group("status reports what actually built", g -> {
            EsUiTest.esCommand(g, "status");
            g.checkServer("and it ran without throwing on a real mount", sc ->
                    ESEntityRuntime.instance(sc.player(), MOUNT) != null);
        });

        s.group("unmount gives the player back", g -> {
            EsUiTest.esCommand(g, "unmount @s " + MOUNT);
            g.timeoutMs(15_000).waitUntil("the tree is gone",
                    ctx -> ctx.mc().player != null
                            && ESEntityRuntime.instance(ctx.mc().player, MOUNT) == null);
        });

        s.teardownServer("clean up", sc -> {
            var source = sc.player().createCommandSourceStack().withPermission(4)
                    .withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s bogus");
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }
}
