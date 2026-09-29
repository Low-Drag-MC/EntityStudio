package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredGasExample;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.target.TraceTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * <b>Her FX, photographed</b> — the big laser in its montage editor's preview and in the world, from behind her
 * and from the side, at the same points of the montage; then the ultimate, aimed, and its vortex from the side.
 * Pictures and a log line per picture, no assertions: what an author puts next to what they made.
 *
 * <p>⚠️ <b>It builds nothing.</b> She is worn as the library it is given has her, and the FX are that library's
 * files — so seed it from the one being looked at, e.g. a worktree's:
 * {@code -PldTest=es_ares_fx_shots -PldTestJobs=1 -PldTestHeadless -PldMpSeedFrom=<that run dir>/ldlib2}.
 */
@LDLRegisterClient(name = "es_ares_fx_shots", group = "entitystudio_tools", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AresFxShotsScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String LASER = "BigLaser";
    private static final String ULTIMATE = "Ultimate";
    /** Into the big laser's montage: its beam's window is 49/30 to 123/30. */
    private static final float[] LASER_AT = {1.75f, 2.3f, 3.0f, 3.8f};
    /** Into the ultimate's: the vortex is up from 2.40, the blast is at 8.40. */
    private static final float[] ULTIMATE_AT = {2.6f, 4.5f, 7.0f, 8.3f, 8.6f};
    /** The time the report's session set, dusk. */
    private static final long DAY_TIME = 13000L;

    private static final KeySpec ATTACK = KeySpec.raw(AresWitherQueenInput.ATTACK_KEY);
    private static final KeySpec SKILL = KeySpec.raw(AresWitherQueenInput.SKILL_KEY);
    private static final KeySpec CROUCH = KeySpec.raw(AresWitherQueenInput.CROUCH_MODIFIER_KEY);
    private static final KeySpec SNEAK = KeySpec.vanilla("key.sneak");
    private static final KeySpec CONFIRM = KeySpec.raw(WitheredGasExample.CONFIRM_KEY);
    private static final int HOLD_MS = (int) (AresWitherQueenInput.HOLD_SECONDS * 1000f) + 250;

    private static final String PRESSED_AT = "es.ares_fx.pressed_at";
    private static final String PRESSED_FRAMES = "es.ares_fx.pressed_frames";
    private static final String CAMERA = "es.ares_fx.camera";
    private static final String CIRCLE = "es.ares_fx.circle";
    private static final String GUI_HIDDEN = "es.ares_fx.gui_hidden";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "fx").guiScale(2).scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        // ---- the montage's own preview
        s.settleMs(1500).step("open her big laser's montage", ctx -> {
            var provider = ResourceFolders.folder(MontageResource.INSTANCE, AresWitherQueenExample.FOLDER);
            ctx.require("her montage panel is there", EsUiTest.openResourceType(ctx, MontageResource.INSTANCE, provider));
            var panel = EsUiTest.providerContainer(ctx, MontageResource.INSTANCE, provider);
            ctx.require("and on screen", panel instanceof MontageProviderContainer);
            ((MontageProviderContainer) panel).openForEdit(provider.createSubPath(AresWitherQueenExample.PREFIX + LASER));
        });
        s.timeoutMs(30_000).waitUntil("its editor is up, previewing on her rig", ctx -> {
            var view = EsUiTest.montageView(ctx);
            return view != null && view.preview().skeleton() != null;
        });
        s.settleMs(1000).step("play it from the start", ctx -> {
            var view = EsUiTest.montageView(ctx);
            view.timeline().setPlayhead(0f);
            view.preview().play();
        });
        for (float at : LASER_AT) {
            s.timeoutMs(15_000).waitUntil("the preview reaches " + at, ctx -> previewPosition(ctx) >= at);
            s.step("where the preview is", ctx -> ctx.log(String.format(Locale.ROOT, "preview at %.2f", previewPosition(ctx))));
            s.screenshot("editor_laser_" + label(at));
        }
        s.step("stop it and close it", ctx -> {
            var view = EsUiTest.montageView(ctx);
            view.preview().stop();
            if (view.getViewContainer() != null) {
                view.getViewContainer().removeView(view);
            }
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ---- the world
        EsUiTest.clearSubjects(s);
        s.teardown("the HUD back", ctx -> {
            Boolean hidden = ctx.get(GUI_HIDDEN);
            ctx.mc().options.hideGui = hidden != null && hidden;
        });
        s.teardown("give the keyboard back", ctx -> {
            if (ctx.mc().player != null) {
                HeldKeys.release(ctx.mc().player);
            }
        });
        s.teardownServer("take her off", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s " + MOUNT));
        s.teardownServer("take the cameras away", sc -> {
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity.getTags().contains(CAMERA)) {
                    entity.discard();
                }
            }
        });
        s.setGameMode(GameType.SURVIVAL)
                .server("dusk, out on open ground, facing +Z", sc -> {
                    sc.level().setDayTime(DAY_TIME);
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() + 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear her, as the library has her", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s " + MOUNT + " entitystudio:" + AresWitherQueenExample.PREFAB + " replace"));
        s.step("behind the shoulder, no HUD", ctx -> {
            ctx.put(GUI_HIDDEN, ctx.mc().options.hideGui);
            ctx.mc().options.hideGui = true;
            ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
        });
        s.timeoutMs(30_000).waitUntil("she is worn, her blueprint running", ctx -> {
            var blueprint = blueprint(ctx);
            return blueprint != null && blueprint.instance() != null && EsUiTest.playerMover(ctx) != null
                    && AbilitySystems.of(ctx.mc().player) != null;
        });
        s.settleMs(3000).step("stand", ctx -> ctx.log("worn; " + ctx.mc().player.position()));

        // the big laser as she plays it, the camera behind her
        castLaser(s);
        shots(s, LASER, LASER_AT, "world_laser_behind_");
        atRest(s);

        // and again, looked at from her right: the beam's whole length across the picture
        castLaser(s);
        s.timeoutMs(10_000).waitUntil("it has begun", ctx -> position(ctx, LASER) > 0.5f);
        sideCamera(s, "a camera off her right, level with the beam's middle", 7.5, 12.0, 3.0, 1.0);
        shots(s, LASER, LASER_AT, "world_laser_side_");
        s.step("back to her own camera", ctx -> ESCameraDriver.viewThrough(null));
        atRest(s);

        // ---- the ultimate: aimed, carried over the circle, the vortex under her
        s.step("look down a little, where the circle is to go", ctx -> look(ctx, 20f));
        pressFor(s, "hold G", SKILL, HOLD_MS);
        s.timeoutMs(10_000).waitUntil("its circle is up, green", ctx -> {
            WorldReticleComponent reticle = reticle(ctx);
            return reticle != null && reticle.isTargetValid();
        });
        s.step("note where it stands", ctx -> ctx.put(CIRCLE, reticle(ctx).location()));
        s.screenshot("world_ultimate_circle");
        pressFor(s, "left click puts it down", CONFIRM, 150);
        s.step("look ahead again", ctx -> look(ctx, 0f));
        s.timeoutMs(10_000).waitUntil("it has begun", ctx -> position(ctx, ULTIMATE) > 0.5f);
        s.server("a camera off to the side of the circle", sc -> placeCamera(sc, sc.<Vec3>get(CIRCLE), 13.0, 5.0, 3.0));
        lookThroughCamera(s);
        shots(s, ULTIMATE, ULTIMATE_AT, "world_ultimate_side_");
        s.step("back to her own camera", ctx -> ESCameraDriver.viewThrough(null));
        atRest(s);
    }

    // ---- casting

    private static void castLaser(ScenarioBuilder s) {
        s.step("hold shift", ctx -> {
            ClientKeys.hold(CROUCH, 1f);
            ClientKeys.hold(SNEAK, 1f);
        });
        pressFor(s, "hold the attack", ATTACK, HOLD_MS);
        s.step("let go of shift", ctx -> {
            ClientKeys.hold(CROUCH, 0f);
            ClientKeys.hold(SNEAK, 0f);
        });
    }

    /** Pressed, held until {@code ms} have passed and at least two frames have, released. */
    private static void pressFor(ScenarioBuilder s, String label, KeySpec key, int ms) {
        s.step(label, ctx -> {
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED_AT, System.nanoTime());
            ctx.put(PRESSED_FRAMES, 0);
        });
        s.timeoutMs(ms + 10_000).waitUntil(label + " :held", ctx -> {
            int frames = ctx.<Integer>get(PRESSED_FRAMES) + 1;
            ctx.put(PRESSED_FRAMES, frames);
            return frames >= 2 && (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L >= ms;
        });
        s.step(label + " :let go", ctx -> ClientKeys.hold(key, 0f));
    }

    /** A picture each time {@code move} passes one of {@code at}, with where it really was when taken. */
    private static void shots(ScenarioBuilder s, String move, float[] at, String prefix) {
        for (float t : at) {
            s.timeoutMs(15_000).waitUntil(move + " reaches " + t, ctx -> position(ctx, move) >= t);
            s.step("where " + move + " is", ctx -> ctx.log(String.format(Locale.ROOT, "%s at %.2f",
                    move, position(ctx, move))));
            s.screenshot(prefix + label(t));
        }
    }

    private static void atRest(ScenarioBuilder s) {
        s.timeoutMs(20_000).waitUntil("and she is at rest", ctx -> {
            var blueprint = blueprint(ctx);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.settleMs(1000).step("rested", ctx -> {
        });
    }

    // ---- the cameras

    /**
     * A camera off her right: {@code ahead} blocks along where she faces and {@code right} to the side, {@code up}
     * above her feet, looking at the point {@code ahead} blocks in front of her at {@code lookUp}.
     */
    private static void sideCamera(ScenarioBuilder s, String label, double ahead, double right, double up, double lookUp) {
        s.server(label, sc -> {
            var player = sc.player();
            MovementComponent mover = ESEntityRuntime.drivingMover(player);
            double yaw = Math.toRadians(mover == null ? player.yBodyRot : mover.yaw());
            Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            Vec3 toRight = new Vec3(-forward.z, 0, forward.x);
            Vec3 middle = player.position().add(forward.scale(ahead));
            placeCamera(sc, middle.add(0, lookUp, 0), middle.add(toRight.scale(right)).add(0, up, 0));
        });
        lookThroughCamera(s);
    }

    /** A camera {@code away} blocks off {@code target}, across her line to it, {@code up} above it. */
    private static void placeCamera(ServerContext sc, Vec3 target, double away, double up, double lookUp) {
        var player = sc.player();
        Vec3 along = new Vec3(target.x - player.getX(), 0, target.z - player.getZ());
        along = along.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : along.normalize();
        Vec3 across = new Vec3(-along.z, 0, along.x);
        placeCamera(sc, target.add(0, lookUp, 0), target.add(across.scale(away)).add(0, up, 0));
    }

    /** An invisible stand at {@code eye}, looking at {@code look}; tagged, so the teardown finds it. */
    private static void placeCamera(ServerContext sc, Vec3 look, Vec3 eye) {
        var stand = EntityType.ARMOR_STAND.create(sc.level());
        if (stand == null) {
            throw new IllegalStateException("no armour stand");
        }
        stand.setInvisible(true);
        stand.setNoGravity(true);
        stand.setInvulnerable(true);
        stand.addTag(CAMERA);
        Vec3 d = look.subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        double feet = eye.y - stand.getEyeHeight();
        stand.moveTo(eye.x, feet, eye.z, yaw, pitch);
        stand.setYHeadRot(yaw);
        sc.level().addFreshEntity(stand);
        sc.put(CAMERA, stand.getId());
    }

    /**
     * Through the stand, the camera behind it as it was behind her — her input is already in, and nothing more is
     * pressed while it looks.
     */
    private static void lookThroughCamera(ScenarioBuilder s) {
        s.timeoutMs(10_000).waitUntil("the camera reaches this client", ctx -> camera(ctx) != null);
        s.step("look through it", ctx -> ESCameraDriver.viewThrough(camera(ctx)));
    }

    @Nullable
    private static Entity camera(TestContext ctx) {
        Integer id = ctx.get(CAMERA);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    // ---- reading her

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    /** How far into its montage {@code move} is, or −1 while it is not playing. */
    private static float position(TestContext ctx, String move) {
        var blueprint = blueprint(ctx);
        if (blueprint == null) {
            return -1f;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((AresWitherQueenExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                return instance.position();
            }
        }
        return -1f;
    }

    private static float previewPosition(TestContext ctx) {
        var view = EsUiTest.montageView(ctx);
        var montages = view == null ? null : view.preview().montages();
        return montages == null || montages.instances().isEmpty() ? -1f : montages.instances().get(0).position();
    }

    @Nullable
    private static WorldReticleComponent reticle(TestContext ctx) {
        var system = ctx.mc().player == null ? null : AbilitySystems.of(ctx.mc().player);
        if (system == null) {
            return null;
        }
        for (var actor : system.spawnedTargetActors()) {
            if (actor instanceof TraceTargetActor trace && trace.reticle() != null && !trace.reticle().isDestroyed()) {
                return trace.reticle();
            }
        }
        return null;
    }

    private static void look(TestContext ctx, float pitch) {
        LocalPlayer player = ctx.mc().player;
        player.setXRot(pitch);
        player.xRotO = pitch;
    }

    private static String label(float at) {
        return String.format(Locale.ROOT, "%.2f", at).replace('.', '_');
    }
}
