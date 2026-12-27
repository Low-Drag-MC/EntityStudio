package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.client.camera.DepthOfField;
import com.lowdragmc.entitystudio.client.camera.ViewOverlays;
import com.lowdragmc.entitystudio.client.camera.ViewScreen;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.runtime.ESViewMetrics;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.dev.SequenceDemo;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceExample;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import com.lowdragmc.photon.client.postfx.runtime.PostEffectStack;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The client side of a sequence (doc 69), through the real {@code /es sequence} commands: the viewer builds the
 * sequence's camera, looks through it, and gets its own view back when the sequence ends.
 *
 * <p>Server-side playback is {@code SequenceGameTest}'s; here it is only checked that it reached the client.
 */
@LDLRegisterClient(
        name = "es_sequence",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequenceScenario implements UIScenario {

    private static final String TYPE_BEFORE = "es.sequence_type_before";
    private static final String WARMED = "es.sequence_warmed";
    private static final String CAMERA_TREE = "es.sequence_camera_tree";
    private static final String VICTIM = "es.sequence_victim";

    private static final String VICTIM_OFF_ITS_MARK = "es.sequence_victim_off_its_mark";
    private static final String STOOD_AT = "es.sequence_stood_at";
    private static final String TICKS_BEFORE = "es.sequence_ticks_before";
    private static final String FINISHER_CAMERA = "es.sequence_finisher_camera";
    private static final String FINISHER_LIGHT = "es.sequence_finisher_light";

    private static final float BLENDING_IN_AT = SequenceDemo.BLEND_IN / 2f;

    /** Just before the blow, with the camera pushed in. */
    private static final float HELD_AT = 1.4f;

    private static final float SHAKEN_AT = SequenceDemo.KILL_TIME + 0.1f;

    private static final float BLENDING_OUT_AT = SequenceDemo.DURATION - SequenceDemo.BLEND_OUT / 2f;

    /** Past the clip's blend in and before its blend out. */
    private static final float CLIP_AT = 0.15f;

    /** The demo camera's film aspect, width over height. */
    private static final float FILM = SequenceDemo.FILM_WIDTH / 14f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera", "sequence")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("close whatever is open", ctx -> ctx.mc().setScreen(null));
        s.setGameMode(GameType.CREATIVE)
                .step(
                        "remember how the player was looking",
                        ctx -> ctx.put(TYPE_BEFORE, ctx.mc().options.getCameraType()));
        // a playback left running would hold the next scenario's view
        s.teardown("stop whatever sequence is still playing", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> server.getAllLevels().forEach(Sequences::stopAll));
            }
        });
        EsUiTest.restoreCameraOnTeardown(s);
        // the bars and the fade are a layer of the GUI, which the harness hides
        s.step("show the GUI, where the bars are drawn", ctx -> ctx.mc().options.hideGui = false);
        s.teardown("hide it again for everybody else", ctx -> ctx.mc().options.hideGui = true);
        // Played through once before the playing that is looked at. The first sequence a client plays loads its
        // classes and builds Photon's post effects; on a cold start that has held this client's frames up for longer
        // than the three seconds the demo lasts, and the server, whose time it is, had played it out before the
        // pause asked for below was ever sent.
        EsUiTest.esCommand(s, "sequence demo");
        s.timeoutMs(40_000).waitUntil("played through once, and its victim gone", ctx -> {
            if (playing(ctx) != null) {
                ctx.put(WARMED, true);
                return false;
            }
            // or long past its end: a playing begun and ended between two held-up frames is never seen
            boolean over = Boolean.TRUE.equals(ctx.<Boolean>get(WARMED)) || ctx.elapsedMs() > 6_000;
            return over && villager(ctx) == null;
        });
        EsUiTest.esCommand(s, "sequence demo");
        s.timeoutMs(20_000).waitUntil("this client is told of the playback", ctx -> {
            SequencePlayer playing = playing(ctx);
            if (playing == null) {
                return false;
            }
            // measured on the first frame that knows of it: that is where the player sees the victim start from
            Villager victim = villager(ctx);
            Vec3 mark = playing.origin().toLevel(0f, 0f, 2f);
            ctx.put(
                    VICTIM_OFF_ITS_MARK,
                    victim == null ? -1.0 : victim.position().distanceTo(mark));
            return true;
        });
        s.group(
                "a body brought to its mark is there at once",
                g -> g.check(
                        "⭐ the victim is on its mark from the first frame, not sliding to it from where it was spawned",
                        ctx -> {
                            double off = ctx.<Double>get(VICTIM_OFF_ITS_MARK);
                            ctx.log("the victim was " + off + " from its mark");
                            return off >= 0.0 && off < 0.05;
                        }));
        // pause before seeking: seeked first, it would play on for the ticks before the pause lands
        EsUiTest.esCommand(s, "sequence pause");
        EsUiTest.esCommand(s, "sequence seek " + BLENDING_IN_AT);
        held(s, BLENDING_IN_AT);
        s.group("the view comes in from the player's own camera", g -> g.check(
                        "through the marker, part of the way", ctx -> {
                            ctx.log("weight " + SequenceEye.weight());
                            return SequenceEye.isHeld()
                                    && throughMarker(ctx)
                                    && SequenceEye.weight() > 0.2f
                                    && SequenceEye.weight() < 0.8f;
                        })
                .check("⭐ on the line between the player's eyes and the sequence's camera", SequenceScenario::between)
                .check("the bars part of the way in", ctx -> {
                    float full = CameraView.pictureHeight(FILM, ViewScreen.windowAspect());
                    ctx.log("picture height " + ViewScreen.pictureHeight() + ", in a shot " + full);
                    return full < 1f && ViewScreen.pictureHeight() < 1f && ViewScreen.pictureHeight() > full;
                }));
        s.screenshot("05_blending_in");
        EsUiTest.esCommand(s, "sequence seek " + HELD_AT);
        held(s, HELD_AT);

        s.group("the viewer looks through the sequence's own camera", g -> g.check(
                        "the view is where the camera's tree stands", ctx -> {
                            PrefabInstance tree = cameraTree(ctx);
                            Vec3 at = ctx.mc().gameRenderer.getMainCamera().getPosition();
                            ctx.log("camera at " + at + ", its tree at " + tree.placedPosition());
                            return at.distanceTo(tree.placedPosition()) < 0.01;
                        })
                .check("which is where the keys have it from the origin: beside the pair, at head height", ctx -> {
                    // between the keys either side, (2.6, 1.6, 1) at 1.2 s and (1.6, 1.5, 1.4) at 1.5 s, and on
                    // neither: a tree held at the wrong moment would sit on one
                    SequencePlayer playing = playing(ctx);
                    Vector3f keyed = new Vector3f();
                    for (SequenceTrack track :
                            playing.sequence().binding(SequenceDemo.CAMERA).tracks()) {
                        if (track instanceof TransformTrack transform) {
                            transform.position().eval(HELD_AT, keyed);
                        }
                    }
                    Vec3 mark = playing.origin().toLevel(keyed.x, keyed.y, keyed.z);
                    Vec3 at = cameraTree(ctx).placedPosition();
                    ctx.log("tree at " + at + ", keyed at " + keyed + ": " + mark);
                    return keyed.x > 1.7f && keyed.x < 2.5f && at.distanceTo(mark) < 0.01;
                })
                .check("⭐ looking the way its tree is turned, not the other way", ctx -> {
                    PrefabInstance tree = cameraTree(ctx);
                    Vector3f turned = Orientation.yawPitchRollOfRotation(tree.placedRotation(), new Vector3f());
                    Camera camera = ctx.mc().gameRenderer.getMainCamera();
                    ctx.log("camera yaw " + camera.getYRot() + " pitch " + camera.getXRot() + ", tree " + turned);
                    return Math.abs(Mth.wrapDegrees(camera.getYRot() - turned.x)) < 0.5f
                            && Math.abs(camera.getXRot() - turned.y) < 0.5f;
                })
                .check("⭐ which the look-at keeps on the victim: the villager is in the middle of the picture", ctx -> {
                    Villager victim = villager(ctx);
                    Camera camera = ctx.mc().gameRenderer.getMainCamera();
                    if (victim == null) {
                        return false;
                    }
                    Vec3 to = victim.getEyePosition()
                            .subtract(camera.getPosition())
                            .normalize();
                    double facing = to.dot(new Vec3(camera.getLookVector()));
                    ctx.log("the victim is " + facing + " along the lens");
                    return facing > 0.98;
                })
                .check("between the bars of its film, the whole of them", ctx -> {
                    float full = CameraView.pictureHeight(FILM, ViewScreen.windowAspect());
                    ctx.log("picture height " + ViewScreen.pictureHeight() + " for " + full + " in a window "
                            + ViewScreen.windowAspect());
                    return full < 1f && Math.abs(ViewScreen.pictureHeight() - full) < 1e-4f;
                })
                .check(
                        "⭐ the window drawn wider than the lens, so the lens's own angle is what shows between them",
                        ctx -> {
                            CameraComponent lens = cameraTree(ctx).root().getComponentInChildren(CameraComponent.class);
                            double drawn = drawnFov();
                            float wanted = CameraView.windowFov(lens.fov, ViewScreen.pictureHeight());
                            ctx.log("drawn at " + drawn + " for a lens of " + lens.fov + ": wanted " + wanted);
                            return Math.abs(drawn - wanted) < 0.05 && drawn > lens.fov + 1.0;
                        })
                .check("⭐ its lens open, and focused on the victim wherever the camera has got to", ctx -> {
                    CameraComponent lens = cameraTree(ctx).root().getComponentInChildren(CameraComponent.class);
                    Villager victim = villager(ctx);
                    double away = victim == null
                            ? -1
                            : victim.getEyePosition().distanceTo(cameraTree(ctx).placedPosition());
                    ctx.log("aperture " + lens.aperture + ", focused at " + lens.focusDistance + ", the victim " + away
                            + " away; the blur drawn at " + DepthOfField.drawnScale());
                    return lens.aperture == SequenceDemo.APERTURE
                            && Math.abs(lens.focusDistance - away) < 0.05
                            && DepthOfField.drawnScale() > 0f;
                })
                .check("⭐ the sequence's own light is lit, and drawn", ctx -> {
                    SequenceTarget target = playing(ctx).target(SequenceDemo.LIGHT);
                    LightComponent light = target == null || target.local() == null
                            ? null
                            : target.local().root().getComponentInChildren(LightComponent.class);
                    if (light == null) {
                        return false;
                    }
                    ctx.log("intensity " + light.intensity + ", colour " + Integer.toHexString(light.color));
                    return light.isDrawn() && Math.abs(light.intensity - 6f) < 0.01f && light.color == 0xFFFFD9A0;
                })
                .check("with the HUD taken away", ctx -> ViewScreen.isHudHidden())
                .check("⭐ and the names over bodies", ctx -> nameShown(ctx, villager(ctx))
                        .isFalse())
                .check("and nothing laid over it yet", ctx -> ViewOverlays.last()
                        .isNothing())
                .check("with the lens the property track keys: pushed in, as far as it is keyed by now", ctx -> {
                    CameraComponent lens = cameraTree(ctx).root().getComponentInChildren(CameraComponent.class);
                    float keyed = 0f;
                    for (SequenceTrack track :
                            playing(ctx).sequence().binding(SequenceDemo.CAMERA).tracks()) {
                        if (track instanceof PropertyTrack property && "fieldOfView".equals(property.property())) {
                            keyed = property.curve().eval(HELD_AT, 0f);
                        }
                    }
                    ctx.log("fov " + lens.fov + ", keyed " + keyed);
                    return keyed > 38f && keyed < 60f && Math.abs(lens.fov - keyed) < 0.05f;
                })
                .check(
                        "from somewhere the player is not",
                        ctx -> ctx.mc().player != null
                                && ctx.mc()
                                                .gameRenderer
                                                .getMainCamera()
                                                .getPosition()
                                                .distanceTo(ctx.mc().player.position())
                                        > 1.0));
        s.screenshot("10_sequence_camera_before_the_blow");
        // movement keys do nothing while a shot has the view, those held down as it began neither
        s.step("the player holds the key that walks, and was walking and jumping as the shot began", ctx -> {
            LocalPlayer player = ctx.mc().player;
            ctx.put(STOOD_AT, player.position());
            ctx.put(TICKS_BEFORE, player.tickCount);
            ctx.mc().options.keyUp.setDown(true);
            player.zza = 1f;
            player.setJumping(true);
        });
        s.timeoutMs(20_000)
                .waitUntil("for a while", ctx -> ctx.mc().player.tickCount >= ctx.<Integer>get(TICKS_BEFORE) + 10);
        s.group(
                "the viewer's own body does not walk off meanwhile",
                g -> g.check("⭐ the key is down and walks them nowhere", ctx -> {
                    Vec3 stood = ctx.get(STOOD_AT);
                    ctx.log("walking " + ctx.mc().player.input.forwardImpulse + ", moved "
                            + ctx.mc().player.position().distanceTo(stood));
                    return ctx.mc().options.keyUp.isDown()
                            && ctx.mc().player.input.forwardImpulse == 0f
                            && ctx.mc().player.position().distanceTo(stood) < 1e-3;
                }));
        s.step("and lets go of it", ctx -> ctx.mc().options.keyUp.setDown(false));
        // nor do they change what is in their hands
        s.server("an item in the viewer's hand", sc -> sc.player()
                .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK, 2)));
        s.timeoutMs(5_000)
                .waitUntil("seen here", ctx -> ctx.mc().player.getMainHandItem().is(Items.STICK));
        reachForAnother(s);
        s.group(
                "their hands hold what they held",
                g -> g.check("⭐ the same slot, nothing dropped, nothing swapped", ctx -> {
                    ctx.log("slot " + ctx.mc().player.getInventory().selected + " "
                            + ctx.mc().player.getMainHandItem() + " / "
                            + ctx.mc().player.getOffhandItem());
                    return !changedHands(ctx);
                }));
        // what carries the body meanwhile (a montage, a push) is this client's to run and the server's to hear of
        s.step("something pushes the viewer's body", ctx -> ctx.mc().player.setDeltaMovement(0.0, 0.0, 0.5));
        s.timeoutMs(5_000).waitUntil("⭐ the server has it where this client moved it", ctx -> {
            LocalPlayer player = ctx.mc().player;
            var server = ctx.mc().getSingleplayerServer();
            var there = server.getPlayerList().getPlayer(player.getUUID());
            double moved = player.position().distanceTo(ctx.<Vec3>get(STOOD_AT));
            return SequenceEye.isHeld() && moved > 0.5 && there.position().distanceTo(player.position()) < 1e-3;
        });
        s.step("remember the camera and the victim, to see what becomes of them", ctx -> {
            ctx.put(CAMERA_TREE, cameraTree(ctx));
            Villager victim = villager(ctx);
            if (victim == null) {
                throw new IllegalStateException("the victim never reached this client");
            }
            ctx.put(VICTIM, victim);
        });

        EsUiTest.esCommand(s, "sequence seek " + SHAKEN_AT);
        held(s, SHAKEN_AT);
        s.group("the blow shakes the view", g -> g.check(
                        "something is laid over it", ctx -> !ViewOverlays.last().isNothing())
                .check("⭐ and the camera is a little off where its tree stands", ctx -> {
                    double off = ctx.mc()
                            .gameRenderer
                            .getMainCamera()
                            .getPosition()
                            .distanceTo(cameraTree(ctx).placedPosition());
                    ctx.log("the camera is " + off + " from its tree");
                    return off > 1e-3 && off < 0.3;
                }));
        EsUiTest.esCommand(s, "sequence seek " + BLENDING_OUT_AT);
        held(s, BLENDING_OUT_AT);
        s.group("the view goes back out to the player's own camera", g -> g.check(
                        "still through the marker, part of the way", ctx -> {
                            ctx.log("weight " + SequenceEye.weight());
                            return SequenceEye.isHeld()
                                    && throughMarker(ctx)
                                    && SequenceEye.weight() > 0.2f
                                    && SequenceEye.weight() < 0.8f;
                        })
                .check("⭐ on the line between the sequence's camera and the player's eyes", SequenceScenario::between));
        s.screenshot("15_blending_out");

        // back before the blow: a seek skips events, and the kill must be played through for the victim to die
        EsUiTest.esCommand(s, "sequence seek " + HELD_AT);
        held(s, HELD_AT);
        EsUiTest.esCommand(s, "sequence resume");
        s.timeoutMs(30_000)
                .waitUntil("the sequence plays out and this client lets go of it", ctx -> playing(ctx) == null)
                .settleMs(300);
        s.group("and the view is the player's again", g -> g.check("nothing holds it", ctx -> !SequenceEye.isHeld())
                .check("the bars are gone", ctx -> ViewScreen.pictureHeight() >= 1f)
                .check("the picture is sharp again", ctx -> DepthOfField.drawnScale() == 0f)
                .check("the HUD is back", ctx -> !ViewScreen.isHudHidden())
                .check("and the names", ctx -> nameShown(ctx, ctx.mc().player).isDefault())
                .check("looked through the player", ctx -> ctx.mc().getCameraEntity() == ctx.mc().player)
                .check(
                        "the way they were looking before",
                        ctx -> ctx.mc().options.getCameraType() == ctx.get(TYPE_BEFORE))
                .check(
                        "the sequence's camera is gone from the level",
                        ctx -> ctx.get(CAMERA_TREE) instanceof PrefabInstance tree && tree.isDestroyed())
                .check(
                        "⭐ and the kill it said was heard: the victim is dead",
                        ctx -> ctx.get(VICTIM) instanceof Villager victim && !victim.isAlive()));
        s.screenshot("20_view_given_back");
        // control: the same key walks once the view is back, or the check during the shot proved nothing
        s.step("the key that walks, held again", ctx -> {
            ctx.put(STOOD_AT, ctx.mc().player.position());
            ctx.mc().options.keyUp.setDown(true);
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ walks the player once the view is theirs", ctx -> ctx.mc().player.input.forwardImpulse > 0f);
        s.step("and is let go of", ctx -> ctx.mc().options.keyUp.setDown(false));
        reachForAnother(s);
        s.group(
                "and their hands are theirs again",
                g -> g.check("⭐ the same keys and the wheel change what they hold", SequenceScenario::changedHands));
        s.step("the slot they had", ctx -> ctx.mc().player.getInventory().selected = ctx.<Integer>get(SLOT_BEFORE));
        s.server("the player put back where they stood, for what comes next", sc -> {
            sc.player().getInventory().clearContent();
            Vec3 stood = sc.get(STOOD_AT);
            sc.player().teleportTo(stood.x, stood.y, stood.z);
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "there",
                        // horizontal only: a body on the ground always falls a little
                        ctx -> ctx.mc().player.position().distanceTo(ctx.<Vec3>get(STOOD_AT)) < 0.05
                                && ctx.mc().player.getDeltaMovement().horizontalDistanceSqr() < 1e-6);

        EsUiTest.esCommand(s, "sequence clip");
        s.timeoutMs(20_000).waitUntil("this client is told of the clip", ctx -> playing(ctx) != null);
        EsUiTest.esCommand(s, "sequence pause");
        EsUiTest.esCommand(s, "sequence seek " + CLIP_AT);
        held(s, CLIP_AT);
        s.group("a camera move plays over the player's own camera", g -> g.check(
                        "nothing takes the view: still through the player",
                        ctx -> !SequenceEye.isHeld() && ctx.mc().getCameraEntity() == ctx.mc().player)
                .check("⭐ the camera is moved off the player's eyes by what the clip keys", ctx -> {
                    // keyed (0, -0.18, 0.4) here, at full weight
                    Vec3 eyes = ctx.mc().player.getEyePosition(1f);
                    Camera camera = ctx.mc().gameRenderer.getMainCamera();
                    Vec3 moved = camera.getPosition().subtract(eyes);
                    double along = moved.dot(ctx.mc().player.getViewVector(1f));
                    ctx.log("moved " + moved + ", " + along + " along the view");
                    return Math.abs(moved.length() - Math.sqrt(0.18 * 0.18 + 0.4 * 0.4)) < 0.03 && along > 0.3;
                })
                .check("leaned as it keys", ctx -> {
                    float roll = ctx.mc().gameRenderer.getMainCamera().getRoll();
                    ctx.log("roll " + roll);
                    return Math.abs(Math.abs(roll) - 7f) < 0.5f;
                })
                .check("and its lens asked for", ctx -> {
                    double drawn = drawnFov();
                    ctx.log("drawn at " + drawn);
                    return Math.abs(drawn - 88.0) < 0.1;
                })
                .check("the HUD stays", ctx -> !ViewScreen.isHudHidden()));
        s.screenshot("30_camera_move_over_the_players_camera");
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000)
                .waitUntil("the clip is over here too", ctx -> playing(ctx) == null)
                .waitUntil("and nothing is laid over the view", ctx -> ViewOverlays.last()
                        .isNothing());

        followedEveryFrame(s);
        effects(s);
        aFrameHeldUp(s);
        throughAnObjectWithNoCamera(s);
        lookedAtWithTheHudKept(s);
        throughPhoton(s);
        fromAScript(s);

        EsUiTest.esCommand(s, "shake 2");
        s.timeoutMs(10_000)
                .waitUntil("⭐ a shake a server asks for reaches this client's view", ctx -> !ViewOverlays.last()
                        .isNothing())
                .waitUntil("and dies away", ctx -> ViewOverlays.last().isNothing());
    }

    private static final String SLOT_BEFORE = "es.sequence_slot_before";

    /** Every way there is to change what is in one's hands with no screen open, one after another. */
    private static void reachForAnother(ScenarioBuilder s) {
        s.step("the viewer swaps hands, drops one, presses another slot's key and turns the wheel", ctx -> {
            ctx.put(SLOT_BEFORE, ctx.mc().player.getInventory().selected);
            Options options = ctx.mc().options;
            KeyMapping.click(options.keySwapOffhand.getKey());
            KeyMapping.click(options.keyDrop.getKey());
            KeyMapping.click(options.keyHotbarSlots[(ctx.<Integer>get(SLOT_BEFORE) + 4) % 9].getKey());
            if (!ClientHooks.onMouseScroll(ctx.mc().mouseHandler, 0.0, -1.0)) {
                ctx.mc().player.getInventory().swapPaint(-1.0);
            }
        });
        s.ticks(4);
    }

    /** Whether the viewer has another slot in hand, or not the two sticks they were given. */
    private static boolean changedHands(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player.getInventory().selected != ctx.<Integer>get(SLOT_BEFORE)
                || player.getMainHandItem().getCount() != 2
                || !player.getOffhandItem().isEmpty();
    }

    private static final String FARTHEST_OFF = "es.sequence_farthest_off";
    private static final String FRAMES_SEEN = "es.sequence_frames_seen";

    /**
     * A body the server moves is drawn where its keys have it on this client's own clock, every frame, as the camera
     * filming it is — not a tick at a time and a few ticks late, as positions from the server arrive (doc 69 §22.3: a
     * villager trailed by 0.3 of a block, one of ours stepped).
     */
    private static void followedEveryFrame(ScenarioBuilder s) {
        EsUiTest.esCommand(s, "sequence demo");
        s.timeoutMs(20_000).waitUntil("a fresh playing, before the lunge", ctx -> {
            SequencePlayer playing = playing(ctx);
            ctx.put(FARTHEST_OFF, 0.0);
            ctx.put(FRAMES_SEEN, 0);
            return playing != null && playing.time() < 1.1f;
        });
        s.timeoutMs(20_000).waitUntil("through the lunge, frame by frame", ctx -> {
            SequencePlayer playing = playing(ctx);
            if (playing == null) {
                return true; // over: the check below says what was seen
            }
            float time = playing.time();
            if (time < 1.2f) {
                return false;
            }
            Entity attacker = playing.entity(SequenceDemo.ATTACKER);
            SequenceBinding binding = playing.sequence().binding(SequenceDemo.ATTACKER);
            TransformTrack keys = null;
            for (SequenceTrack track : binding.tracks()) {
                if (track instanceof TransformTrack transform) {
                    keys = transform;
                }
            }
            if (attacker != null && keys != null) {
                Vector3f at = keys.position().eval(time, new Vector3f());
                Vec3 keyed = playing.origin().toLevel(at.x, at.y, at.z);
                double off = attacker.getPosition(ctx.mc().getTimer().getGameTimeDeltaPartialTick(false))
                        .distanceTo(keyed);
                ctx.put(FARTHEST_OFF, Math.max(ctx.<Double>get(FARTHEST_OFF), off));
                ctx.put(FRAMES_SEEN, ctx.<Integer>get(FRAMES_SEEN) + 1);
            }
            return time > 1.5f;
        });
        s.check("⭐ the attacker drawn on its keys at this client's moment, each frame it lunged", ctx -> {
            double off = ctx.get(FARTHEST_OFF);
            int frames = ctx.get(FRAMES_SEEN);
            ctx.log(frames + " frames, at most " + off + " off its keys");
            return frames >= 4 && off < 0.02;
        });
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000).waitUntil("over here too", ctx -> playing(ctx) == null);
        // what the keys do not say stays the server's: walked here on this clock, turned there by a look-at
        s.server("a villager walked by its keys and turned by a look-at towards a pig off to its side", sc -> {
            ServerLevel level = sc.level();
            Vec3 at = sc.player().position().add(3, 0, 0);
            Villager looker = EntityType.VILLAGER.create(level);
            Pig target = EntityType.PIG.create(level);
            looker.moveTo(at.x, at.y, at.z, 0f, 0f);
            target.moveTo(at.x + 4, at.y, at.z + 1, 0f, 0f);
            looker.setNoAi(true);
            target.setNoAi(true);
            level.addFreshEntity(looker);
            level.addFreshEntity(target);
            Sequences.play(
                            level,
                            Sequence.builder()
                                    .duration(6f)
                                    .role("looker", tracks -> tracks.transform(keys ->
                                                    keys.at(0f, 0f, 0f, 0f).at(6f, 0f, 0f, 1.5f))
                                            .lookAt("target"))
                                    .role("target", tracks -> {})
                                    .build())
                    .bind("looker", looker)
                    .bind("target", target)
                    .origin(at, 0f)
                    .start();
            sc.put(LOOKER, looker.getId());
            sc.put(LOOKED_AT, target.getId());
        });
        s.timeoutMs(20_000).waitUntil("⭐ the villager drawn here faces the way the server turns it", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            Integer id = ctx.get(LOOKER);
            if (server == null || id == null || ctx.mc().level == null) {
                return false;
            }
            Entity here = ctx.mc().level.getEntity(id);
            Entity there = server.overworld().getEntity(id);
            if (here == null || there == null || Math.abs(Mth.wrapDegrees(there.getYRot())) < 30f) {
                return false; // not turned away from where it faced yet
            }
            float apart = Math.abs(Mth.wrapDegrees(here.getYRot() - there.getYRot()));
            ctx.log("faces " + here.getYRot() + " here, " + there.getYRot() + " on the server");
            return apart < 5f;
        });
        s.server("and taken away", sc -> {
            Sequences.stopAll(sc.level());
            for (String key : List.of(LOOKER, LOOKED_AT)) {
                Integer id = sc.get(key);
                Entity body = id == null ? null : sc.level().getEntity(id);
                if (body != null) {
                    body.discard();
                }
            }
        });
    }

    private static final String LOOKER = "es.sequence_looker";
    private static final String LOOKED_AT = "es.sequence_looked_at";

    private static final String LAMP = "lamp";
    private static final String REPLACED = "es.sequence_replaced_effect";

    /** The stretch's effect is put this far above the lamp, which tells it from the burst's. */
    private static final float STRETCH_ABOVE = 3f;

    /** Effects on a slot: a burst fired by playing through its moment, a stretch present while time is inside it. */
    private static void effects(ScenarioBuilder s) {
        s.step("find an emitter of the effect to animate", ctx -> {
            drivenObject = "";
            FX fx = FxPickers.fxOf(SequenceDemo.HIT_EFFECT);
            if (fx != null) {
                for (IFXObject object : fx.getFxData().objects()) {
                    if (object instanceof IParticleEmitter) {
                        drivenObject = object.getName();
                        break;
                    }
                }
            }
            if (drivenObject.isEmpty()) {
                throw new IllegalStateException(SequenceDemo.HIT_EFFECT + " has no emitter to animate");
            }
        });
        s.server("play a sequence with a burst at 1 s and an effect from 2 s to 3 s on a lamp", sc -> {
            // scales the emitter from 1x to 3x over the stretch
            ClipCurve grow = new ClipCurve("", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {1f, 3f});
            Sequence sequence = Sequence.builder()
                    .duration(4f)
                    .light(LAMP, lamp -> lamp.transform(keys -> keys.at(0f, 0f, 1f, 3f))
                            .fx(1f, SequenceDemo.HIT_EFFECT)
                            .fx(FxTrack.Section.of(2f, 1f, SequenceDemo.HIT_EFFECT)
                                    .offset(0f, STRETCH_ABOVE, 0f)
                                    .destroyedAtEnd()
                                    .drives(FxDrive.saveAll(List.of(new FxPropertyDrive(
                                            drivenObject, FxProperties.SCALE, new ClipCurve[] {grow, grow, grow}))))))
                    .build();
            Sequences.play(sc.player().serverLevel(), sequence)
                    .origin(sc.player())
                    .viewers(sc.player())
                    // held from the start: played, it could be past the burst before the first check looks
                    .paused()
                    .start();
        });
        s.timeoutMs(20_000).waitUntil("this client is told of it", ctx -> playing(ctx) != null);
        EsUiTest.esCommand(s, "sequence seek 0.4");
        held(s, 0.4f);
        s.check("nothing on the lamp before the burst's moment", ctx -> effectsOn(ctx)
                .isEmpty());
        EsUiTest.esCommand(s, "sequence resume");
        s.timeoutMs(20_000).waitUntil("⭐ playing through its moment begins the burst, at the lamp", ctx -> {
            SequencePlayer playing = playing(ctx);
            return playing != null && playing.time() < 2f && !effectsOn(ctx).isEmpty() && !stretchShown(ctx);
        });
        EsUiTest.esCommand(s, "sequence pause");
        EsUiTest.esCommand(s, "sequence seek 2.5");
        held(s, 2.5f);
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ held inside the stretch, its effect is there: above the lamp",
                        SequenceScenario::stretchShown);
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ and as old as the stretch is there, though nothing played up to it: half a second", ctx -> {
                            float age = stretchAge(ctx);
                            ctx.log("the stretch's emitter is " + age + " ticks old");
                            return age >= 9f && age <= 11f;
                        })
                .check("⭐ with what the stretch does to it written: grown half-way", ctx -> {
                    float scale = stretchScale(ctx);
                    ctx.log("the stretch's emitter is " + scale + " times its size");
                    return Math.abs(scale - 2f) < 0.05f;
                });
        s.screenshot("40_effect_on_a_slot");
        EsUiTest.esCommand(s, "sequence seek 2.9");
        held(s, 2.9f);
        s.timeoutMs(10_000).waitUntil("⭐ put later in the stretch, it is older and has grown on", ctx -> {
            float age = stretchAge(ctx);
            float scale = stretchScale(ctx);
            ctx.log("the stretch's emitter is " + age + " ticks old, " + scale + " times its size");
            return age >= 17f && age <= 19f && Math.abs(scale - 2.8f) < 0.05f;
        });
        EsUiTest.esCommand(s, "sequence seek 3.5");
        held(s, 3.5f);
        s.timeoutMs(10_000).waitUntil("⭐ jumped out of the stretch, it is gone", ctx -> !stretchShown(ctx));
        EsUiTest.esCommand(s, "sequence seek 2.5");
        held(s, 2.5f);
        s.timeoutMs(10_000).waitUntil("and back in, there again", SequenceScenario::stretchShown);
        s.step("the effect saved again, as its editor does", ctx -> {
            ctx.put(REPLACED, stretch(ctx));
            FXHelper.invalidate(List.of(ResourceLocation.parse(SequenceDemo.HIT_EFFECT)));
        });
        s.timeoutMs(10_000).waitUntil("⭐ held where it is, the stretch shows it as saved, as old as it was", ctx -> {
            PhotonFxInstance now = stretch(ctx);
            float age = stretchAge(ctx);
            return now != null && now != ctx.get(REPLACED) && age >= 9f && age <= 11f;
        });
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000).waitUntil("the sequence is over here too", ctx -> playing(ctx) == null);
    }

    /**
     * A long frame, with the server's once-a-second word of where it is coming in during it: the playback goes on by
     * the time that passed, and no more, and is not put back a second later. Said late in the long frame, it is read
     * before that frame's ticks have run; said early, it is old by the time it is read.
     */
    private static void aFrameHeldUp(ScenarioBuilder s) {
        s.server("play a long, empty sequence", sc -> Sequences.play(
                        sc.player().serverLevel(),
                        Sequence.builder().duration(60f).light(LAMP, lamp -> {}).build())
                .origin(sc.player())
                .start());
        s.timeoutMs(20_000)
                .waitUntil("this client is told of it", ctx -> playing(ctx) != null)
                .settleMs(1_500);
        s.step("watch every frame", ctx -> {
            FRAMES.clear();
            NeoForge.EVENT_BUS.addListener(WATCH);
        });
        s.teardown("no longer watch", ctx -> NeoForge.EVENT_BUS.unregister(WATCH));
        for (int from : new int[] {12, 18}) {
            s.timeoutMs(20_000).waitUntil("hold a frame up from " + from + " ticks past the word", ctx -> {
                if (ctx.mc().getSingleplayerServer().overworld().getGameTime() % 20 != from) {
                    return false;
                }
                try {
                    Thread.sleep(440);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return true;
            });
            s.waitMs(2_200);
        }
        s.check("⭐ the playback kept to the time that passed", ctx -> {
            float worst = 0f;
            float longest = 0f;
            for (int i = 1; i < FRAMES.size(); i++) {
                float passed = (FRAMES.get(i).nanos - FRAMES.get(i - 1).nanos) / 1e9f;
                float played = FRAMES.get(i).time - FRAMES.get(i - 1).time;
                longest = Math.max(longest, passed);
                if (Math.abs(played - passed) > Math.abs(worst)) {
                    worst = played - passed;
                }
            }
            ctx.log(FRAMES.size() + " frames, the longest " + longest + " s, furthest off its time by " + worst + " s");
            return longest > 0.4f && Math.abs(worst) < 0.12f;
        });
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000).waitUntil("the sequence is over here too", ctx -> playing(ctx) == null);
    }

    private record Frame(long nanos, float time) {}

    private static final List<Frame> FRAMES = new ArrayList<>();

    private static final Consumer<RenderFrameEvent.Pre> WATCH = event -> {
        Minecraft minecraft = Minecraft.getInstance();
        List<SequencePlayer> playing = minecraft.level == null ? List.of() : Sequences.playing(minecraft.level);
        if (!playing.isEmpty()) {
            FRAMES.add(new Frame(System.nanoTime(), playing.get(0).time()));
        }
    };

    /**
     * A shot through an object that has no camera on it — a light, here — looks from where the object stands, the way
     * it faces. The way is said from the keys, by Minecraft's own yaw, and not read back from the object: a half turn
     * out is the easy mistake (an object's −Z is its front, a body's +Z is).
     */
    private static void throughAnObjectWithNoCamera(ScenarioBuilder s) {
        s.server("play a shot through a light, turned a quarter from the way the sequence is laid out", sc -> {
            Sequence sequence = Sequence.builder()
                    .duration(4f)
                    .light(
                            LAMP,
                            lamp -> lamp.transform(
                                    keys -> keys.at(0f, 0f, 1.5f, 3f).facing(0f, 90f, 0f)))
                    .cameraCut(shots -> shots.shot(LAMP, 0f, 4f))
                    .build();
            Sequences.play(sc.player().serverLevel(), sequence)
                    .origin(sc.player())
                    .viewers(sc.player())
                    .paused()
                    .start();
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "this client is told of it, and looks through the shot",
                        ctx -> playing(ctx) != null && SequenceEye.isHeld() && throughMarker(ctx))
                .settleMs(300);
        s.group("a shot through an object with no camera on it", g -> g.check(
                        "⭐ looks from where the object stands, not from the level's zero", ctx -> {
                            Vec3 stands = playing(ctx).origin().toLevel(0f, 1.5f, 3f);
                            Vec3 at = ctx.mc().gameRenderer.getMainCamera().getPosition();
                            ctx.log("camera at " + at + ", the light at " + stands);
                            return at.distanceTo(stands) < 0.01;
                        })
                .check("⭐ the way it faces: a quarter round, where the light shines", ctx -> {
                    Vec3 faces =
                            Vec3.directionFromRotation(0f, playing(ctx).origin().yaw() + 90f);
                    Vec3 looks = new Vec3(ctx.mc().gameRenderer.getMainCamera().getLookVector());
                    ctx.log("looking " + looks + ", the light faces " + faces);
                    return looks.dot(faces) > 0.999;
                }));
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000).waitUntil("the sequence is over here too", ctx -> playing(ctx) == null);
    }

    private static final String ANOTHER = "es.sequence_another_body";
    private static final String BARS_BEFORE = "es.sequence_bars_before";

    /** The player from in front, the HUD kept: what floats over bodies is over the others', never over their own. */
    private static void lookedAtWithTheHudKept(ScenarioBuilder s) {
        s.step("bars over every body", ctx -> {
            ctx.put(BARS_BEFORE, List.of(ESClientConfig.worldBars(), ESClientConfig.worldBarsOnEveryBody()));
            ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.ALWAYS);
            ESClientConfig.setWorldBarsOnEveryBody(true);
        });
        s.teardown("the bars as they were", ctx -> {
            if (ctx.get(BARS_BEFORE) instanceof List<?> before) {
                ESClientConfig.setWorldBars((ESClientConfig.WorldBarsMode) before.get(0));
                ESClientConfig.setWorldBarsOnEveryBody((Boolean) before.get(1));
            }
        });
        s.server("a pig beside the player, and a shot of the two of them", sc -> {
            Pig pig = EntityType.PIG.create(sc.level());
            pig.setNoAi(true);
            pig.setPos(sc.player().position().add(1, 0, 0));
            sc.level().addFreshEntity(pig);
            sc.put(ANOTHER, pig.getId());
            Sequence sequence = Sequence.builder()
                    .duration(4f)
                    .light(
                            LAMP,
                            lamp -> lamp.transform(
                                    keys -> keys.at(0f, 0f, 1.5f, 4f).facing(0f, 180f, 0f)))
                    .cameraCut(shots -> shots.shot(LAMP, 0f, 4f).keepHud())
                    .build();
            Sequences.play(sc.player().serverLevel(), sequence)
                    .origin(sc.player())
                    .viewers(sc.player())
                    .paused()
                    .start();
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "this client looks through the shot, the pig here too",
                        ctx -> playing(ctx) != null
                                && SequenceEye.isHeld()
                                && throughMarker(ctx)
                                && ctx.mc().level.getEntity(ctx.<Integer>get(ANOTHER)) != null)
                .settleMs(300);
        s.group("a shot of the player with the HUD kept", g -> g.check(
                        "the HUD stays", ctx -> !ViewScreen.isHudHidden())
                .check("⭐ their name is not over them, the pig's is asked of Minecraft", ctx -> {
                    TriState own = nameShown(ctx, ctx.mc().player);
                    TriState other = nameShown(ctx, ctx.mc().level.getEntity(ctx.<Integer>get(ANOTHER)));
                    ctx.log("the player's " + own + ", the pig's " + other);
                    return own.isFalse() && other.isDefault();
                })
                .check("⭐ nor are bars, which are over the pig", ctx -> {
                    float own = WorldBars.drawnWidth(ctx.mc().player);
                    float other = WorldBars.drawnWidth(ctx.mc().level.getEntity(ctx.<Integer>get(ANOTHER)));
                    ctx.log("the player's " + own + " wide, the pig's " + other);
                    return own == 0f && other > 0f;
                }));
        s.screenshot("45_the_player_looked_at_with_the_hud");
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000).waitUntil("the sequence is over here too", ctx -> playing(ctx) == null);
        s.server(
                "the pig away",
                sc -> sc.level().getEntity(sc.<Integer>get(ANOTHER)).discard());
    }

    /** The demo under Fabulous graphics, where our own blur cannot draw and Photon's is used instead. */
    private static void throughPhoton(ScenarioBuilder s) {
        s.step("draw the level as Fabulous does", ctx -> {
            ctx.put(GRAPHICS_BEFORE, ctx.mc().options.graphicsMode().get());
            ctx.mc().options.graphicsMode().set(GraphicsStatus.FABULOUS);
            ctx.mc().levelRenderer.allChanged();
        });
        s.teardown("draw it as it was", ctx -> {
            GraphicsStatus before = ctx.get(GRAPHICS_BEFORE);
            if (before != null && ctx.mc().options.graphicsMode().get() != before) {
                ctx.mc().options.graphicsMode().set(before);
                ctx.mc().levelRenderer.allChanged();
            }
        });
        EsUiTest.esCommand(s, "sequence demo");
        s.timeoutMs(20_000).waitUntil("this client is told of the playback", ctx -> playing(ctx) != null);
        EsUiTest.esCommand(s, "sequence pause");
        EsUiTest.esCommand(s, "sequence seek " + HELD_AT);
        held(s, HELD_AT);
        s.timeoutMs(10_000).waitUntil("⭐ the blur is drawn, and by Photon's effect", ctx -> {
            ctx.log("fabulous " + Minecraft.useShaderTransparency() + ", through Photon "
                    + DepthOfField.isThroughPhoton() + ", scale " + DepthOfField.drawnScale());
            // Photon must have the effect: asking for a missing one draws nothing, silently
            boolean has = PostEffectStack.resolveEffect(PhotonPostFX.parsePath("depth_of_field")) != null;
            return Minecraft.useShaderTransparency()
                    && DepthOfField.isThroughPhoton()
                    && DepthOfField.drawnScale() > 0f
                    && has;
        });
        s.screenshot("50_depth_of_field_through_photon");
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000).waitUntil("the demo is over here too", ctx -> playing(ctx) == null);
        s.step("and draw the level as before", ctx -> {
            ctx.mc().options.graphicsMode().set(ctx.get(GRAPHICS_BEFORE));
            ctx.mc().levelRenderer.allChanged();
        });
    }

    private static final String GRAPHICS_BEFORE = "es.sequence_graphics_before";

    /** A name of this scenario's own: what the example command builds is the user's to keep. */
    private static final String EXAMPLE_NAME = "UiTestFinisher";

    private static final String EXAMPLE_PREFAB = "es.sequence_example_prefab";
    private static final String DUMMY_ID = "es.sequence_example_dummy";

    /**
     * The example's dummy ({@link SequenceExample}), hit by the player, plays the finisher from its script with the
     * player in the attacker's slot.
     */
    private static void fromAScript(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(500)
                .step(
                        "build the example",
                        ctx -> ctx.put(
                                EXAMPLE_PREFAB,
                                SequenceExample.install(EXAMPLE_NAME)
                                        .prefabRef()
                                        .toString()));
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ the camera move it registers in Java is in the library's registered folder, as a picker"
                                + " names it",
                        ctx -> AssetLookup.listRefs(SequenceResource.INSTANCE).stream()
                                .anyMatch(ref -> ref.getKey().equals(RegistryRefs.pickerRef(SequenceExample.LURCH))));
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the dummy away", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            Integer id = ctx.get(DUMMY_ID);
            if (server != null && id != null) {
                server.execute(() -> server.getAllLevels().forEach(level -> {
                    if (level.getEntity(id) instanceof StudioLivingEntity dummy) {
                        dummy.discard();
                    }
                }));
            }
        });
        s.server("spawn its dummy, alive", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es spawn alive " + sc.get(EXAMPLE_PREFAB)));
        s.timeoutMs(20_000).waitUntil("the dummy is here, and its script is running on the server", ctx -> {
            StudioLivingEntity dummy = dummy(ctx);
            var server = ctx.mc().getSingleplayerServer();
            if (dummy == null || server == null) {
                return false;
            }
            ctx.put(DUMMY_ID, dummy.getId());
            var level = server.getLevel(dummy.level().dimension());
            var serverDummy = level == null ? null : level.getEntity(dummy.getId());
            if (serverDummy == null) {
                return false;
            }
            for (ScriptComponent script :
                    ESEntityRuntime.findAll(serverDummy, ScriptComponent.class, new ArrayList<>())) {
                if (script.runner() != null) {
                    return true;
                }
            }
            return false;
        });
        s.step(
                "the player looking from behind, as one may be when a finisher takes their view",
                ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        // what the server does for a swing that lands
        s.server("the player hits it", sc -> {
            Integer id = sc.get(DUMMY_ID);
            if (sc.level().getEntity(id) instanceof StudioLivingEntity dummy) {
                sc.player().attack(dummy);
            }
        });
        s.timeoutMs(20_000)
                .waitUntil("⭐ its script plays the finisher, and this client is told", ctx -> playing(ctx) != null)
                .waitUntil(
                        "⭐ with the player in the attacker's slot",
                        ctx -> playing(ctx).entity(SequenceDemo.ATTACKER) == ctx.mc().player)
                .waitUntil(
                        "⭐ and the dummy in the victim's",
                        ctx -> playing(ctx).entity(SequenceDemo.VICTIM) instanceof StudioLivingEntity)
                .waitUntil(
                        "⭐ and the player looks through the sequence's own camera",
                        ctx -> SequenceEye.isHeld() && throughMarker(ctx));
        s.settleMs(400).screenshot("60_finisher_played_by_a_script");
        s.step("remember its camera and its light, to see what becomes of them", ctx -> {
            ctx.put(FINISHER_CAMERA, cameraTree(ctx));
            SequenceTarget light = playing(ctx).target(SequenceDemo.LIGHT);
            ctx.put(
                    FINISHER_LIGHT,
                    light == null || light.local() == null
                            ? null
                            : light.local().root().getComponentInChildren(LightComponent.class));
        });
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(20_000)
                .waitUntil("the finisher is over here too", ctx -> playing(ctx) == null)
                .settleMs(300);
        s.group("stopped part of the way through, everything of it on this client is undone", g -> g.check(
                        "nothing holds the view", ctx -> !SequenceEye.isHeld())
                .check("looked through the player", ctx -> ctx.mc().getCameraEntity() == ctx.mc().player)
                .check(
                        "⭐ from behind, as they were looking when it took the view",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK)
                .check("the HUD is back", ctx -> !ViewScreen.isHudHidden())
                .check("the bars are gone", ctx -> ViewScreen.pictureHeight() >= 1f)
                .check("the picture is sharp", ctx -> DepthOfField.drawnScale() == 0f)
                .check("nothing is laid over the view", ctx -> ViewOverlays.last()
                        .isNothing())
                .check("the player's body is their own", ctx -> !Sequences.holds(ctx.mc().player))
                .check(
                        "⭐ its camera is gone from the level",
                        ctx -> ctx.get(FINISHER_CAMERA) instanceof PrefabInstance tree && tree.isDestroyed())
                .check(
                        "⭐ and its light is no longer drawn",
                        ctx -> ctx.get(FINISHER_LIGHT) instanceof LightComponent light && !light.isDrawn()));
        s.step("in first person again", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.server("and the dummy is taken away", sc -> {
            Integer id = sc.get(DUMMY_ID);
            if (sc.level().getEntity(id) instanceof StudioLivingEntity dummy) {
                dummy.discard();
            }
        });
        s.timeoutMs(20_000).waitUntil("here too", ctx -> dummy(ctx) == null);
    }

    @Nullable
    private static StudioLivingEntity dummy(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity dummy) {
                return dummy;
            }
        }
        return null;
    }

    private static List<PhotonFxInstance> effectsOn(TestContext ctx) {
        SequencePlayer playing = playing(ctx);
        SequenceTarget target = playing == null ? null : playing.target(LAMP);
        PrefabInstance tree = target == null ? null : target.local();
        LivePhotonFx live = tree == null ? null : LivePhotonFx.existing(tree);
        return live == null
                ? List.of()
                : live.all().stream().filter(PhotonFxInstance::isAlive).toList();
    }

    private static boolean stretchShown(TestContext ctx) {
        return stretch(ctx) != null;
    }

    /** Told from the burst by its height above the lamp. */
    @Nullable
    private static PhotonFxInstance stretch(TestContext ctx) {
        SequencePlayer playing = playing(ctx);
        SequenceTarget target = playing == null ? null : playing.target(LAMP);
        PrefabInstance tree = target == null ? null : target.local();
        if (tree == null) {
            return null;
        }
        Vector3f at = new Vector3f();
        for (PhotonFxInstance effect : effectsOn(ctx)) {
            if (effect.rootPosition(at) && Math.abs(at.y - (tree.placedPosition().y + STRETCH_ABOVE)) < 0.3) {
                return effect;
            }
        }
        return null;
    }

    /** The emitter the stretch animates. Set by a client step, read by a server step, hence volatile. */
    private static volatile String drivenObject = "";

    /** Age in ticks of the stretch's animated emitter; -1 for none. */
    private static float stretchAge(TestContext ctx) {
        PhotonFxInstance effect = stretch(ctx);
        return effect != null && effect.object(drivenObject) instanceof IParticleEmitter emitter
                ? emitter.getAge()
                : -1f;
    }

    /** Local x scale of the stretch's animated emitter; -1 for none. */
    private static float stretchScale(TestContext ctx) {
        PhotonFxInstance effect = stretch(ctx);
        IFXObject object = effect == null ? null : effect.object(drivenObject);
        return object == null ? -1f : object.transform().localScale().x;
    }

    /**
     * The vertical fov the level was last drawn at, read back from the projection ({@code GameRenderer.getFov} is
     * private). Assumes a window wider than it is high, as the harness's is.
     */
    private static double drawnFov() {
        return Math.toDegrees(2.0 * Math.atan(0.5 / ESViewMetrics.screenMultiple()));
    }

    private static void held(ScenarioBuilder s, float at) {
        s.timeoutMs(20_000)
                .waitUntil("the client follows the server to " + at + " s and holds", ctx -> {
                    SequencePlayer playing = playing(ctx);
                    return playing != null
                            && playing.status() == SequencePlayer.Status.PAUSED
                            && Math.abs(playing.time() - at) < 1e-3f;
                })
                .settleMs(400);
    }

    /** What is made of a body's name tag now, asked for as its renderer asks. */
    private static TriState nameShown(TestContext ctx, Entity body) {
        RenderNameTagEvent asked = new RenderNameTagEvent(
                body,
                body.getDisplayName(),
                ctx.mc().getEntityRenderDispatcher().getRenderer(body),
                new PoseStack(),
                ctx.mc().renderBuffers().bufferSource(),
                LightTexture.FULL_BRIGHT,
                1f);
        NeoForge.EVENT_BUS.post(asked);
        return asked.canRender();
    }

    /** The view is on the line from the player's eyes to the sequence's camera, at neither end. */
    private static boolean between(TestContext ctx) {
        Vec3 eyes = ctx.mc().player.getEyePosition(1f);
        Vec3 tree = cameraTree(ctx).placedPosition();
        Vec3 at = ctx.mc().gameRenderer.getMainCamera().getPosition();
        double fromEyes = at.distanceTo(eyes);
        double fromTree = at.distanceTo(tree);
        double whole = eyes.distanceTo(tree);
        ctx.log("camera " + fromEyes + " from the eyes, " + fromTree + " from the tree, which are " + whole + " apart");
        return fromEyes > 0.3 && fromTree > 0.3 && Math.abs(fromEyes + fromTree - whole) < 0.02;
    }

    @Nullable
    private static SequencePlayer playing(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        List<SequencePlayer> playing = Sequences.playing(ctx.mc().level);
        return playing.isEmpty() ? null : playing.get(0);
    }

    private static boolean throughMarker(TestContext ctx) {
        return ctx.mc().getCameraEntity() instanceof Marker;
    }

    @Nullable
    private static PrefabInstance cameraTreeOrNull(TestContext ctx) {
        SequencePlayer playing = playing(ctx);
        SequenceTarget target = playing == null ? null : playing.target(SequenceDemo.CAMERA);
        return target == null ? null : target.local();
    }

    private static PrefabInstance cameraTree(TestContext ctx) {
        PrefabInstance tree = cameraTreeOrNull(ctx);
        if (tree == null) {
            throw new IllegalStateException("the sequence has no camera on this client");
        }
        return tree;
    }

    /** The playback's victim, or before there is one, the only villager. */
    @Nullable
    private static Villager villager(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        SequencePlayer playing = playing(ctx);
        if (playing != null && playing.entity(SequenceDemo.VICTIM) instanceof Villager victim) {
            return victim;
        }
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof Villager villager) {
                return villager;
            }
        }
        return null;
    }
}
