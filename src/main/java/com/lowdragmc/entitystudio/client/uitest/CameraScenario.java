package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.runtime.ESViewMetrics;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.lowdragmc.entitystudio.runtime.camera.ViewBlendFunction;
import com.lowdragmc.entitystudio.runtime.camera.ViewTransition;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.lang.reflect.Method;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * <b>A prefab deciding how the camera behaves.</b>
 *
 * <p>The camera layer is entirely client-side and entirely a <i>reader</i> — no request, no wire, no
 * server. So nothing but a real client in a real world can say whether it works, and what it has to
 * say is narrow: did the two vanilla events we hook actually change what got drawn.
 *
 * <p>⚠️ <b>Roll is the load-bearing assertion.</b> Minecraft never rolls its own camera — it builds
 * the {@code ComputeCameraAngles} event with a hard-coded zero — so a non-zero {@code getRoll()} can
 * only have come from us. Distance is checked by comparison rather than by value, because the arm's
 * collision sweep ({@code ESCameraDriver.sweep}, vanilla's {@code Camera.getMaxZoom} done our way)
 * shortens it against geometry and the absolute number is a property of wherever the player happens
 * to be standing.
 */
@LDLRegisterClient(
        name = "es_camera",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CameraScenario implements UIScenario {

    private static final String MOUNT = "camera";
    private static final String NEAR_PREFAB = "es.camera_near_prefab";
    private static final String FAR_PREFAB = "es.camera_far_prefab";
    private static final String LAG_PREFAB = "es.camera_lag_prefab";
    private static final String SHOULDER_PREFAB = "es.camera_shoulder_prefab";
    private static final String CENTRED_PREFAB = "es.camera_centred_prefab";
    private static final String NARROW_PREFAB = "es.camera_narrow_prefab";
    private static final String WIDE_PREFAB = "es.camera_wide_prefab";
    private static final String PIVOT_PREFAB = "es.camera_pivot_prefab";
    private static final String ZERO_PREFAB = "es.camera_zero_prefab";
    private static final String TRAIL_PREFAB = "es.camera_trail_prefab";
    private static final String EDITOR_PREFAB = "es.camera_editor_prefab";
    private static final String BARE_PREFAB = "es.camera_bare_prefab";
    private static final String BARE_EDITOR_PREFAB = "es.camera_bare_editor_prefab";
    private static final String VANILLA_OFFSET = "es.camera_vanilla_offset";
    private static final String VANILLA_LOOK = "es.camera_vanilla_look";
    private static final String BASE_MULTIPLE = "es.camera_base_multiple";
    private static final String CENTRED_POS = "es.camera_centred_pos";
    private static final String CUTSCENE_ENTITY = "es.camera_cutscene_entity";
    private static final String NEAR_DISTANCE = "es.camera_near_distance";
    private static final String FAR_DISTANCE = "es.camera_far_distance";
    private static final String WIDE_MULTIPLE = "es.camera_wide_multiple";
    private static final String PIVOT_NORTH = "es.camera_pivot_north";
    private static final String PIVOT_EAST = "es.camera_pivot_east";
    private static final String STEER_PREFAB = "es.camera_steer_prefab";
    private static final String BOAT = "es.camera_boat";
    private static final String BLEND_FROM = "es.camera_blend_from";
    private static final String BLEND_TO = "es.camera_blend_to";
    private static final String BLEND_AT = "es.camera_blend_at";

    private static final String HAND_OVER_PREFAB = "es.camera_hand_over_prefab";
    private static final String WALL_PREFAB = "es.camera_wall_prefab";
    private static final String WALL = "es.camera_wall";
    private static final String LAST_DISTANCE = "es.camera_last_distance";

    /** How far behind the player's middle the wall's face is, and half how thick it is. */
    private static final double WALL_BEHIND = 2;

    private static final float WALL_THICK = 0.5f;

    /** The boat's camera: twice vanilla's arm, so the two ends of the blend are well apart. */
    private static final float STEER_ARM = 8f;

    /** A second at an even pace: half way is half a second in, whatever the frame rate. */
    private static final ViewTransition SECOND = new ViewTransition(1f, ViewBlendFunction.LINEAR, 2f, false);

    /** Tilted enough to be unmistakable, and not so far that a screenshot looks broken. */
    private static final float ROLL = 25f;

    /** Far enough right that the collision trace's jitter cannot account for it. */
    private static final float SHOULDER = 2f;

    /**
     * Two authored angles, compared against each other rather than against the player's own slider.
     *
     * <p>Far enough apart that the ratio between them — {@code tan(45°)/tan(15°) = 3.73} — cannot be
     * confused with anything, and both well inside the range the projection stays sane in.
     */
    private static final float NARROW_FOV = 30f;

    private static final float WIDE_FOV = 90f;

    /** The first-person camera's field of view for the hands: neither Minecraft's 70 nor either of the two above. */
    private static final float HANDS_FOV = 50f;

    private static final String BEHIND_CAMERA = "es.camera_behind";
    private static final String INSIDE_CAMERA = "es.camera_inside";
    private static final String NARROW_MULTIPLE = "es.camera_narrow_multiple";

    /** How far sideways the camera's own object is pushed, in blocks. */
    private static final float PIVOT = 3f;

    /**
     * How far the head is turned while the body is left alone.
     *
     * <p>⚠️ Well under the angle at which vanilla starts hauling the body round after it — the point
     * is to have the two <i>disagree</i> for a moment, and 90 would close the gap itself.
     */
    private static final float HEAD_TURN = 60f;

    /** How far the lagging camera's pivot is shoved. ⚠️ Under the 16 that counts as a teleport. */
    private static final float TRAIL = 5f;

    /** Where the player looks while the editor's picture is compared with the game's: off every axis. */
    private static final float EDITOR_YAW = 30f;

    private static final float EDITOR_PITCH = -12f;

    /**
     * How the lens's own object is turned relative to the end of its arm: tipped down and a little
     * to one side — the over-the-shoulder shot that looks down at the body, which a lens that could
     * only follow the arm had no way to take.
     */
    private static final Quaternionfc LENS_TURN =
            new Quaternionf().rotationYXZ((float) Math.toRadians(7f), (float) Math.toRadians(-10f), 0f);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("author two camera prefabs, near and far", ctx -> {
                    ctx.put(NEAR_PREFAB, EsFixtures.createCameraPrefab("CamNear", r -> {
                        r.arm().targetArmLength = 2f;
                        r.camera().roll = ROLL;
                    }));
                    ctx.put(FAR_PREFAB, EsFixtures.createCameraPrefab("CamFar", r -> r.arm().targetArmLength = 8f));
                    // speed 1: covers 1 - e^-t of the gap in t seconds, so ~26% in 300 ms and ~95% in 3 s
                    ctx.put(LAG_PREFAB, EsFixtures.createCameraPrefab("CamLag", r -> {
                        r.arm().targetArmLength = 4f;
                        r.arm().rotationLagSpeed = 1f;
                    }));
                    ctx.put(SHOULDER_PREFAB, EsFixtures.createCameraPrefab("CamShoulder", r -> {
                        r.arm().targetArmLength = 4f;
                        r.arm().socketOffset.set(SHOULDER, 0f, 0f);
                    }));
                    // ⚠️ identical to SHOULDER_PREFAB except for the offset — a control group
                    // that also changed the arm length would leave the measurement below with
                    // two variables in it, and its front-to-back half would mean nothing.
                    ctx.put(
                            CENTRED_PREFAB,
                            EsFixtures.createCameraPrefab("CamCentred", r -> r.arm().targetArmLength = 4f));
                    ctx.put(NARROW_PREFAB, EsFixtures.createCameraPrefab("CamNarrow", r -> {
                        r.arm().targetArmLength = 4f;
                        r.camera().fov = NARROW_FOV;
                    }));
                    ctx.put(WIDE_PREFAB, EsFixtures.createCameraPrefab("CamWide", r -> {
                        r.arm().targetArmLength = 4f;
                        r.camera().fov = WIDE_FOV;
                    }));
                    // ⚠️ A zero arm, so the camera lands exactly on its pivot and the pair below measures
                    // the transform and nothing else. Its twin pushes the arm's object sideways —
                    // sideways rather than up because a vertical offset survives any rotation mistake, and
                    // the point of that pair is that the offset turns with the body.
                    ctx.put(ZERO_PREFAB, EsFixtures.createCameraPrefab("CamZero", r -> r.arm().targetArmLength = 0f));
                    ctx.put(
                            PIVOT_PREFAB,
                            EsFixtures.createCameraPrefab(
                                    "CamPivot", new Vector3f(PIVOT, 0f, 0f), r -> r.arm().targetArmLength = 0f));
                    ctx.put(TRAIL_PREFAB, EsFixtures.createCameraPrefab("CamTrail", r -> {
                        r.arm().targetArmLength = 0f;
                        r.arm().positionLagSpeed = 1f;
                    }));
                    // ⚠️ Everything the editor's picture is made of, all at once and none of it zero: the
                    // arm's object off on all three axes, an arm, a socket offset on both axes, the lens's
                    // own object moved AND turned relative to the end of the arm, and a roll. A check that
                    // left any of them at its default would pass for a picture that ignored it.
                    ctx.put(
                            EDITOR_PREFAB,
                            EsFixtures.createCameraPrefab("CamEditor", new Vector3f(0.6f, 0.4f, -0.3f), r -> {
                                r.arm().targetArmLength = 3f;
                                r.arm().socketOffset.set(0.7f, 0.35f, 0f);
                                r.lens().transform().localPosition(0.15f, 0.2f, -0.25f);
                                r.lens().transform().localRotation(new Quaternionf(LENS_TURN));
                                r.camera().roll = 8f;
                            }));
                    // ⚠️ No arm at all, and nothing else authored: third person must be vanilla's own, to the
                    // hundredth of a block — a camera added for its FOV must not take the player's F5 away
                    ctx.put(BARE_PREFAB, EsFixtures.createBareCameraPrefab("CamBare", null, c -> {}));
                    // for a boat: the view blends to it over a second as the player takes the oars
                    ctx.put(STEER_PREFAB, EsFixtures.createCameraPrefab("CamSteer", r -> {
                        r.arm().targetArmLength = STEER_ARM;
                        r.camera().steerBlendTime = 1f;
                        r.camera().steerBlendFunction = ViewBlendFunction.LINEAR;
                        // so first person in the boat is the player's own view: a change of camera, not of steering
                        r.camera().perspective = PerspectiveFilter.THIRD_PERSON;
                    }));
                    ctx.put(HAND_OVER_PREFAB, EsFixtures.createCameraPrefab("CamHandOver", r -> {
                        r.arm().targetArmLength = STEER_ARM;
                        r.camera().blendTime = 1f;
                        r.camera().blendFunction = ViewBlendFunction.LINEAR;
                    }));
                    ctx.put(WALL_PREFAB, EsFixtures.writePrefab("CamWall", wall()));
                    // …and one that is moved and rolled, for the editor's copy of vanilla's arm to be held to
                    // the game's own, which is vanilla's code rather than ours
                    ctx.put(
                            BARE_EDITOR_PREFAB,
                            EsFixtures.createBareCameraPrefab(
                                    "CamBareEditor", new Vector3f(0.3f, 0.25f, -0.2f), c -> c.roll = 6f));
                })
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        // Third person, or the arm length has nothing to act on: an arm folds onto its pivot in first
        // person, as Camera.setup only pulls back when it is detached.
        s.step(
                        "stand back so the camera is detached",
                        ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK))
                .settleMs(600);

        s.group("vanilla draws its own camera until a prefab says otherwise", g -> {
            g.check("nothing is rolled", ctx -> Math.abs(roll(ctx)) < 1e-4f);
            // The baseline the FOV group compares against, taken while nothing is mounted at all.
            g.check("and the world has a projection to measure", ctx -> {
                ctx.put(BASE_MULTIPLE, ESViewMetrics.screenMultiple());
                ctx.log("screen multiple with no prefab: " + ctx.<Float>get(BASE_MULTIPLE));
                return ctx.<Float>get(BASE_MULTIPLE) > 0f;
            });
            g.step("remember where vanilla puts its third-person camera", ctx -> {
                ctx.put(VANILLA_OFFSET, offsetFromEyes(ctx));
                ctx.put(
                        VANILLA_LOOK,
                        new Vector3f(ctx.mc().gameRenderer.getMainCamera().getLookVector()));
            });
        });

        // ⭐⭐ No arm authored = the player's F5 as it was. Measured against vanilla's own camera a
        // moment ago, from the same eyes: the pull-back, its length and its collision are vanilla's
        // code, run by Camera.setup, so the two are the same camera or something is in the way of it.
        s.group("a camera with no arm leaves third person to vanilla", g -> {
            mount(g, BARE_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("the camera is where vanilla's own was, looking the same way", ctx -> {
                Vec3 vanilla = ctx.get(VANILLA_OFFSET);
                Vec3 now = offsetFromEyes(ctx);
                Vector3f look =
                        new Vector3f(ctx.mc().gameRenderer.getMainCamera().getLookVector());
                float lookOff = (float) Math.toDegrees(look.angle(ctx.<Vector3f>get(VANILLA_LOOK)));
                ctx.log("vanilla " + vanilla + " (" + vanilla.length() + " back), now " + now + " (" + now.length()
                        + " back), look " + lookOff + " deg off");
                return now.distanceTo(vanilla) < 0.01 && lookOff < 0.5f && vanilla.length() > 1.0;
            });
            unmount(g);
        });

        s.group("a prefab can roll the view", g -> {
            mount(g, NEAR_PREFAB);
            g.settleMs(600).step("record how far back it sits", ctx -> ctx.put(NEAR_DISTANCE, cameraDistance(ctx)));
            // ⚠️ THE assertion. Vanilla passes 0 for roll into the event it then applies, so this
            // number cannot be non-zero unless ESCameraDriver wrote it — no other code in the game
            // rolls a camera.
            g.check("the view is rolled by what the prefab authored", ctx -> {
                ctx.log("roll " + roll(ctx) + " degrees");
                return Math.abs(roll(ctx) - ROLL) < 0.5f;
            });
            g.screenshot("95_camera_rolled");
        });

        s.group("and how far back third person sits", g -> {
            unmount(g);
            mount(g, FAR_PREFAB);
            g.settleMs(600).step("record it again", ctx -> ctx.put(FAR_DISTANCE, cameraDistance(ctx)));
            // Compared, not absolute: the sweep shortens the arm against whatever is behind the
            // player, so the number depends on where they are standing. What cannot depend on that
            // is which of the two is bigger.
            g.check("8 blocks sits further back than 2", ctx -> {
                ctx.log("near " + ctx.<Double>get(NEAR_DISTANCE) + " against far " + ctx.<Double>get(FAR_DISTANCE));
                return ctx.<Double>get(FAR_DISTANCE) > ctx.<Double>get(NEAR_DISTANCE) + 0.5;
            });
            // ⚠️ …and this prefab authored no roll, so the previous group's tilt must be gone.
            // Without it, "the roll came from us" would also pass for a driver that set it once and
            // never let go.
            g.check("and this one authored no roll, so the tilt is gone", ctx -> Math.abs(roll(ctx)) < 1e-4f);
            g.screenshot("96_camera_far");
        });

        // ⚠️ The one thing the unit tests cannot say: that the lag runs on the FRAME the game
        // actually draws, with the delta that frame took. CameraLagTest proves the arithmetic is
        // per-second and frame-rate independent; it cannot prove anything is calling it, or that it
        // is called once rather than twice.
        s.group("a lagging camera trails the body and then catches up", g -> {
            unmount(g);
            mount(g, LAG_PREFAB);
            g.server("point the player north", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            });
            // ⚠️ A WAIT, not a fixed settle. This is the arm catching up to a body that was just
            // teleported, and how long that takes is a number of FRAMES — so 800 ms of wall clock
            // is however many frames the machine had to spare. It passed alone and went red inside
            // a four-way parallel sweep, from 111 degrees out. The wait asks the question the step
            // is actually about and stops when the answer is yes.
            g.timeoutMs(20_000).waitUntil("it is looking where the body is", ctx -> {
                ctx.log("camera at " + cameraYaw(ctx));
                return Math.abs(cameraYaw(ctx)) < 2f;
            });

            // 90 degrees instantly. At speed 1 the camera covers 1 - e^-0.3 = 26% of that in the
            // settle below, so it must be a long way short of arriving.
            g.server("swing the body 90 degrees", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 90f, 0f);
            });
            // ⚠️⚠️ The settle is attached to the STEP that causes the thing, not to the check that
            // measures it — a scenario's settle runs AFTER its body. Written the other way round
            // (`settleMs(3000).check(...)`) the check fires immediately and the three seconds are
            // spent afterwards, so "a few seconds later" measured a third of a second. It read as
            // the camera catching up eight times too slowly, and cost a round of chasing the
            // interpolation for a bug that was in this file.
            g.settleMs(300).server("swing the body 90 degrees", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 90f, 0f);
            });
            g.check("the camera is still behind the body", ctx -> {
                ctx.log("body " + bodyYaw(ctx) + ", camera " + cameraYaw(ctx));
                return cameraYaw(ctx) > 2f && cameraYaw(ctx) < 60f;
            });
            g.settleMs(3000).step("give it a few seconds", ctx -> {});
            g.check("and it has arrived", ctx -> {
                ctx.log("body " + bodyYaw(ctx) + ", camera caught up to " + cameraYaw(ctx));
                return Math.abs(cameraYaw(ctx) - 90f) < 5f;
            });
            g.screenshot("97_camera_lag");
        });

        // ⚠️ The one thing here that needs a mixin, so also the one that fails as "nothing
        // happened" if the injection stops matching. Measured against the same camera with no
        // offset, so what is asserted is the difference rather than an absolute position — the arm
        // is shortened by whatever is behind the player and that is not this test's business.
        s.group("the camera can sit over a shoulder", g -> {
            unmount(g);
            mount(g, CENTRED_PREFAB);
            g.settleMs(600)
                    .step(
                            "record the centred camera",
                            ctx -> ctx.put(
                                    CENTRED_POS,
                                    ctx.mc().gameRenderer.getMainCamera().getPosition()));
            unmount(g);
            mount(g, SHOULDER_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("it moved sideways by what the prefab authored", ctx -> {
                var centred = ctx.<Vec3>get(CENTRED_POS);
                var now = ctx.mc().gameRenderer.getMainCamera().getPosition();
                var moved = now.subtract(centred);
                // the offset is applied in camera space, so it lands along the camera's own right
                var camera = ctx.mc().gameRenderer.getMainCamera();
                var left = camera.getLeftVector();
                double right = -(moved.x * left.x() + moved.y * left.y() + moved.z * left.z());
                var look = camera.getLookVector();
                double forward = moved.x * look.x() + moved.y * look.y() + moved.z * look.z();
                ctx.log("moved " + moved + " = " + right + " right, " + forward + " forward");
                // ⚠️ Both halves. The offset is sideways ONLY — a version that also pushed the
                // camera along its own view would pass a right-only check while quietly changing
                // how far back the shot sits, which is what the distance setting is for.
                return Math.abs(right - SHOULDER) < 0.4 && Math.abs(forward) < 0.4;
            });
            g.screenshot("98_camera_shoulder");
        });

        // ⚠️ The claim SpringArmComponent's javadoc makes: the arm and its socket offset are
        // third-person only. Camera.setup does not move the camera at all when
        // it is attached — so a prefab authored for third person must not quietly shove a
        // first-person view around. In first person the arm folds onto its pivot.
        s.group("the third-person settings do nothing in first person", g -> {
            unmount(g);
            mount(g, SHOULDER_PREFAB); // arm 4, shoulder 2
            g.settleMs(600)
                    .step("go back inside the head", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.check("the camera is at the eyes, not pulled back or slid sideways", ctx -> {
                var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
                var eyes = ctx.mc().player.getEyePosition(1f);
                double apart = camera.distanceTo(eyes);
                ctx.log("camera is " + apart + " from the eyes");
                return apart < 0.05;
            });
            // ⚠️ …but roll is NOT third-person only, and must still work here. Without this the
            // check above would also pass for a driver that switched itself off in first person.
            g.settleMs(300).step("roll the camera", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var camera = player == null ? null : ESEntityRuntime.find(player, CameraComponent.class);
                ctx.require("the prefab's camera is on the player", camera != null);
                camera.roll = ROLL;
            });
            g.check("and the view really is rolled in first person", ctx -> {
                ctx.log("first-person roll " + roll(ctx));
                return Math.abs(roll(ctx) - ROLL) < 0.5f;
            });
            g.step("third person again", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        });

        // ⚠️ The one seam that fires OUTSIDE Camera.setup — GameRenderer.getFov, just after it — so
        // it is also the one that proves the view point survives the setup it was computed in.
        s.group("a prefab can set the field of view", g -> {
            unmount(g);
            mount(g, CENTRED_PREFAB); // authors no FOV
            // ⚠️ The half that says "zero means say nothing". Without it, a driver that always
            // overrode the FOV with something plausible would pass the narrowing check below and
            // would have quietly taken the player's own slider away.
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("a camera with no opinion leaves the player's own FOV alone", ctx -> {
                float now = ESViewMetrics.screenMultiple();
                ctx.log("multiple " + ctx.<Float>get(BASE_MULTIPLE) + " -> " + now);
                return Math.abs(now - ctx.<Float>get(BASE_MULTIPLE)) < 1e-3f;
            });
            unmount(g);
            mount(g, WIDE_PREFAB);
            g.settleMs(600)
                    .step("record a wide authored shot", ctx -> ctx.put(WIDE_MULTIPLE, ESViewMetrics.screenMultiple()));
            unmount(g);
            mount(g, NARROW_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("and one that names a FOV renders at exactly that angle", ctx -> {
                float wide = ctx.get(WIDE_MULTIPLE);
                float narrow = ESViewMetrics.screenMultiple();
                // ⚠️ A ratio of two AUTHORED angles, and both halves of that matter.
                //
                // A ratio because the multiple is max(0.5*m00, 0.5*m11), so which term wins depends
                // on the window's aspect — but both scale with 1/tan(fov/2), so their ratio does not.
                //
                // ⚠️ Both authored, rather than one against the player's own setting, because
                // vanilla multiplies its FOV by an effect factor of its own before handing it over
                // (GameRenderer.getFov: sprinting widens it, water narrows it). Reading the slider
                // and assuming that factor is 1 passed on its own and failed in a full sweep, where
                // some earlier scenario had left the player in a state that moved it — the check was
                // measuring the player's condition as much as the camera.
                double expected = Math.tan(Math.toRadians(WIDE_FOV) / 2) / Math.tan(Math.toRadians(NARROW_FOV) / 2);
                double got = narrow / wide;
                ctx.log("multiple " + wide + " at " + WIDE_FOV + " degrees -> " + narrow + " at " + NARROW_FOV
                        + ", ratio " + got + " against " + expected);
                return Math.abs(got - expected) < 0.02 * expected;
            });
            g.screenshot("99a_camera_fov");
        });

        // doc 67: a body can wear a camera for each perspective, and F5 picks. The third-person one is the narrow
        // one already mounted, on its arm; a first-person one is added beside it, wide, with a field of view of its
        // own for the hands. Measured both ways round, by which camera placed the frame and by the angle the world
        // was drawn at — and the hands' pass, which starts from Minecraft's fixed 70 and only moves for the
        // first-person field of view: before doc 67 it took the camera's Field Of View too.
        s.group("each perspective looks through its own camera", g -> {
            g.step("make the narrow camera the third-person one, and give the body a first-person one", ctx -> {
                CameraComponent behind = ESEntityRuntime.find(ctx.mc().player, CameraComponent.class);
                ctx.require("the narrow camera is on the player", behind != null && behind.fov == NARROW_FOV);
                behind.perspective = PerspectiveFilter.THIRD_PERSON;
                CameraComponent inside = new CameraComponent();
                inside.perspective = PerspectiveFilter.FIRST_PERSON;
                inside.fov = WIDE_FOV;
                inside.firstPersonFov = HANDS_FOV;
                behind.owner().root().addComponent(inside);
                ctx.put(BEHIND_CAMERA, behind);
                ctx.put(INSIDE_CAMERA, inside);
            });
            g.settleMs(300).check("behind the body, the third-person camera places the frame", ctx -> {
                ctx.put(NARROW_MULTIPLE, ESViewMetrics.screenMultiple());
                return ESCameraDriver.placedCamera() == ctx.get(BEHIND_CAMERA);
            });
            g.check("and the hands keep Minecraft's 70 though the camera narrows the world", ctx -> {
                double hands = handsFov(ctx);
                ctx.log("hands' fov " + hands);
                return Math.abs(hands - 70.0) < 1e-3;
            });
            g.step("go inside the head", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.settleMs(300).check("inside it, the first-person camera places it", ctx -> {
                ctx.log("placed " + ESCameraDriver.placedCamera());
                return ESCameraDriver.placedCamera() == ctx.get(INSIDE_CAMERA);
            });
            g.check("and the world is drawn at its field of view", ctx -> {
                float narrow = ctx.get(NARROW_MULTIPLE);
                float wide = ESViewMetrics.screenMultiple();
                double expected = Math.tan(Math.toRadians(WIDE_FOV) / 2) / Math.tan(Math.toRadians(NARROW_FOV) / 2);
                double got = narrow / wide;
                ctx.log("multiple " + narrow + " -> " + wide + ", ratio " + got + " against " + expected);
                return Math.abs(got - expected) < 0.02 * expected;
            });
            g.check("and the hands at its first-person field of view", ctx -> {
                double hands = handsFov(ctx);
                ctx.log("hands' fov " + hands);
                return Math.abs(hands - HANDS_FOV) < 1e-3;
            });
            g.step("third person again", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.settleMs(300).check("and the third-person camera is back", ctx -> {
                return ESCameraDriver.placedCamera() == ctx.get(BEHIND_CAMERA);
            });
            unmount(g);
        });

        // ⭐ The arm is anchored by the object carrying it — Unreal's boom is a scene component and
        // ours is a component on an ESObject, so dragging the object moves the pivot.
        //
        // ⚠️ A zero arm throughout, and that is what makes this measure anything: nothing reaches out
        // and the sweep has nothing to shorten, so the camera sits exactly on the pivot. Every other
        // group here has to compare against a control because the collision sweep shortens the arm
        // by however much scenery is behind the player; this one has no arm to shorten.
        s.group("the object carrying the arm is what anchors it", g -> {
            unmount(g);
            // ⚠️ Head AND body, on the client, because the body is what this group is about and a
            // teleport does not set it — scenarios share a world, so it arrives at whatever the last
            // one left it at, which for this file is the 90 degrees the lag group swung to.
            g.step("square the player up", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setYRot(0f);
                player.yRotO = 0f;
                player.yBodyRot = 0f;
                player.yBodyRotO = 0f;
            });
            mount(g, ZERO_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("with the arm's object where it was made it sits exactly at the eyes", ctx -> {
                double apart = cameraDistance(ctx);
                ctx.log("camera on an unmoved arm is " + apart + " from the eyes");
                return apart < 0.05;
            });

            unmount(g);
            mount(g, PIVOT_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("moving that object moves the camera with it", ctx -> {
                var offset = offsetFromEyes(ctx);
                ctx.log("offset " + offset + ", horizontal " + horizontalLength(offset));
                // the object was pushed sideways only, so the camera must not have risen or fallen
                return Math.abs(horizontalLength(offset) - PIVOT) < 0.15 && Math.abs(offset.y) < 0.15;
            });
            g.step("remember which way that was", ctx -> ctx.put(PIVOT_NORTH, measurement(ctx)));

            // ⚠️⚠️ <b>The body, not the look.</b> ESMountRenderer draws a mount through
            // IESEntity.esOrientation, which is the BODY angle, so the pivot has to use the same one
            // or the camera and the mesh it is anchored to disagree whenever a head is turned — and
            // a head is turned constantly. This is the check that tells the two apart: nothing here
            // touches the body, so the camera must not move at all.
            //
            // ⚠️ 60 degrees rather than 90: vanilla drags the body after the head once they differ
            // far enough, and this has to leave them differing by less than that.
            g.settleMs(300).step("turn the head without turning the body", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setYRot(player.yBodyRot + HEAD_TURN);
            });
            g.check("turning the head alone does not move the camera's anchor", ctx -> {
                var before = ctx.<Measurement>get(PIVOT_NORTH);
                var now = measurement(ctx);
                double moved = now.offset.subtract(before.offset).length();
                double bodyTurned = Math.abs(Mth.wrapDegrees(now.bodyYaw - before.bodyYaw));
                // ⚠️ Compared against the implementation being ruled out rather than against a
                // number picked to fit: a pivot that read the LOOK angle would have swung the whole
                // head turn, and this is the chord that would have left.
                double ifItFollowedTheHead = 2 * PIVOT * Math.sin(Math.toRadians(HEAD_TURN) / 2);
                ctx.log("head to " + ctx.mc().player.getYRot() + ", body " + before.bodyYaw
                        + " -> " + now.bodyYaw + " (" + bodyTurned + " degrees of vanilla drift)"
                        + ", camera moved " + moved + " against " + ifItFollowedTheHead
                        + " if it had followed the head");
                // ⚠️ The premise, asserted rather than assumed. Vanilla drags the body after the
                // head once they differ far enough; if a future version dragged it all the way, this
                // check would be comparing two identical angles and would pass having tested nothing.
                return bodyTurned < HEAD_TURN / 3f && moved < 0.25 * ifItFollowedTheHead;
            });

            // ⚠️⚠️ THE assertion. The offset is in the BODY's space, so turning the body has to
            // carry it round. A version that applied it in world space — or applied the entity's
            // orientation inverted — passes everything above and fails only here, and in the game
            // would look like the camera swinging round the player whenever they turned.
            g.settleMs(300).step("now swing the body a quarter turn", ctx -> {
                LocalPlayer player = ctx.mc().player;
                float turned = ctx.<Measurement>get(PIVOT_NORTH).bodyYaw + 90f;
                // both, and the previous frame's copy of each: they have to agree or vanilla starts
                // dragging one after the other and the angle under test moves while it is measured
                player.setYRot(turned);
                player.yRotO = turned;
                player.yBodyRot = turned;
                player.yBodyRotO = turned;
            });
            g.check("and turning the body carries the offset round with it", ctx -> {
                var before = ctx.<Measurement>get(PIVOT_NORTH);
                var after = measurement(ctx);
                double lengthBefore = horizontalLength(before.offset);
                double lengthAfter = horizontalLength(after.offset);
                double cosine = (before.offset.x * after.offset.x + before.offset.z * after.offset.z)
                        / (lengthBefore * lengthAfter);
                ctx.log("body " + before.bodyYaw + " -> " + after.bodyYaw + ", was " + before.offset
                        + " (" + lengthBefore + "), now " + after.offset
                        + " (" + lengthAfter + "), cosine " + cosine);
                ctx.put(PIVOT_EAST, after);
                return Math.abs(lengthAfter - lengthBefore) < 0.15 && Math.abs(cosine) < 0.1;
            });
            // ⚠️ …and round the SAME way. The check above is satisfied by a quarter turn in either
            // direction, so on its own it would pass for an orientation applied inverted — which is
            // a sign error that survives every symmetric test and puts the camera on the player's
            // other shoulder.
            //
            // ⚠️ Each measurement carries the body angle it was taken at, rather than the angle the
            // step asked for: the first one was taken at whatever this world's player was already
            // facing, and assuming zero there would have compared two different questions.
            g.check("and round the same side of the body it started on", ctx -> {
                var before = ctx.<Measurement>get(PIVOT_NORTH);
                var after = ctx.<Measurement>get(PIVOT_EAST);
                double sideBefore = sideOfBody(before.bodyYaw, before.offset);
                double sideAfter = sideOfBody(after.bodyYaw, after.offset);
                ctx.log("lateral component " + sideBefore + " at body " + before.bodyYaw + ", " + sideAfter
                        + " at body " + after.bodyYaw);
                return Math.signum(sideBefore) == Math.signum(sideAfter)
                        && Math.abs(Math.abs(sideAfter) - PIVOT) < 0.15;
            });
            g.screenshot("99b_camera_pivot");
        });

        // ⭐⭐⭐ The editor draws this camera, and looks through it, with CameraComponent.view — the
        // same function the game places it with, asked for a body standing still. This is where the
        // two are held together: the gizmo used to disagree with the game about the camera's height,
        // its distance, its shoulder and, for a fixed camera, which way it faced, and every check
        // above passed. Here it is asked for THIS body's view, not moving, nothing swept, and has to
        // come out where the game drew the frame.
        //
        // ⚠️ Head turned away from north and tilted, so the aim is not an axis-aligned special case;
        // head and body together, because the pivot follows the body and the aim the view.
        s.group("the editor's picture of the camera is the camera the game draws", g -> {
            unmount(g);
            mount(g, EDITOR_PREFAB);
            // ⚠️ the settle on the step that turns, so the camera has been set up since — see the lag group
            g.settleMs(600).step("turn the player and tilt the view", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setYRot(EDITOR_YAW);
                player.yRotO = EDITOR_YAW;
                player.yBodyRot = EDITOR_YAW;
                player.yBodyRotO = EDITOR_YAW;
                player.setXRot(EDITOR_PITCH);
                player.xRotO = EDITOR_PITCH;
            });
            g.check("the lens is where the camera's view puts it, pointing the same way", ctx -> {
                LocalPlayer player = ctx.mc().player;
                CameraComponent camera = ESEntityRuntime.find(player, CameraComponent.class);
                ctx.require("the prefab's camera is on the player", camera != null);
                Vec3 eyes = player.getEyePosition(1f);
                CameraView want = camera.view(viewerAtTheEyes(player), new CameraView());
                // ⚠️ The premise, asserted: vanilla shortens the arm against whatever is behind the
                // player, and a shortened arm is the game being right, not the picture being wrong
                var blocked = ctx.mc()
                        .level
                        .clip(new ClipContext(
                                eyes.add(want.pivot.x, want.pivot.y, want.pivot.z),
                                eyes.add(want.position.x, want.position.y, want.position.z),
                                ClipContext.Block.VISUAL,
                                ClipContext.Fluid.NONE,
                                player));
                ctx.require("nothing stands between the pivot and the lens", blocked.getType() == HitResult.Type.MISS);
                var drawn = ctx.mc().gameRenderer.getMainCamera();
                Vector3f at = drawn.getPosition().subtract(eyes).toVector3f();
                float apart = (float) want.position.distance(at.x, at.y, at.z);
                float lookOff = (float) Math.toDegrees(drawn.getLookVector().angle(want.forward(new Vector3f())));
                float upOff = (float) Math.toDegrees(drawn.getUpVector().angle(want.up(new Vector3f())));
                ctx.log("game camera " + at + " from the eyes, picture " + want.position + " (" + apart
                        + " apart); look " + lookOff + " deg off, up " + upOff + " deg off");
                return apart < 0.02f && lookOff < 0.5f && upOff < 0.5f;
            });
            // ⭐ The half the check above cannot say: that the lens's own turn is IN the picture. The
            // editor and the game share one function, so a version that dropped the lens's object
            // from both would agree with itself. The arm aims where the player looks; the lens is
            // turned off that aim by exactly its object's rotation, and the roll about its own
            // forward does not move where it points.
            g.check("and it looks where its own object turns it, not along the arm", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var drawn = ctx.mc().gameRenderer.getMainCamera();
                Vector3f aim = Vec3.directionFromRotation(player.getViewXRot(1f), player.getViewYRot(1f))
                        .toVector3f();
                float turned = (float) Math.toDegrees(drawn.getLookVector().angle(aim));
                float authored = (float) Math.toDegrees(
                        LENS_TURN.transform(new Vector3f(0f, 0f, -1f)).angle(new Vector3f(0f, 0f, -1f)));
                ctx.log("the drawn look is " + turned + " deg off the arm's aim; the lens was turned " + authored);
                return authored > 5f && Math.abs(turned - authored) < 0.5f;
            });
            g.screenshot("99d_camera_as_the_editor_draws_it");
            // ⭐⭐ A camera with no arm: the game leaves its pull-back to Camera.setup, the editor works it
            // out itself — two codes for one camera, so they are held together here, moved and rolled
            unmount(g);
            mount(g, BARE_EDITOR_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("with no arm, the editor's copy of vanilla's arm is vanilla's", ctx -> {
                LocalPlayer player = ctx.mc().player;
                CameraComponent camera = ESEntityRuntime.find(player, CameraComponent.class);
                ctx.require("the prefab's camera is on the player", camera != null && camera.arm() == null);
                Vec3 eyes = player.getEyePosition(1f);
                CameraView want = camera.view(viewerAtTheEyes(player), new CameraView());
                var blocked = ctx.mc()
                        .level
                        .clip(new ClipContext(
                                eyes.add(want.pivot.x, want.pivot.y, want.pivot.z),
                                eyes.add(want.position.x, want.position.y, want.position.z),
                                ClipContext.Block.VISUAL,
                                ClipContext.Fluid.NONE,
                                player));
                ctx.require("nothing stands between the eyes and the lens", blocked.getType() == HitResult.Type.MISS);
                var drawn = ctx.mc().gameRenderer.getMainCamera();
                Vector3f at = drawn.getPosition().subtract(eyes).toVector3f();
                float apart = (float) want.position.distance(at.x, at.y, at.z);
                float lookOff = (float) Math.toDegrees(drawn.getLookVector().angle(want.forward(new Vector3f())));
                float upOff = (float) Math.toDegrees(drawn.getUpVector().angle(want.up(new Vector3f())));
                ctx.log("game camera " + at + " from the eyes, editor's " + want.position + " (" + apart
                        + " apart); look " + lookOff + " deg off, up " + upOff + " deg off");
                return apart < 0.02f && lookOff < 0.5f && upOff < 0.5f && want.pivot.distance(want.position) > 3.0;
            });
            g.step("level the view again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setXRot(0f);
                player.xRotO = 0f;
            });
        });

        // ⚠️ The end-to-end half of the position lag. CameraLagTest proves the arithmetic is
        // per-second and frame-rate independent; only this can say anything is calling it, on the
        // frame the game draws, with the delta that frame took — a version handed zero every time
        // would pass every unit test and never move.
        //
        // ⭐ The PIVOT is what moves here, not the player: the arm's object, which is what the pivot
        // is offset by. Teleporting a body brings terrain and a round trip to the server with it;
        // moving the authored transform is the same jump with neither, and it is five blocks, which
        // is under the distance at which a jump counts as a teleport and is snapped to.
        s.group("a lagging camera trails its pivot and then catches up", g -> {
            unmount(g);
            mount(g, TRAIL_PREFAB);
            g.settleMs(600).step("let it take the camera", ctx -> {});
            g.check("it starts where the body is", ctx -> {
                ctx.log("camera is " + cameraDistance(ctx) + " from the eyes");
                return cameraDistance(ctx) < 0.05;
            });
            g.settleMs(300).step("shove the pivot five blocks sideways", ctx -> {
                var camera = ESEntityRuntime.find(ctx.mc().player, CameraComponent.class);
                camera.arm().owner().transform().localPosition(TRAIL, 0f, 0f);
            });
            // at speed 1 the catch-up covers 1 - e^-0.3 = 26% of the gap in that settle
            g.check("a moment later it is on its way but nowhere near", ctx -> {
                double moved = cameraDistance(ctx);
                ctx.log("moved " + moved + " of " + TRAIL);
                return moved > 0.3 && moved < 0.6 * TRAIL;
            });
            g.settleMs(3000).step("give it a few seconds", ctx -> {});
            g.check("and then it has arrived", ctx -> {
                double moved = cameraDistance(ctx);
                ctx.log("caught up to " + moved + " of " + TRAIL);
                return moved > 0.9 * TRAIL;
            });
            g.screenshot("99c_camera_trail");
        });

        // ⚠️⚠️ THE assertion for the cutscene / finisher path, and the reason that path is
        // "switch which entity is the viewport" rather than "rotate the camera off the body":
        // GameRenderer.pick raycasts from getCameraEntity() as well, so the crosshair and what a
        // click would hit move together. Detaching a camera's rotation cannot do that — and the
        // half of it that could be patched (block picking) would still leave arrows flying along
        // the player's own yRot, because the server reads that.
        s.group("looking through something else", g -> {
            unmount(g);
            g.server("put a camera entity 10 blocks away, looking down", sc -> {
                var player = sc.player();
                var entity = ESEntities.STUDIO_ENTITY.get().create(sc.player().level());
                if (entity == null) {
                    return;
                }
                // ⚠️ Straight down from two blocks up, and weightless. The crosshair has to be
                // pointing AT something for the pick assertion below to assert anything, and a
                // block interaction range is only about 4.5 — a shallow angle from higher up
                // reaches nothing and the check reports "nothing under the crosshair" rather than
                // a failure of what it is about.
                entity.setNoGravity(true);
                entity.moveTo(player.getX() + 10, player.getY() + 2, player.getZ(), 0f, 90f);
                sc.player().level().addFreshEntity(entity);
                sc.put(CUTSCENE_ENTITY, entity.getId());
            });
            g.timeoutMs(10_000).waitUntil("it reaches the client", ctx -> cutsceneEntity(ctx) != null);

            g.step("record where the player's own view picks", ctx -> {
                ctx.put(CENTRED_POS, ctx.mc().gameRenderer.getMainCamera().getPosition());
            });

            g.settleMs(600).step("look through it", ctx -> ESCameraDriver.viewThrough(cutsceneEntity(ctx)));

            g.check("the view moved to it", ctx -> {
                var entity = cutsceneEntity(ctx);
                var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
                double toEntity = camera.distanceTo(entity.position());
                double toPlayer = camera.distanceTo(ctx.mc().player.position());
                ctx.log("camera is " + toEntity + " from the cutscene entity, " + toPlayer + " from the player");
                return toEntity < toPlayer;
            });

            // ⭐ the half that makes this the right shape
            // ⚠️ {@code hitResult} is recomputed once a frame from wherever the camera now is, so
            // right after the cut it still holds the player's own pick — or nothing. Wait for it to
            // mean something rather than reading it the same frame the view moved.
            g.timeoutMs(10_000).waitUntil("the crosshair picks something through the new view", ctx -> {
                var hit = ctx.mc().hitResult;
                return hit != null && hit.getType() != HitResult.Type.MISS;
            });
            g.check("and so did what a click would hit", ctx -> {
                var hit = ctx.mc().hitResult;
                if (hit == null || hit.getType() == HitResult.Type.MISS) {
                    ctx.log("nothing under the crosshair, so this asserts nothing");
                    return false;
                }
                var entity = cutsceneEntity(ctx);
                double toEntity = hit.getLocation().distanceTo(entity.position());
                double toPlayer = hit.getLocation().distanceTo(ctx.mc().player.position());
                ctx.log("hit " + hit.getLocation() + " — " + toEntity + " from the camera entity, " + toPlayer
                        + " from the player");
                return toEntity < toPlayer;
            });
            g.screenshot("99_camera_cutscene");

            g.settleMs(600).step("cut back to the player", ctx -> ESCameraDriver.restoreView());
            g.check("the view is the player's again", ctx -> {
                var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
                return camera.distanceTo(ctx.mc().player.position())
                        < camera.distanceTo(cutsceneEntity(ctx).position());
            });
        });

        // Each half asks for a moment at NEITHER end while the blend is part of the way, and at the share of the way
        // the pace says: a cut is at one end or the other on every frame, so it can never pass.
        s.group("looking through something else can blend over to it and back", g -> {
            unmount(g);
            g.step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.timeoutMs(10_000).waitUntil("the cutscene entity is still there", ctx -> cutsceneEntity(ctx) != null);
            // its end is where looking through it really puts the view (pulled back from its eyes, as far as the
            // blocks let it), seen by cutting over to it once, and recorded once vanilla's eye height has eased over
            g.settleMs(400).step("cut over to it", ctx -> ESCameraDriver.viewThrough(cutsceneEntity(ctx)));
            g.settleMs(400).step("record its view, and cut back", ctx -> {
                ctx.put(BLEND_TO, cameraAt(ctx));
                ESCameraDriver.restoreView();
            });
            g.step("record where the player's own view is", ctx -> ctx.put(BLEND_FROM, cameraAt(ctx)));

            g.step("blend over to it in a second", ctx -> ESCameraDriver.viewThrough(cutsceneEntity(ctx), SECOND));
            g.timeoutMs(5_000)
                    .waitUntil("part of the way there, at neither end", ctx -> between(ctx, BLEND_FROM, BLEND_TO));
            g.timeoutMs(5_000).waitUntil("then wholly through it", ctx -> {
                ctx.log("there " + cameraAt(ctx).distanceTo(ctx.get(BLEND_TO)) + " from its view");
                return !ESCameraDriver.isBlending() && cameraAt(ctx).distanceTo(ctx.get(BLEND_TO)) < 0.3;
            });

            g.step("blend back to the player", ctx -> ESCameraDriver.viewThrough(null, SECOND));
            g.timeoutMs(5_000)
                    .waitUntil("part of the way back, at neither end", ctx -> between(ctx, BLEND_TO, BLEND_FROM));
            // a new blend begun part of the way sets off from the picture on screen, not from either end
            g.step("turn round for the entity again, part of the way", ctx -> {
                ctx.put(BLEND_AT, cameraAt(ctx));
                ESCameraDriver.viewThrough(cutsceneEntity(ctx), SECOND);
            });
            g.ticks(1).check("setting off from where the view was", ctx -> {
                Vec3 at = ctx.get(BLEND_AT);
                double jump = cameraAt(ctx).distanceTo(at);
                double way = at.distanceTo(ctx.get(BLEND_TO));
                ctx.log("moved " + jump + " since the turn, of the " + way + " to go");
                // a tick of a second's blend is a twentieth of the way; setting off from an end is a jump
                return ESCameraDriver.isBlending() && jump < 0.2 * way + 0.1;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and through it in the end",
                            ctx -> !ESCameraDriver.isBlending() && cameraAt(ctx).distanceTo(ctx.get(BLEND_TO)) < 0.3);
            g.step("blend back to the player once more", ctx -> ESCameraDriver.viewThrough(null, SECOND));
            g.timeoutMs(5_000).waitUntil("part of the way back again", ctx -> between(ctx, BLEND_TO, BLEND_FROM));
            g.timeoutMs(5_000).waitUntil("then the player's own view, where it was", ctx -> {
                ctx.log("back " + cameraAt(ctx).distanceTo(ctx.get(BLEND_FROM)) + " from where it was");
                return !ESCameraDriver.isBlending()
                        && ctx.mc().getCameraEntity() == ctx.mc().player
                        && cameraAt(ctx).distanceTo(ctx.get(BLEND_FROM)) < 0.3;
            });
        });

        // A boat: vanilla's own steerable thing, so getControlledVehicle names it, with nothing but a camera prefab
        // on it. The player wears nothing, so their end of the blend is vanilla's own view, which no arm places.
        s.group("steering something blends over to its camera and back", g -> {
            unmount(g);
            g.step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.server("put a boat with a camera where the player stands, both facing north", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                Boat boat = EntityType.BOAT.create(player.level());
                if (boat == null) {
                    return;
                }
                boat.moveTo(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                player.level().addFreshEntity(boat);
                sc.put(BOAT, boat.getId());
                ResourceLocation prefab = sc.get(STEER_PREFAB);
                sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                player.createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount " + boat.getStringUUID() + " " + MOUNT + " " + prefab);
            });
            g.timeoutMs(15_000).waitUntil("the boat and its camera reach the client", ctx -> {
                Entity boat = boat(ctx);
                return boat != null && ESEntityRuntime.find(boat, CameraComponent.class) != null;
            });
            g.settleMs(300).server("get in", sc -> {
                Entity boat = sc.player().level().getEntity(sc.<Integer>get(BOAT));
                if (boat != null) {
                    sc.player().startRiding(boat, true);
                }
            });
            g.timeoutMs(5_000).waitUntil("the view sets off for the boat's camera", ctx -> ESCameraDriver.isBlending());
            g.timeoutMs(5_000).waitUntil("part of the way there, at neither end", ctx -> {
                double fromOwn = cameraAt(ctx).distanceTo(ownView(ctx));
                double fromBoats = cameraAt(ctx).distanceTo(boatsView(ctx));
                ctx.log("weight " + ESCameraDriver.blendWeight() + ", " + fromOwn + " from the player's own view, "
                        + fromBoats + " from the boat's");
                return midBlend() && fromOwn > 1.0 && fromBoats > 1.0;
            });
            g.timeoutMs(5_000).waitUntil("then wholly the boat's camera", ctx -> {
                Entity boat = boat(ctx);
                double reach = cameraAt(ctx).distanceTo(boat.getEyePosition(1f));
                ctx.log("placed by " + ESCameraDriver.placedCamera() + ", " + reach + " from the boat's eyes");
                return !ESCameraDriver.isBlending()
                        && ESCameraDriver.placedCamera() == ESEntityRuntime.find(boat, CameraComponent.class)
                        && reach > STEER_ARM - 2f;
            });
            g.step("first person, still steering", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.ticks(2)
                    .check(
                            "⭐ the player's own view at once: a change of perspective is a cut",
                            ctx -> !ESCameraDriver.isBlending() && ESCameraDriver.placedCamera() == null);
            g.step("and third again", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.ticks(2)
                    .check(
                            "⭐ the boat's camera at once",
                            ctx -> !ESCameraDriver.isBlending()
                                    && ESCameraDriver.placedCamera()
                                            == ESEntityRuntime.find(boat(ctx), CameraComponent.class));

            g.server("get out", sc -> sc.player().stopRiding());
            g.timeoutMs(5_000).waitUntil("the view sets off back", ctx -> ESCameraDriver.isBlending());
            g.timeoutMs(5_000).waitUntil("part of the way back, at neither end", ctx -> {
                double fromOwn = cameraAt(ctx).distanceTo(ownView(ctx));
                double fromBoats = cameraAt(ctx).distanceTo(boatsView(ctx));
                ctx.log("weight " + ESCameraDriver.blendWeight() + ", " + fromOwn + " from the player's own view, "
                        + fromBoats + " from the boat's");
                return midBlend() && fromOwn > 1.0 && fromBoats > 1.0;
            });
            // the end being left goes from under the blend: it stays where it was last seen, and the blend goes on
            g.server("take the boat away, part of the way", sc -> {
                Entity boat = sc.player().level().getEntity(sc.<Integer>get(BOAT));
                if (boat != null) {
                    boat.discard();
                }
            });
            g.timeoutMs(2_000).waitUntil("gone here while the view is still on its way", ctx -> boat(ctx) == null);
            g.check("still on its way", ctx -> ESCameraDriver.isBlending());
            g.timeoutMs(5_000).waitUntil("then wholly the player's own, vanilla's arm", ctx -> {
                ctx.log("placed by " + ESCameraDriver.placedCamera() + ", " + cameraDistance(ctx) + " from the eyes");
                return !ESCameraDriver.isBlending()
                        && ESCameraDriver.placedCamera() == null
                        && cameraDistance(ctx) > 3.0
                        && cameraDistance(ctx) < CameraComponent.VANILLA_ARM_LENGTH + 0.3;
            });
        });

        // a camera that says how long it takes to hand the view over: put on and taken off the body itself, as a
        // weapon's is as it is drawn and put away
        s.group("a camera arriving and leaving blends as it says", g -> {
            mountUnwaited(g, HAND_OVER_PREFAB);
            g.timeoutMs(15_000).waitUntil("the view sets off for it", ctx -> ESCameraDriver.isBlending());
            g.timeoutMs(5_000).waitUntil("part of the way out", ctx -> {
                ctx.log("weight " + ESCameraDriver.blendWeight() + ", " + cameraDistance(ctx) + " from the eyes");
                return midBlend() && cameraDistance(ctx) > 4.5 && cameraDistance(ctx) < STEER_ARM - 0.5;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "then wholly through it",
                            ctx -> !ESCameraDriver.isBlending() && cameraDistance(ctx) > STEER_ARM - 0.3);
            // its tree is gone with it, and the body turns meanwhile: the view it leaves goes along
            unmountUnwaited(g);
            g.timeoutMs(15_000).waitUntil("the view sets off back", ctx -> ESCameraDriver.isBlending());
            g.step("turn round", ctx -> ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 60f));
            g.timeoutMs(5_000).waitUntil("part of the way in, still straight behind the look", ctx -> {
                Vec3 look = Vec3.directionFromRotation(
                        ctx.mc().player.getXRot(), ctx.mc().player.getYRot());
                double off = offsetFromEyes(ctx).normalize().add(look).length();
                ctx.log("weight " + ESCameraDriver.blendWeight() + ", " + cameraDistance(ctx) + " from the eyes, " + off
                        + " off the look's line");
                return midBlend() && cameraDistance(ctx) > 4.5 && cameraDistance(ctx) < STEER_ARM - 0.5 && off < 0.05;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "then vanilla's own",
                            ctx -> !ESCameraDriver.isBlending()
                                    && ESCameraDriver.placedCamera() == null
                                    && Math.abs(cameraDistance(ctx) - CameraComponent.VANILLA_ARM_LENGTH) < 0.3);
            g.step("face back", ctx -> ctx.mc().player.setYRot(ctx.mc().player.getYRot() - 60f));

            mountUnwaited(g, HAND_OVER_PREFAB);
            g.timeoutMs(15_000).waitUntil("off again", ctx -> ESCameraDriver.isBlending());
            g.timeoutMs(5_000).waitUntil("some way out", ctx -> cameraDistance(ctx) > 5);
            unmountUnwaited(g);
            // the whole way there is 4 blocks in a second: a jump is what no frame of it covers
            g.step("watch the view", ctx -> ctx.put(LAST_DISTANCE, cameraDistance(ctx)));
            g.timeoutMs(5_000).waitUntil("turned back part of the way, it comes home without a jump", ctx -> {
                double now = cameraDistance(ctx);
                double step = Math.abs(now - ctx.<Double>get(LAST_DISTANCE));
                ctx.put(LAST_DISTANCE, now);
                if (step > 1) {
                    throw new AssertionError("the view jumped " + step + " blocks, to " + now);
                }
                return !ESCameraDriver.isBlending() && ESCameraDriver.placedCamera() == null;
            });

            mountUnwaited(g, HAND_OVER_PREFAB);
            g.timeoutMs(15_000).waitUntil("and off once more", ctx -> ESCameraDriver.isBlending());
            g.step("first person, part of the way", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.ticks(2)
                    .check(
                            "a change of perspective is a cut",
                            ctx -> !ESCameraDriver.isBlending() && cameraDistance(ctx) < 0.05);
            g.step("and third again", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            unmount(g);
            g.timeoutMs(5_000).waitUntil("done", ctx -> !ESCameraDriver.isBlending());
        });

        s.group("a model's collider stops the camera as a block does", g -> {
            g.server("a wall two blocks behind the player", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                Entity wall = StudioEntities.spawn(
                        sc.level(),
                        sc.<ResourceLocation>get(WALL_PREFAB),
                        player.position().add(0, 0, -WALL_BEHIND - WALL_THICK),
                        new Quaternionf(),
                        StudioEntities.Options.DEFAULT,
                        null);
                sc.put(WALL, wall.getId());
            });
            g.timeoutMs(15_000).waitUntil("vanilla's own view stops short of it", ctx -> stopsAtTheWall(ctx));
            mount(g, CENTRED_PREFAB);
            // frames of the arm's own, not the last one of vanilla's
            g.timeoutMs(15_000).waitUntil("an arm holds the camera", ctx -> ESCameraDriver.placedArm() != null);
            g.ticks(3).check("and it stops there too", ctx -> stopsAtTheWall(ctx));
            unmount(g);
            g.server("take the wall away", sc -> {
                Entity wall = sc.player().level().getEntity(sc.<Integer>get(WALL));
                if (wall != null) {
                    wall.discard();
                }
            });
            g.timeoutMs(15_000).waitUntil("the whole way back again", ctx -> cameraDistance(ctx) > 3.7);
        });

        s.group("taking the prefab off gives the camera back", g -> {
            unmount(g);
            g.settleMs(600).step("let vanilla have the camera", ctx -> {});
            g.check("no roll", ctx -> Math.abs(roll(ctx)) < 1e-4f);
            g.check("and vanilla's own arm length", ctx -> {
                ctx.log("back to " + cameraDistance(ctx));
                // vanilla's 4, between the 2 and the 8 the prefabs asked for
                return cameraDistance(ctx) > ctx.<Double>get(NEAR_DISTANCE) + 0.5
                        && cameraDistance(ctx) < ctx.<Double>get(FAR_DISTANCE) - 0.5;
            });
        });

        s.teardown("first person again", ctx -> {
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
            // ⚠️ The body angle too, and on the client: this group sets it directly, the server
            // teleport below cannot reach it, and the next scenario would inherit a player whose
            // body faces somewhere its head does not.
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                player.yBodyRot = 0f;
                player.yBodyRotO = 0f;
            }
        });
        // ⚠️ The facing goes back too. This scenario swings the player 90 degrees to give the lag
        // something to chase, and scenarios share one world — leaving them turned hands whatever
        // runs next a player pointing somewhere it did not choose, and the failure surfaces there
        // with this file's name nowhere in it.
        s.teardownServer("take the mount off and put the player back", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            var player = sc.player();
            // a steering group that failed half way leaves the player in its boat
            Integer boatId = sc.get(BOAT);
            Entity boat = boatId == null ? null : player.level().getEntity(boatId);
            if (boat != null) {
                player.stopRiding();
                boat.discard();
            }
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
    }

    /** Stopped by the wall behind, and as near it as the lens may come. */
    private static boolean stopsAtTheWall(TestContext ctx) {
        ctx.log("camera " + cameraDistance(ctx) + " from the eyes, the wall " + WALL_BEHIND);
        return cameraDistance(ctx) < WALL_BEHIND && cameraDistance(ctx) > WALL_BEHIND - 0.4;
    }

    private static ESObject wall() {
        ESObject root = new ESObject("CamWall");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(3f, 3f, WALL_THICK);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        root.addComponent(collider);
        return root;
    }

    private static void mount(ScenarioBuilder g, String prefabKey) {
        mountUnwaited(g, prefabKey);
        g.timeoutMs(15_000).waitUntil("the mount reaches the client", ctx -> {
            LocalPlayer player = ctx.mc().player;
            return player != null && ESEntityRuntime.find(player, CameraComponent.class) != null;
        });
    }

    private static void mountUnwaited(ScenarioBuilder g, String prefabKey) {
        g.server("mount " + prefabKey, sc -> {
            ResourceLocation prefab = sc.get(prefabKey);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + prefab);
        });
    }

    /**
     * This body's own view as the game hands it over, measured from its eyes — standing still,
     * nothing swept, nothing eased: what the editor asks of a camera, asked of a real one.
     */
    private static CameraViewer viewerAtTheEyes(LocalPlayer player) {
        CameraViewer viewer =
                new CameraViewer().eyes(0.0, 0.0, 0.0).view(player.getViewYRot(1f), player.getViewXRot(1f));
        viewer.armScale = player.getScale();
        return viewer;
    }

    private static void unmountUnwaited(ScenarioBuilder g) {
        g.server("unmount", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
    }

    private static void unmount(ScenarioBuilder g) {
        unmountUnwaited(g);
        g.timeoutMs(15_000).waitUntil("the client drops it", ctx -> {
            LocalPlayer player = ctx.mc().player;
            return player != null && ESEntityRuntime.find(player, CameraComponent.class) == null;
        });
    }

    /** Where the drawn camera is pointing, wrapped so 350 reads as -10. */
    private static float cameraYaw(TestContext ctx) {
        return Mth.wrapDegrees(ctx.mc().gameRenderer.getMainCamera().getYRot());
    }

    /** Where the body is actually looking — the target the camera is chasing. */
    private static float bodyYaw(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? Float.NaN : Mth.wrapDegrees(player.getYRot());
    }

    /** The spawned camera entity as this client sees it, or null before it has arrived. */
    @Nullable
    private static Entity cutsceneEntity(TestContext ctx) {
        Integer id = ctx.get(CUTSCENE_ENTITY);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    private static float roll(TestContext ctx) {
        return ctx.mc().gameRenderer.getMainCamera().getRoll();
    }

    /**
     * The angle Minecraft draws its hands at: {@code GameRenderer.getFov} asked as {@code renderItemInHand} asks it,
     * without the player's slider, so the field-of-view event fires the way it does for the hands' pass. Private in
     * vanilla, so reached by reflection here rather than through an accessor written for a test.
     */
    private static double handsFov(TestContext ctx) {
        try {
            Method getFov = GameRenderer.class.getDeclaredMethod("getFov", Camera.class, float.class, boolean.class);
            getFov.setAccessible(true);
            GameRenderer renderer = ctx.mc().gameRenderer;
            return (double) getFov.invoke(renderer, renderer.getMainCamera(), 1f, false);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("GameRenderer.getFov is not where it was", e);
        }
    }

    /** Where the camera sits relative to the player's eyes, which is vanilla's own anchor. */
    private static Vec3 offsetFromEyes(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return ctx.mc().gameRenderer.getMainCamera().getPosition().subtract(player.getEyePosition(1f));
    }

    /**
     * Where the camera was <b>and which way the body was facing when it was</b>.
     *
     * <p>⚠️ The pair, because the second is what the first has to be read against and it is not
     * something the scenario gets to assume: scenarios share one world, so the player arrives facing
     * wherever the last one left them.
     */
    private record Measurement(Vec3 offset, float bodyYaw) {}

    private static Measurement measurement(TestContext ctx) {
        return new Measurement(offsetFromEyes(ctx), Mth.wrapDegrees(ctx.mc().player.yBodyRot));
    }

    private static double horizontalLength(Vec3 v) {
        return Math.sqrt(v.x * v.x + v.z * v.z);
    }

    /**
     * How far to the body's right {@code offset} reaches, in blocks, negative for its left.
     *
     * <p>⚠️ Built from {@code Vec3.directionFromRotation} rather than from sines and cosines written
     * out here: a test that transcribes the convention it is checking agrees with itself whatever
     * the code does.
     */
    private static double sideOfBody(float bodyYaw, Vec3 offset) {
        var right = Vec3.directionFromRotation(0f, bodyYaw + 90f);
        return offset.x * right.x + offset.z * right.z;
    }

    private static Vec3 cameraAt(TestContext ctx) {
        return ctx.mc().gameRenderer.getMainCamera().getPosition();
    }

    private static boolean midBlend() {
        float weight = ESCameraDriver.blendWeight();
        return ESCameraDriver.isBlending() && weight > 0.3f && weight < 0.7f;
    }

    /** Part of the way between two recorded views that hold still: at neither end, and where the blend's share says. */
    private static boolean between(TestContext ctx, String fromKey, String toKey) {
        Vec3 from = ctx.get(fromKey);
        Vec3 to = ctx.get(toKey);
        Vec3 at = cameraAt(ctx);
        float weight = ESCameraDriver.blendWeight();
        double off = at.distanceTo(from.lerp(to, weight));
        ctx.log("weight " + weight + ", " + at.distanceTo(from) + " from the start, " + at.distanceTo(to)
                + " from the end, " + off + " off where the share puts it");
        return midBlend() && at.distanceTo(from) > 1.0 && at.distanceTo(to) > 1.0 && off < 0.3;
    }

    @Nullable
    private static Entity boat(TestContext ctx) {
        Integer id = ctx.get(BOAT);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    /** Where vanilla's third person puts the player's own view just now: back along their look from their eyes. */
    private static Vec3 ownView(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        Vec3 look = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        return player.getEyePosition(1f).subtract(look.scale(CameraComponent.VANILLA_ARM_LENGTH));
    }

    /** Where the boat's camera puts the view just now: its arm back along the player's look from the boat's eyes. */
    private static Vec3 boatsView(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        Vec3 look = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        return boat(ctx).getEyePosition(1f).subtract(look.scale(STEER_ARM));
    }

    /** How far the camera ended up from the player's eyes — the arm length after collision. */
    private static double cameraDistance(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return 0;
        }
        return ctx.mc().gameRenderer.getMainCamera().getPosition().distanceTo(player.getEyePosition(1f));
    }
}
