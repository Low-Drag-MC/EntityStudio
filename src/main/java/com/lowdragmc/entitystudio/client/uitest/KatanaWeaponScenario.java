package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.gui.editor.example.KatanaWeaponExample;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.entitystudio.test.KatanaWeaponProbe;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import net.minecraft.client.CameraType;

/**
 * The katana end to end (doc 76 §10.25): built from the two exports, worn beside the built-in player. Sheathed, R does
 * nothing; G draws, and at the draw's notify the blade is in the hand and the armed stance on; R slashes; G puts it
 * away, the blade back in the sheath and the stance off. At each rest the blade is where it is attached.
 *
 * <p>Leaves the katana in the library, as the examples' scenarios do.
 */
@LDLRegisterClient(
        name = "es_katana_weapon",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class KatanaWeaponScenario implements UIScenario {

    private static final String BUILT = "es.kw_built";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "runtime", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the katana from the exports", ctx -> {
            KatanaWeaponExample.Built built = KatanaWeaponExample.install(KatanaWeaponProbe.NAME);
            ctx.put(BUILT, built);
            ctx.log("built " + built);
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server("stand level, wear the built-in player and the katana beside it", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            command(
                    sc,
                    "es mount @s " + KatanaWeaponExample.MOUNT + " "
                            + sc.<KatanaWeaponExample.Built>get(BUILT).prefab() + " additive");
        });
        s.step("look at it from the front", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        s.timeoutMs(15_000)
                .waitUntil(
                        "the body's ability system has the katana's three abilities",
                        ctx -> KatanaWeaponProbe.granted(ctx.mc().player));
        s.settleMs(800).check("sheathed: the blade in the sheath, the stance off", ctx -> sheathed(ctx));
        s.screenshot("katana_sheathed");

        press(s, "R, sheathed", KatanaWeaponExample.ATTACK_KEY);
        s.settleMs(500)
                .check(
                        "⭐ nothing: the slash starts only with the blade out",
                        ctx -> KatanaWeaponProbe.playing(ctx.mc().player) == null);

        press(s, "G", KatanaWeaponExample.DRAW_KEY);
        s.timeoutMs(5_000).waitUntil("the draw plays", ctx -> KatanaWeaponProbe.playing(ctx.mc().player, "Draw"));
        s.settleMs(400).screenshot("katana_drawing");
        s.timeoutMs(5_000)
                .waitUntil("⭐ at its notify the blade is in the hand", ctx -> KatanaWeaponProbe.drawn(ctx.mc().player));
        s.timeoutMs(5_000).waitUntil("the draw ends", ctx -> KatanaWeaponProbe.playing(ctx.mc().player) == null);
        s.settleMs(500).check("⭐ drawn: the blade on the hand, the stance on", ctx -> drawn(ctx));
        s.timeoutMs(5_000)
                .waitUntilServer(
                        "⭐ the server's too, not only the client's prediction",
                        sc -> KatanaWeaponProbe.drawn(sc.player()) && KatanaWeaponProbe.stance(sc.player()));
        s.screenshot("katana_drawn");

        press(s, "R, drawn", KatanaWeaponExample.ATTACK_KEY);
        s.timeoutMs(5_000).waitUntil("⭐ the slash plays", ctx -> KatanaWeaponProbe.playing(ctx.mc().player, "Attack"));
        s.settleMs(300).screenshot("katana_slash");
        s.timeoutMs(5_000).waitUntil("the slash ends", ctx -> KatanaWeaponProbe.playing(ctx.mc().player) == null);
        s.settleMs(300).check("still drawn", ctx -> drawn(ctx));

        press(s, "G again", KatanaWeaponExample.DRAW_KEY);
        s.timeoutMs(5_000).waitUntil("the sheathe plays", ctx -> KatanaWeaponProbe.playing(ctx.mc().player, "Sheathe"));
        s.settleMs(400).screenshot("katana_sheathing");
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ at its notify the blade is back in the sheath",
                        ctx -> !KatanaWeaponProbe.drawn(ctx.mc().player));
        s.timeoutMs(5_000).waitUntil("the sheathe ends", ctx -> KatanaWeaponProbe.playing(ctx.mc().player) == null);
        s.settleMs(500).check("⭐ sheathed again: the blade in the sheath, the stance off", ctx -> sheathed(ctx));
        s.timeoutMs(5_000)
                .waitUntilServer(
                        "⭐ the server's too",
                        sc -> !KatanaWeaponProbe.drawn(sc.player()) && !KatanaWeaponProbe.stance(sc.player()));
        s.screenshot("katana_sheathed_again");

        s.teardown("let go of every key", ctx -> ClientKeys.clearOverrides());
        s.teardownServer("take the katana and the body off", sc -> {
            command(sc, "es unmount @s " + KatanaWeaponExample.MOUNT);
            command(sc, "es unmount @s " + ESMount.BODY);
        });
    }

    private static void press(ScenarioBuilder s, String what, String key) {
        s.step("press " + what, ctx -> HeldKeys.raw(key))
                .settleMs(80)
                .step("let go", ctx -> ClientKeys.clearOverrides());
    }

    private static boolean sheathed(TestContext ctx) {
        var me = ctx.mc().player;
        float gap = KatanaWeaponProbe.gap(me);
        ctx.log(String.format(Locale.ROOT, "sheathed? gap %.6f, stance %s", gap, KatanaWeaponProbe.stance(me)));
        return !KatanaWeaponProbe.drawn(me) && !KatanaWeaponProbe.stance(me) && gap < KatanaWeaponProbe.GAP;
    }

    private static boolean drawn(TestContext ctx) {
        var me = ctx.mc().player;
        float gap = KatanaWeaponProbe.gap(me);
        ctx.log(String.format(Locale.ROOT, "drawn? gap %.6f, stance %s", gap, KatanaWeaponProbe.stance(me)));
        return KatanaWeaponProbe.drawn(me) && KatanaWeaponProbe.stance(me) && gap < KatanaWeaponProbe.GAP;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
