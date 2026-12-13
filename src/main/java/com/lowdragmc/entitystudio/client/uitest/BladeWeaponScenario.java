package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.BladeWeaponProbe.BENDING;
import static com.lowdragmc.entitystudio.test.BladeWeaponProbe.DEGREE;
import static com.lowdragmc.entitystudio.test.BladeWeaponProbe.GAP;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.example.BladeWeaponExample;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.BladeWeaponProbe;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * A weapon from a real Blender export, end to end (doc 76 §10.6): the blade's import with a Follow Pose, attached to the
 * built-in player's root; R plays the take, made on one armature with the body, as a montage on the body. Every frame
 * of it the blade's grip is the body's, and its bones bend as the take bends them, though nothing but the body plays
 * anything.
 *
 * <p>Leaves the weapon in the library, as the examples' scenarios do: {@code es_mp_blade_weapon} wears it, seeded from
 * this shard.
 */
@LDLRegisterClient(
        name = "es_blade_weapon",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BladeWeaponScenario implements UIScenario {

    private static final String BUILT = "es.bw_built";
    private static final String SEEN = "es.bw_seen";

    /** How far before the montage's position the frame's pose may have been sampled, seconds. */
    private static final float WINDOW = 0.05f;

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
        s.settleMs(1500).step("build the weapon from the export", ctx -> {
            BladeWeaponExample.Built built = BladeWeaponExample.install(BladeWeaponProbe.NAME);
            ctx.put(BUILT, built);
            ctx.log("built " + built);
        });
        s.step("open the weapon", ctx -> {
                    var file = PrefabLoader.fileFor(
                            ctx.<BladeWeaponExample.Built>get(BUILT).prefab());
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open the editor asks whether to save it or open this one in a new editor: no, here
        s.timeoutMs(10_000).waitUntil("the weapon is in the editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            return rig(ctx) != null && ctx.query().type(Dialog.class).count() == 0;
        });
        s.step(
                "select the blade's rig, attached to the body",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(rig(ctx)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its Attach To row: the built-in player's root",
                        ctx -> one(ctx, "es_own_attach_summary") instanceof Label summary
                                && summary.getText()
                                        .getString()
                                        .startsWith(PlayerPrefab.ID_STRING + "@" + ESMount.BODY + " · "));
        EsUiTest.clickPoint(s, "Edit…", EsUiTest.at("#es_own_attach_edit"));
        s.timeoutMs(5_000).waitUntil("the dialog", ctx -> dialogSlot(ctx) != null);
        EsUiTest.clickPoint(s, "open the object picker", ctx -> {
            var bounds = ElementBounds.of(dialogSlot(ctx));
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        // building the pre-mounted player for its objects once rebuilt the Inspector from its setters, and the
        // Inspector built it again, until the game crashed
        s.timeoutMs(5_000).awaitElement("#es_ref_pick_grip_r");
        EsUiTest.doubleClick(s, "choose the right hand's grip", EsUiTest.at("#es_ref_pick_grip_r"));
        EsUiTest.clickPoint(s, "Cancel", EsUiTest.at("#es_attach_cancel"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ the built-in player's bones were offered, and Cancel left the rig on its root",
                        ctx -> !ctx.exists("#es_attach_dialog")
                                && ESMount.BODY.equals(rig(ctx).attachedMount())
                                && rig(ctx).attachedObjectName().isEmpty());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server("stand level, wear the built-in player and the blade beside it", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            command(
                    sc,
                    "es mount @s " + BladeWeaponExample.MOUNT + " "
                            + sc.<BladeWeaponExample.Built>get(BUILT).prefab() + " additive");
        });
        // The teleport turns the view only. A body left turned by what ran before (vanilla keeps it within 50 degrees
        // of the view) is drawn stepping round after the view for a while, its root turned, and a swing measured from
        // there reads that step.
        s.timeoutMs(5_000)
                .waitUntil(
                        "the view ahead here",
                        ctx -> Math.abs(Mth.wrapDegrees(ctx.mc().player.getYRot())) < 1e-3f);
        s.step("and the body", ctx -> {
            var me = ctx.mc().player;
            me.yBodyRot = 0f;
            me.yBodyRotO = 0f;
        });
        // first: a body nobody draws is not posed, and first person here draws no hands
        s.step("look at it from the front", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        s.timeoutMs(15_000)
                .waitUntil(
                        "both trees here, the blade following the body's blueprint",
                        ctx -> BladeWeaponProbe.following(ctx.mc().player));
        s.check("the weapon draws the blade only: the export's body meshes were left out", ctx -> {
            List<String> meshes = BladeWeaponProbe.meshes(ctx.mc().player);
            ctx.log("meshes " + meshes);
            return meshes.size() == 1 && meshes.get(0).startsWith("test_blade");
        });
        s.settleMs(600).check("at rest: the blade's grip is the body's, and the blade is straight", ctx -> {
            Entity me = ctx.mc().player;
            ctx.put(SEEN, new BladeWeaponProbe.Seen(me));
            return straight(ctx, me);
        });
        s.check(
                "and the body faces ahead, its root as bound: what the swing's turn is measured from",
                ctx -> BladeWeaponProbe.bodyTurn(ctx.mc().player) < DEGREE);
        s.timeoutMs(10_000)
                .waitUntil(
                        "the body's ability system has the blade's ability",
                        ctx -> BladeWeaponProbe.granted(ctx.mc().player));

        s.step("press R", ctx -> HeldKeys.raw(BladeWeaponExample.SLASH_KEY))
                .settleMs(80)
                .step("let go", ctx -> ClientKeys.clearOverrides());
        s.timeoutMs(5_000)
                .waitUntil("the slash plays on the body", ctx -> BladeWeaponProbe.slash(ctx.mc().player) != null);
        s.timeoutMs(5_000).waitUntil("frame by frame, to its end", ctx -> {
            MontageInstance slash = BladeWeaponProbe.slash(ctx.mc().player);
            if (slash == null) {
                return true;
            }
            if (slash.weight() >= 0.999f) {
                record(ctx, slash.position());
            }
            return false;
        });
        s.check("⭐ the blade's grip on the body's at every frame", ctx -> {
            BladeWeaponProbe.Seen seen = ctx.get(SEEN);
            ctx.log(seen.toString());
            return seen.frames >= 10 && seen.maxGap < GAP;
        });
        s.check(
                "⭐ the arm swung: the grip went a long way from where it rested on the body",
                ctx -> ctx.<BladeWeaponProbe.Seen>get(SEEN).maxTravel > BladeWeaponProbe.SWING);
        s.check(
                "⭐ the blade's bones bent as the take bends them, frame by frame",
                ctx -> ctx.<BladeWeaponProbe.Seen>get(SEEN).maxError < 1.5f * DEGREE);
        s.check("and they bent a long way", ctx -> ctx.<BladeWeaponProbe.Seen>get(SEEN).maxBend > 20f * DEGREE);
        s.check(
                "⭐ the body swung facing the way it faced: the take's root is the body's, though Blender exported an "
                        + "armature object over it",
                ctx -> ctx.<BladeWeaponProbe.Seen>get(SEEN).maxTurn < BladeWeaponProbe.TURN);
        s.settleMs(500)
                .check(
                        "over: the blade straight again, the grip still the body's",
                        ctx -> straight(ctx, ctx.mc().player));

        s.teardown("let go of every key", ctx -> ClientKeys.clearOverrides());
        s.teardownServer("take the blade and the body off", sc -> {
            command(sc, "es unmount @s " + BladeWeaponExample.MOUNT);
            command(sc, "es unmount @s " + ESMount.BODY);
        });
    }

    /** One frame: {@link BladeWeaponProbe.Seen#record}, and each blade bone against the take. */
    private static void record(TestContext ctx, float position) {
        Entity me = ctx.mc().player;
        BladeWeaponProbe.Seen seen = ctx.get(SEEN);
        seen.record(me);
        Clip clip = AssetLookup.findByRef(
                ClipResource.INSTANCE, ctx.<BladeWeaponExample.Built>get(BUILT).clip());
        for (String bone : BENDING) {
            Quaternionf now = BladeWeaponProbe.local(me, bone);
            float error = Float.MAX_VALUE;
            for (float t = position - WINDOW; t <= position + 0.0051f; t += 0.005f) {
                error = Math.min(error, BladeWeaponProbe.angle(now, sample(clip, bone, Math.max(0f, t))));
            }
            seen.maxError = Math.max(seen.maxError, error);
        }
    }

    private static Quaternionf sample(@Nullable Clip clip, String bone, float t) {
        if (clip != null) {
            for (int i = 0; i < clip.trackCount(); i++) {
                Track track = clip.track(i);
                if (track.jointName().equals(bone) && track.path() == TrackPath.ROTATION) {
                    float[] q = new float[4];
                    track.sample(t, -1, q);
                    return new Quaternionf(q[0], q[1], q[2], q[3]);
                }
            }
        }
        throw new IllegalStateException("the take has no rotation for " + bone);
    }

    private static boolean straight(TestContext ctx, Entity wearer) {
        float gap = BladeWeaponProbe.gripGap(wearer);
        float bend = Math.max(BladeWeaponProbe.bend(wearer, BENDING[0]), BladeWeaponProbe.bend(wearer, BENDING[1]));
        ctx.log(String.format(Locale.ROOT, "gap %.6f, bend %.3f°", gap, Math.toDegrees(bend)));
        return gap < GAP && bend < DEGREE;
    }

    /** The object the import made, attached to the body's root; null until the weapon is the open document. */
    @Nullable
    private static ESObject rig(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        if (root == null || !BladeWeaponProbe.NAME.equals(root.name())) {
            return null;
        }
        for (ESObject child : root.childObjects()) {
            if (ESMount.BODY.equals(child.attachedMount())) {
                return child;
            }
        }
        return null;
    }

    @Nullable
    private static UIElement one(TestContext ctx, String id) {
        var found = ctx.query().select("#" + id).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }

    /** The Attach To dialog's object slot: the Inspector has reference rows of its own with the same id. */
    @Nullable
    private static UIElement dialogSlot(TestContext ctx) {
        UIElement dialog = one(ctx, "es_attach_dialog");
        if (dialog == null) {
            return null;
        }
        for (var found : ctx.query().select("#es_ref_slot").list()) {
            for (UIElement at = found.element(); at != null; at = at.getParent()) {
                if (at == dialog) {
                    return found.element();
                }
            }
        }
        return null;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
