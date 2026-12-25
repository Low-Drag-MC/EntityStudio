package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.client.runtime.ESMountRenderer;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.runtime.camera.CameraAnchor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.VanillaHands;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * The body the player looks out of (doc 67 §6.3–§6.4): what a prefab shows of itself in first person, and how.
 *
 * <p>The example character is worn as the player's body ({@code replace}), and its mesh's first-person setting is
 * walked through every choice. What is measured is what reaches the screen, by snapshots either side of a change — the
 * colours depend on the lighting, so whether pixels moved is the question — and, where a change cannot show on screen
 * reliably, the state the drawing reads: whether the body counts as drawn, which pass each draw was in, the bone
 * matrices of a hidden head.
 */
@LDLRegisterClient(
        name = "es_first_person",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FirstPersonScenario implements UIScenario {

    private static final String SOURCE = "mc_man";
    private static final String NAME = "FirstPersonCharacter";
    private static final String MOUNT = "body";

    private static final String PREFAB = "es.fp_prefab";
    private static final String HIDDEN_DOWN = "es.fp_hidden_down";
    private static final String WITH_HANDS = "es.fp_with_hands";
    private static final String WITHOUT_HANDS = "es.fp_without_hands";
    private static final String CAMERA = "es.fp_camera";
    private static final String BEHIND = "es.fp_behind";

    /** Looking at the feet: what the body shows below the eyes, if it shows anything. */
    private static final float DOWN = 70f;

    /**
     * How many pixels a change has to move to count: a pair of legs or Minecraft's arm is thousands at this window,
     * an idle sway a handful.
     */
    private static final int SEEN = 1500;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the example character", ctx -> {
            CharacterExample.Installed built = CharacterExample.install(SOURCE, ClipSet.MC_MAN, NAME, true);
            ctx.put(PREFAB, built.prefabRef());
            ctx.log("prefab " + built.prefabRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.SURVIVAL)
                // the hands empty and nothing lying about: what the frames are compared on is the body and the hands
                .server("stand the player on the ground, level, empty-handed, and wear the character", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                    player.getInventory().clearContent();
                    sc.level()
                            .getEntitiesOfClass(
                                    ItemEntity.class, player.getBoundingBox().inflate(64))
                            .forEach(Entity::discard);
                    ResourceLocation prefab = sc.get(PREFAB);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es mount @s " + MOUNT + " " + prefab + " replace");
                })
                .timeoutMs(15_000)
                .waitUntil("the body reaches this client", ctx -> body(ctx) != null)
                .step("look out of it", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON))
                // The harness hides the GUI, and with it Minecraft draws no hands — nor the first-person layer, which
                // is drawn where the hands are and follows their rule (F1 takes both away)
                .step("show the GUI, as a player has it, with no toast sliding over it", ctx -> {
                    ctx.mc().options.hideGui = false;
                    ctx.mc().getTutorial().setStep(TutorialSteps.NONE);
                    ctx.mc().getToasts().clear();
                })
                .settleMs(800);
        s.teardown("hide it again for everybody else", ctx -> ctx.mc().options.hideGui = true);

        s.group("as it was: nothing of the body in first person", g -> {
            g.check(
                    "nothing is set to be drawn from inside",
                    ctx -> !FirstPersonBody.drawsInLevel()
                            && !ESMountRenderer.drawsAnyIn(studio(ctx), PerspectivePass.FIRST_PERSON_LAYER));
            g.check("so it is not drawn", ctx -> !runtime(ctx).drawnRecently());
            look(g, DOWN);
            g.settleMs(400).step("remember the ground below", ctx -> ctx.put(HIDDEN_DOWN, EsUiTest.screenSnapshot()));
            g.screenshot("fp_00_hidden_down");
        });

        // the same body seen from inside wants its head gone, or the camera is inside it: collapsed in first
        // person, and only there. Before the body is shown from inside, for that reason.
        s.group("a head hidden in first person is collapsed there and nowhere else", g -> {
            g.step("hide the head bone in first person", ctx -> {
                SkinnedMeshRendererComponent mesh = mesh(ctx);
                ESObject head = head(ctx);
                ctx.require("the character has a skinned mesh and a head bone", mesh != null && head != null);
                ctx.log("head bone " + head.name());
                mesh.hiddenInFirstPerson().add(new ESObjectRef(head));
            });
            g.check("its joints shrink to a point in first person", ctx -> {
                int head = headJoint(ctx);
                Matrix4f inside = mesh(ctx).boneMatrices(true)[head];
                ctx.log("head joint " + head + " inside " + inside);
                return head >= 0 && Math.abs(inside.determinant3x3()) < 1e-6f;
            });
            g.check("and keep their size outside it", ctx -> {
                Matrix4f outside = mesh(ctx).boneMatrices(false)[headJoint(ctx)];
                return Math.abs(outside.determinant3x3()) > 1e-6f;
            });
            g.check("and the joints that are not the head keep theirs inside it", ctx -> {
                Matrix4f[] inside = mesh(ctx).boneMatrices(true);
                int kept = 0;
                for (Matrix4f joint : inside) {
                    if (Math.abs(joint.determinant3x3()) > 1e-6f) {
                        kept++;
                    }
                }
                ctx.log(kept + " of " + inside.length + " joints keep their size");
                return kept > inside.length / 2;
            });
        });

        s.group("World: the body in the level, seen from inside", g -> {
            g.step("set the mesh to World", ctx -> firstPerson(ctx, FirstPersonRender.WORLD));
            g.settleMs(400)
                    .check("Minecraft draws the body it is looking out of", ctx -> FirstPersonBody.drawsInLevel());
            g.check("it is drawn, so it animates", ctx -> runtime(ctx).drawnRecently());
            g.check("the body below the eyes is in the picture", ctx -> moved(ctx, HIDDEN_DOWN) > SEEN);
            g.screenshot("fp_01_world_down");
            g.step(
                    "hide the mesh, as an invisible player's is",
                    ctx -> mesh(ctx).owner().setVisible(false));
            g.settleMs(400)
                    .check("the body still runs, or nothing on it could show the mesh again", ctx -> runtime(ctx)
                            .drawnRecently())
                    .step("show it again", ctx -> mesh(ctx).owner().setVisible(true));
        });

        s.group("First-person layer: the body over everything, at its own field of view", g -> {
            g.step("set the mesh to the layer", ctx -> firstPerson(ctx, FirstPersonRender.LAYER));
            g.settleMs(400)
                    .check("not drawn in the level any more", ctx -> !FirstPersonBody.drawsInLevel())
                    .check(
                            "but in the hands' pass",
                            ctx -> ESMountRenderer.drawsAnyIn(studio(ctx), PerspectivePass.FIRST_PERSON_LAYER))
                    .check("and so still counts as drawn", ctx -> runtime(ctx).drawnRecently())
                    .check("and the body is in the picture", ctx -> moved(ctx, HIDDEN_DOWN) > SEEN);
            g.screenshot("fp_02_layer_down");
            look(g, 0f);
            g.settleMs(300).screenshot("fp_03_layer_ahead");
            // asleep, Minecraft draws the body it looks out of as anybody's, and so must we, or it vanishes
            g.check("asleep, it is drawn as everybody sees it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                boolean awake = FirstPersonBody.passFor(player) == PerspectivePass.FIRST_PERSON_WORLD;
                player.setSleepingPos(player.blockPosition());
                try {
                    return awake && FirstPersonBody.passFor(player) == PerspectivePass.THIRD_PERSON;
                } finally {
                    player.clearSleepingPos();
                }
            });
        });

        // Minecraft's own arm with an empty hand, which the camera keeps, thins to the items, or drops
        s.group("Minecraft's hands are the camera's to keep", g -> {
            g.step("hide the body again, and give it a camera for both perspectives", ctx -> {
                firstPerson(ctx, FirstPersonRender.HIDE);
                ESObject eyes = new ESObject("Eyes");
                root(ctx).addChild(eyes);
                CameraComponent camera = eyes.addComponent(new CameraComponent());
                ctx.put(CAMERA, camera);
            });
            g.settleMs(400).check("that camera places the frame", ctx -> ESCameraDriver.placedCamera() == camera(ctx));
            g.step("remember the arm", ctx -> ctx.put(WITH_HANDS, EsUiTest.screenSnapshot()));
            g.screenshot("fp_04_vanilla_hands");
            g.step("none of Minecraft's hands", ctx -> camera(ctx).vanillaHands = VanillaHands.NONE);
            g.settleMs(300).check("the arm is gone", ctx -> {
                int[] now = EsUiTest.screenSnapshot();
                ctx.put(WITHOUT_HANDS, now);
                return moved(ctx, WITH_HANDS, now) > SEEN;
            });
            g.step("the items alone", ctx -> camera(ctx).vanillaHands = VanillaHands.ITEMS_ONLY);
            g.settleMs(300).check("an empty hand shows no arm either", ctx -> {
                int moved = moved(ctx, WITHOUT_HANDS);
                ctx.log(moved + " pixels from the picture with no hands");
                return moved < SEEN / 4;
            });
            g.step("and back to the whole of them", ctx -> camera(ctx).vanillaHands = VanillaHands.HANDS_AND_ITEMS);
        });

        s.group("behind the body it is the body as everybody sees it", g -> {
            g.step("set the mesh to the layer, and step back", ctx -> {
                firstPerson(ctx, FirstPersonRender.LAYER);
                ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            g.settleMs(400)
                    .check(
                            "drawn as third person",
                            ctx -> FirstPersonBody.passFor(ctx.mc().player) == PerspectivePass.THIRD_PERSON)
                    .check("and drawn", ctx -> runtime(ctx).drawnRecently());
            g.step("remember it from behind", ctx -> ctx.put(BEHIND, EsUiTest.screenSnapshot()));
            g.screenshot("fp_05_behind");
            g.step(
                    "hide it in third person: what only the inside shows",
                    ctx -> mesh(ctx).perspectiveSettings().thirdPerson = ThirdPersonRender.HIDE);
            g.settleMs(400).check("is not in the picture behind it", ctx -> moved(ctx, BEHIND) > SEEN);
            g.step("draw it again", ctx -> mesh(ctx).perspectiveSettings().thirdPerson = ThirdPersonRender.DRAW);
            look(g, 0f);
        });

        // a camera with no arm under a bone: anchored to the eyes, the bone's whole height above the feet is added
        // to Minecraft's eyes; anchored to its object, it is where the bone is
        s.group("a first-person camera on the head bone sits in the head", g -> {
            g.step("swap the camera for one on the head bone, for first person, anchored to its object", ctx -> {
                camera(ctx).owner().removeComponent(camera(ctx));
                ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
                ESObject onHead = new ESObject("HeadCamera");
                head(ctx).addChild(onHead);
                CameraComponent camera = onHead.addComponent(new CameraComponent());
                camera.perspective = PerspectiveFilter.FIRST_PERSON;
                camera.anchor = CameraAnchor.OBJECT;
                ctx.put(CAMERA, camera);
            });
            g.settleMs(300).check("that camera places the frame", ctx -> ESCameraDriver.placedCamera() == camera(ctx));
            g.check("by Minecraft's eyes, inside the head", ctx -> fromEyes(ctx) < 0.4);
            g.step("anchor it to the eyes instead", ctx -> camera(ctx).anchor = CameraAnchor.EYES);
            g.settleMs(300).check("the head's height is added on top of them", ctx -> fromEyes(ctx) > 1.0);
            g.step("take it off", ctx -> camera(ctx).owner().removeComponent(camera(ctx)));
        });

        s.teardownServer("take the body off", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    // ---- the body ----

    private static void look(ScenarioBuilder g, float pitch) {
        g.step("look " + (pitch > 0f ? "down" : "ahead"), ctx -> {
            LocalPlayer player = ctx.mc().player;
            player.setXRot(pitch);
            player.xRotO = pitch;
        });
    }

    @Nullable
    private static PrefabInstance body(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        return runtime == null ? null : runtime.instance(MOUNT);
    }

    private static ESEntityRuntime runtime(TestContext ctx) {
        return ESEntityRuntime.of(ctx.mc().player);
    }

    private static IESEntity studio(TestContext ctx) {
        return (IESEntity) ctx.mc().player;
    }

    private static ESObject root(TestContext ctx) {
        return body(ctx).root();
    }

    private static CameraComponent camera(TestContext ctx) {
        return ctx.get(CAMERA);
    }

    @Nullable
    private static SkinnedMeshRendererComponent mesh(TestContext ctx) {
        return root(ctx).getComponentInChildren(SkinnedMeshRendererComponent.class);
    }

    /** The body's own first-person setting, on its mesh, the one renderer it has. */
    private static void firstPerson(TestContext ctx, FirstPersonRender render) {
        SkinnedMeshRendererComponent mesh = mesh(ctx);
        ctx.require("the character has a skinned mesh", mesh != null);
        mesh.perspectiveSettings().firstPerson = render;
    }

    /** The character's head bone: the object a joint is bound to, named head. */
    @Nullable
    private static ESObject head(TestContext ctx) {
        List<ESObject> found = new ArrayList<>();
        root(ctx).forEachInSubtree(object -> {
            if (object.name().toLowerCase(Locale.ROOT).equals("head")) {
                found.add(object);
            }
        });
        return found.isEmpty() ? null : found.getFirst();
    }

    /** Which of the mesh's joints the head bone drives, or -1. */
    private static int headJoint(TestContext ctx) {
        ESObjectRef[] bones = mesh(ctx).bones();
        ESObject head = head(ctx);
        for (int i = 0; i < bones.length; i++) {
            if (bones[i] != null && bones[i].resolve(root(ctx)) == head) {
                return i;
            }
        }
        return -1;
    }

    /** How far the frame's camera is from the player's eyes, standing still. */
    private static double fromEyes(TestContext ctx) {
        Vec3 camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
        double distance = camera.distanceTo(ctx.mc().player.getEyePosition());
        ctx.log(String.format(Locale.ROOT, "camera %s, %.3f from the eyes", camera, distance));
        return distance;
    }

    private static int moved(TestContext ctx, String before) {
        return moved(ctx, before, EsUiTest.screenSnapshot());
    }

    private static int moved(TestContext ctx, String before, int[] now) {
        int differing = EsUiTest.pixelsDiffering(ctx.get(before), now, 24);
        ctx.log(differing + " pixels moved from " + before);
        return differing;
    }
}
