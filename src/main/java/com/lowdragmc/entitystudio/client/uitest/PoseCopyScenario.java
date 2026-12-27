package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.uitest.PoseCopyChecks.Frame;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.runtime.animation.PoseCopy;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerMaterials;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXData;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.fx.timeline.Timeline;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.data.model.PhotonMesh;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleRendererSetting;
import com.lowdragmc.photon.gui.editor.FXProject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * An afterimage of the built-in player (doc 95): a Play Effect on a swing, played while the body walks, copies the
 * body's pose into a model emitter of its effect, and the copy is the body as it was drawn, vertex for vertex, standing
 * where the body stood; and it stays as it was while the body walks on. The Java call the script node makes does the
 * same mid-swing: from the body's own bones, or from a pose locator answering the same bones in the level; right way
 * out under an emitter that mirrors; and with exactly the armour the body has on. The effect's pickers name its
 * emitter as its author did.
 *
 * <p>What is expected is worked out here ({@link PoseCopyChecks}): each vertex skinned from the mesh's own data and the
 * bones the body drew with, of the sections a player wearing what this one wears draws (its skin, and an armour slot
 * only with armour in it, by the slot names of the model file), put in the world through the effect's emitter as a
 * particle at its origin is drawn.
 */
@LDLRegisterClient(
        name = "es_pose_copy",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PoseCopyScenario implements UIScenario {

    /** Written into the run's own library for the scenario. */
    private static final String FX_ID = "es:es_uitest_pose_ghost";

    static final String GHOST = "Frozen pose";
    private static final String RECORDER = "es.pc_recorder";
    private static final String FIRED = "es.pc_fired";
    private static final String HELD = "es.pc_held";
    private static final String COUNT = "es.pc_count";
    private static final String SWING = "swing_right";
    /** Off the body and turned, so a copy laid out without the emitter's frame would land beside it. */
    private static final Vector3f OFFSET = new Vector3f(0.6f, 0.2f, 0.4f);

    private static final Vector3f ROTATION = new Vector3f(0f, 90f, 0f);
    /** The armour slots of the model file, by the slot of the wearer's they draw. */
    private static final Map<EquipmentSlot, String> ARMOR_SLOTS = Map.of(
            EquipmentSlot.HEAD, "armor_head",
            EquipmentSlot.CHEST, "armor_chest",
            EquipmentSlot.LEGS, "armor_legs",
            EquipmentSlot.FEET, "armor_feet");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "player", "fx")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.step("write a ghost effect: one emitter drawing a model, its particle unmoving at the origin", ctx -> {
            writeGhostEffect(ghostFile());
            FXHelper.invalidate(List.of(ResourceLocation.parse(FX_ID)));
        });
        EsUiTest.untilFound(s, effectAsset(FX_ID));
        s.step("it is there, and what is in it", ctx -> {
            ctx.require("the effect loads", FxPickers.fxOf(FX_ID) != null);
            // by the name it was given, which a playing effect is searched by, and not by its type's
            ctx.require(
                    "the picker offers its model emitter, got " + FxPickers.modelEmitterNames(FX_ID),
                    FxPickers.modelEmitterNames(FX_ID).equals(List.of(GHOST)));
            ctx.require(
                    "and the object picker it, got " + FxPickers.objectNames(FX_ID),
                    FxPickers.objectNames(FX_ID).equals(List.of(GHOST)));
            String typeName =
                    FxPickers.fxOf(FX_ID).getFxData().objects().getFirst().name();
            ctx.require(
                    "its properties are found by that name, and not by its type's, " + typeName,
                    !typeName.equals(GHOST)
                            && FxPropertyTypes.authored(FX_ID, GHOST) != null
                            && FxPropertyTypes.authored(FX_ID, typeName) == null);
        });
        s.server("stand level, wear the built-in player, nothing on", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            takeOffArmor(sc);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
        });
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(15_000)
                .waitUntil(
                        "the body is drawn, posed, with nothing on",
                        ctx -> body(ctx) != null
                                && !Frame.of(body(ctx), origin(ctx), 1f).bones().isEmpty()
                                && worn(ctx.mc().player).size() == 2);
        s.settleMs(300);
        s.step("what this expects of the body holds: no cape and no elytra", ctx -> {
            LocalPlayer player = ctx.mc().player;
            ctx.require("no cape", player.getSkin().capeTexture() == null);
            ctx.require(
                    "nothing in the chest slot",
                    player.getItemBySlot(EquipmentSlot.CHEST).isEmpty());
        });

        s.step("walk on", ctx -> HeldKeys.forward(ctx.mc().player));
        s.waitMs(900);
        s.check("it walks, its legs moving under the swing to come", ctx -> {
            LocalPlayer player = ctx.mc().player;
            double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
            ctx.log(String.format(Locale.ROOT, "%.3f blocks a tick", speed));
            return speed > 0.05;
        });

        s.step("swing while walking, its Play Effect copying the pose into the ghost", ctx -> {
            ctx.put(RECORDER, new ArrayList<Frame>());
            sample(ctx);
            ctx.require("no ghost yet", ghost(ctx) == null);
            blueprint(ctx).montages().play(swing(), "", 1f, 0f, true);
        });
        s.timeoutMs(5_000).waitUntil("the effect starts, the body recorded frame by frame", ctx -> {
            sample(ctx);
            PhotonMesh mesh = PoseCopyChecks.meshOf(ghostEmitter(ghost(ctx)));
            if (mesh == null || mesh.isEmpty()) {
                return false;
            }
            ctx.put(FIRED, mesh);
            return true;
        });
        s.check("⭐ the ghost wears the body as it was drawn as the swing fired it", ctx -> {
            PhotonMesh fired = ctx.get(FIRED);
            ParticleEmitter emitter = ghostEmitter(ghost(ctx));
            List<Frame> frames = ctx.get(RECORDER);
            int best = -1;
            float bestOff = Float.POSITIVE_INFINITY;
            StringBuilder said = new StringBuilder();
            for (int back = 0; back < frames.size(); back++) {
                Frame frame = frames.get(frames.size() - 1 - back);
                float off = PoseCopyChecks.furthest(
                        PoseCopyChecks.inWorld(fired, PoseCopyChecks.drawnBy(emitter, frame.origin())),
                        PoseCopyChecks.expected(frame, body(ctx), wearing(ctx.mc().player)));
                said.append(String.format(Locale.ROOT, " %d back: %.5f", back, off));
                if (off < bestOff) {
                    bestOff = off;
                    best = back;
                }
            }
            Frame matched = best < 0 ? null : frames.get(frames.size() - 1 - best);
            float moved = 0f;
            for (Frame other : frames) {
                moved = matched == null ? 0f : Math.max(moved, matched.furthestFrom(other));
            }
            ctx.log(fired.vertexCount() + " vertices; the copy against each frame recorded:" + said
                    + String.format(Locale.ROOT, "; the body moved up to %.3f between them", moved));
            // control: the body moves from frame to frame, so matching one frame says which
            return best >= 0 && best <= 2 && bestOff <= 0.03f && moved > 0.02f;
        });

        s.waitMs(150);
        s.check("⭐ a copy taken now, mid-swing, through the Java call is the body as drawn now", ctx -> {
            PhotonFxInstance ghost = ghost(ctx);
            Frame now = Frame.of(body(ctx), origin(ctx), ClientFrames.partialTicks());
            long started = System.nanoTime();
            PoseCopy copy = ghost == null ? null : ghost.copyPose(GHOST, body(ctx), null);
            long took = System.nanoTime() - started;
            if (copy == null) {
                ctx.log("no copy: ghost " + ghost);
                return false;
            }
            ctx.log(String.format(Locale.ROOT, "copied %d vertices in %.2f ms", copy.vertexCount(), took / 1e6));
            ctx.put(COUNT, copy.vertexCount());
            return matches(ctx, now, wearing(ctx.mc().player), 2e-3f) && drawsWhatWasReturned(ctx, copy);
        });
        s.check("⭐ a copy asked for while poses are still being worked out waits for them", ctx -> {
            AtomicInteger finished = new AtomicInteger();
            List<ESComponent> slow = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                slow.add(new ESComponent() {
                    @Override
                    public String type() {
                        return "es_uitest_slow_evaluation";
                    }

                    @Override
                    public void evaluateFrame() {
                        try {
                            Thread.sleep(2);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        finished.incrementAndGet();
                    }
                });
            }
            int slices = ESAnimParallel.submit(slow);
            int whenAsked = finished.get();
            PoseCopy copy = ghost(ctx).copyPose(GHOST, body(ctx), null);
            int whenCopied = finished.get();
            ESAnimParallel.await();
            ctx.log("on " + slices + " workers: " + whenAsked + " of " + slow.size() + " done when the copy was asked "
                    + "for, " + whenCopied + " when it was made");
            // control: the work did go to the workers and was not done when the copy was asked for
            return slices > 1 && whenAsked < slow.size() && whenCopied == slow.size() && copy != null;
        });
        s.step("time a copy, warmed up", ctx -> {
            ESObject body = body(ctx);
            long[] took = new long[40];
            for (int i = 0; i < took.length; i++) {
                long started = System.nanoTime();
                PoseCopy.of(body, new Matrix4f());
                took[i] = System.nanoTime() - started;
            }
            Arrays.sort(took);
            ctx.log(String.format(
                    Locale.ROOT,
                    "a copy of the body: median %.3f ms, slowest %.3f ms of %d",
                    took[took.length / 2] / 1e6,
                    took[took.length - 1] / 1e6,
                    took.length));
        });
        s.check("⭐ from a locator answering the same bones in the level, the same copy", ctx -> {
            PhotonFxInstance ghost = ghost(ctx);
            ESObject body = body(ctx);
            PoseCopy own = ghost.copyPose(GHOST, body, null);
            PoseCopy located = ghost.copyPose(GHOST, body, new PoseBoneLocator(blueprint(ctx)));
            float off = located == null ? Float.POSITIVE_INFINITY : furthest(own.positions(), located.positions());
            // control: the tree stands far from the level's zero, so taking the level's matrices for the tree's
            // would put the copy that far off
            Vector3f treeAt = body.tree()
                    .hostToWorld(new Matrix4f(), ClientFrames.partialTicks())
                    .getTranslation(new Vector3f());
            ctx.log(String.format(
                    Locale.ROOT, "%.6f apart; the tree stands %.1f from the level's zero", off, treeAt.length()));
            return off < 1e-3f && treeAt.length() > 1f;
        });
        s.check("⭐ under an emitter that mirrors, the copy is still right way out, and on the body", ctx -> {
            ParticleEmitter emitter = ghostEmitter(ghost(ctx));
            PhotonMesh plain = PoseCopyChecks.meshOf(emitter);
            float plainFacing = PoseCopyChecks.frontFacing(plain, PoseCopyChecks.drawnBy(emitter, origin(ctx)));
            emitter.transform().localScale(new Vector3f(-1f, 1f, 1f));
            try {
                Frame now = Frame.of(body(ctx), origin(ctx), ClientFrames.partialTicks());
                ghost(ctx).copyPose(GHOST, body(ctx), null);
                PhotonMesh mirrored = PoseCopyChecks.meshOf(emitter);
                float facing = PoseCopyChecks.frontFacing(mirrored, PoseCopyChecks.drawnBy(emitter, origin(ctx)));
                ctx.log(String.format(
                        Locale.ROOT,
                        "right way out: %.3f plain (control), %.3f mirrored (the emitter's scale %s)",
                        plainFacing,
                        facing,
                        emitter.getSimSpaceScale()));
                // Not every triangle of the model agrees with its first corner's normal (a share of es:player's do
                // not), so the measure is the plain copy's own: inside out, the mirrored one would score the rest
                return plainFacing > 0.8f
                        && emitter.getSimSpaceScale().x < 0f
                        && Math.abs(facing - plainFacing) < 0.01f
                        && matches(ctx, now, wearing(ctx.mc().player), 2e-3f);
            } finally {
                emitter.transform().localScale(new Vector3f(1f, 1f, 1f));
                ghost(ctx).copyPose(GHOST, body(ctx), null);
            }
        });

        s.server(
                "put a chestplate on",
                sc -> command(sc, "item replace entity @s armor.chest with minecraft:iron_chestplate"));
        s.timeoutMs(5_000).waitUntil("the client has it on", ctx -> !ctx.mc()
                .player
                .getItemBySlot(EquipmentSlot.CHEST)
                .isEmpty());
        s.settleMs(200);
        s.check("⭐ the copy has the chestplate on, and had no armour without it", ctx -> {
            Frame now = Frame.of(body(ctx), origin(ctx), ClientFrames.partialTicks());
            PoseCopy copy = ghost(ctx).copyPose(GHOST, body(ctx), null);
            Set<String> slots = worn(ctx.mc().player);
            Set<String> bare = new HashSet<>(slots);
            bare.remove(ARMOR_SLOTS.get(EquipmentSlot.CHEST));
            int chest = PoseCopyChecks.expected(now, body(ctx), wearing(slots)).size()
                    - PoseCopyChecks.expected(now, body(ctx), wearing(bare)).size();
            int before = ctx.get(COUNT);
            ctx.log(copy.vertexCount() + " vertices with the chestplate, " + before + " without; the chestplate's "
                    + "sections have " + chest + "; worn " + slots);
            // control: the model has chestplate sections, so a copy that took every section would have had them
            // before it was put on
            return slots.contains(ARMOR_SLOTS.get(EquipmentSlot.CHEST))
                    && chest > 0
                    && copy.vertexCount() == before + chest
                    && matches(ctx, now, wearing(slots), 2e-3f);
        });
        s.server("take it off", PoseCopyScenario::takeOffArmor);
        s.timeoutMs(5_000).waitUntil("the client has it off", ctx -> ctx.mc()
                .player
                .getItemBySlot(EquipmentSlot.CHEST)
                .isEmpty());

        s.step("record what the ghost wears", ctx -> {
            ghost(ctx).copyPose(GHOST, body(ctx), null);
            PhotonMesh mesh = PoseCopyChecks.meshOf(ghostEmitter(ghost(ctx)));
            ctx.put(FIRED, mesh.geometry().clone());
            ctx.put(HELD, Frame.of(body(ctx), origin(ctx), 1f));
        });
        s.waitMs(400);
        s.check("⭐ the body went on and the ghost stayed as it was", ctx -> {
            float[] then = ctx.get(FIRED);
            PhotonMesh mesh = PoseCopyChecks.meshOf(ghostEmitter(ghost(ctx)));
            Frame now = Frame.of(body(ctx), origin(ctx), 1f);
            boolean bodyMoved = !now.sameBones(ctx.get(HELD));
            ctx.log("body moved on " + bodyMoved);
            return bodyMoved && mesh != null && Arrays.equals(then, mesh.geometry());
        });
        s.screenshot("pose_copy_ghost");

        s.step("first person, still walking", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.waitMs(200);
        s.step("record the body", ctx -> ctx.put(HELD, Frame.of(body(ctx), origin(ctx), 1f)));
        s.waitMs(300);
        s.check("in first person the copy is still the whole body, as it is posed now", ctx -> {
            PhotonFxInstance ghost = ghost(ctx);
            Frame now = Frame.of(body(ctx), origin(ctx), ClientFrames.partialTicks());
            PoseCopy copy = ghost == null ? null : ghost.copyPose(GHOST, body(ctx), null);
            int thirdPerson = ctx.get(COUNT);
            if (copy == null) {
                ctx.log("no copy in first person: ghost " + ghost);
                return false;
            }
            ctx.log("first person: " + copy.vertexCount() + " vertices (third person " + thirdPerson + ")");
            return copy.vertexCount() == thirdPerson && matches(ctx, now, wearing(ctx.mc().player), 2e-3f);
        });
        // Nothing of this body is drawn in first person, so it is not posed (its animation is WHEN_DRAWN): it holds
        // the pose it was last drawn in, and that is what a copy gets. Unreal's character mesh does the same
        // (AlwaysTickPose: bones refreshed only when rendered). Kept here so a change to either shows (doc 95 §1.3).
        s.check("and a body nobody draws holds the pose it was last drawn in, though it walks on", ctx -> {
            Frame before = ctx.get(HELD);
            Frame now = Frame.of(body(ctx), origin(ctx), 1f);
            LocalPlayer player = ctx.mc().player;
            double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
            boolean held = before.sameBones(now);
            ctx.log(String.format(Locale.ROOT, "held %s, walking at %.3f blocks a tick", held, speed));
            return held && speed > 0.05;
        });
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player));

        s.teardown("let go of the keys", ctx -> HeldKeys.release(ctx.mc().player));
        s.teardownServer("take the armour and the body off", sc -> {
            takeOffArmor(sc);
            command(sc, "es unmount @s " + ESMount.BODY);
        });
        s.teardown("take the ghost effect out of the library", ctx -> {
            try {
                Files.deleteIfExists(ghostFile());
            } catch (IOException e) {
                ctx.log("could not delete " + ghostFile() + ": " + e);
            }
            FXHelper.invalidate(List.of(ResourceLocation.parse(FX_ID)));
        });
    }

    // ---- the effect and the swing

    /** One model emitter, nothing else. */
    private static void writeGhostEffect(Path file) {
        writeEffect(file, List.of(modelEmitter(GHOST)));
    }

    /**
     * A model emitter whose particle is born at the emitter's origin, not moving, not turned, size 1 — the particle a
     * copy is laid out for — one at a time, living ten seconds.
     */
    static ParticleEmitter modelEmitter(String name) {
        ParticleEmitter emitter = new ParticleEmitter();
        emitter.setName(name);
        var config = emitter.config;
        config.renderer.setRenderMode(ParticleRendererSetting.Mode.Model);
        config.shape.setEnable(false);
        config.setStartSpeed(NumberFunction.constant(0));
        config.setStartSize(new NumberFunction3(1, 1, 1));
        config.setStartRotation(new NumberFunction3(0, 0, 0));
        config.setStartLifetime(NumberFunction.constant(200));
        config.setMaxParticles(1);
        config.setLooping(false);
        config.setDuration(200);
        return emitter;
    }

    /** An effect of these objects, written where the library finds it. */
    static void writeEffect(Path file, List<IFXObject> objects) {
        writeEffect(file, objects, new Timeline());
    }

    static void writeEffect(Path file, List<IFXObject> objects, Timeline timeline) {
        var provider = Platform.getFrozenRegistry();
        CompoundTag root = new CompoundTag();
        root.put("fxData", new FXData(new ArrayList<>(objects), timeline).serializeNBT(provider));
        root.putInt("version", FXProject.VERSION);
        try {
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(root, file);
        } catch (IOException e) {
            throw new IllegalStateException("could not write " + file, e);
        }
    }

    /** The file of the effect {@code id}, as the game asks its packs for it. */
    static ResourceLocation effectAsset(String id) {
        return ResourceLocation.parse(id).withPath(path -> "fx/" + path + ".fx");
    }

    private static Path ghostFile() {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/es_uitest_pose_ghost.fx");
    }

    /** The player's own swing on the upper body, so the legs run on, firing the ghost a tenth of a second in. */
    private static Montage swing() {
        String ref = PlayerModelAssets.clipRef(SWING);
        Clip clip = PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLIP, ref);
        float length = clip == null ? 0.5f : clip.duration();
        PlayPhotonFxNotify afterimage = new PlayPhotonFxNotify(FX_ID);
        afterimage.setAttached(false);
        afterimage.setLocationOffset(new Vector3f(OFFSET));
        afterimage.setRotationOffset(new Vector3f(ROTATION));
        afterimage.setPoseCopies(List.of(GHOST));
        MontageBlend blend = new MontageBlend(0.1f, AlphaBlendOption.LINEAR, "");
        return new Montage(
                "EsUitestAfterimageSwing",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        PlayerAnimLayers.SLOT_UPPER_BODY, List.of(new MontageSegment(ref, 0f, length)))),
                Montage.defaultSections(),
                blend,
                blend,
                -1f,
                true,
                "",
                0,
                new NotifyEvent[] {NotifyEvent.instant(1, 0.1f, 0, afterimage)});
    }

    // ---- reading the body and the ghost

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    @Nullable
    private static ESObject body(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        return blueprint == null ? null : blueprint.owner();
    }

    /** Where the body stands now: what a frame is measured from. */
    private static double[] origin(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return new double[] {player.getX(), player.getY(), player.getZ()};
    }

    private static void sample(TestContext ctx) {
        ESObject body = body(ctx);
        if (body != null) {
            ctx.<List<Frame>>get(RECORDER).add(Frame.of(body, origin(ctx), ClientFrames.partialTicks()));
        }
    }

    /** The ghost effect playing on the body, or null. */
    @Nullable
    private static PhotonFxInstance ghost(TestContext ctx) {
        ESObject body = body(ctx);
        PrefabInstance tree = body == null ? null : body.tree();
        if (tree == null) {
            return null;
        }
        for (PhotonFxInstance instance : LivePhotonFx.of(tree).all()) {
            if (instance.isAlive() && instance.object(GHOST) instanceof ParticleEmitter) {
                return instance;
            }
        }
        return null;
    }

    @Nullable
    private static ParticleEmitter ghostEmitter(@Nullable PhotonFxInstance ghost) {
        return ghost != null && ghost.object(GHOST) instanceof ParticleEmitter emitter ? emitter : null;
    }

    // ---- what is compared

    /** The material slots of the model file a player wearing what {@code player} wears draws: its skin, its armour. */
    private static Set<String> worn(LocalPlayer player) {
        Set<String> slots = new HashSet<>(Set.of(PlayerMaterials.SKIN, PlayerMaterials.SKIN_LAYER));
        ARMOR_SLOTS.forEach((slot, name) -> {
            if (player.getItemBySlot(slot).getItem() instanceof ArmorItem armor && armor.getEquipmentSlot() == slot) {
                slots.add(name);
            }
        });
        return slots;
    }

    private static PoseCopyChecks.Drawn wearing(LocalPlayer player) {
        return wearing(worn(player));
    }

    /** The sections of the material slots named. */
    private static PoseCopyChecks.Drawn wearing(Set<String> slots) {
        Map<String, List<String>> bySlot = slotNames();
        return (renderer, s) -> {
            List<String> names = renderer.owner() == null
                    ? null
                    : bySlot.get(renderer.owner().name());
            int slot = renderer.mesh().submesh(s).materialSlot();
            return names != null && slot < names.size() && slots.contains(names.get(slot));
        };
    }

    /** The model file's material slot names, by mesh. */
    private static Map<String, List<String>> slotNames() {
        Map<String, List<String>> out = new HashMap<>();
        for (PlayerModelAssets.MeshEntry entry : PlayerModelAssets.INSTANCE.meshEntries()) {
            out.put(entry.name(), entry.materialSlots());
        }
        return out;
    }

    /** The ghost's emitter draws the body as {@code frame} has it, sections {@code drawn}, within {@code tolerance}. */
    private static boolean matches(TestContext ctx, Frame frame, PoseCopyChecks.Drawn drawn, float tolerance) {
        ParticleEmitter emitter = ghostEmitter(ghost(ctx));
        PhotonMesh mesh = PoseCopyChecks.meshOf(emitter);
        if (mesh == null) {
            return false;
        }
        List<Vector3f> expected = PoseCopyChecks.expected(frame, body(ctx), drawn);
        float off = PoseCopyChecks.furthest(
                PoseCopyChecks.inWorld(mesh, PoseCopyChecks.drawnBy(emitter, frame.origin())), expected);
        ctx.log(String.format(
                Locale.ROOT,
                "%d vertices drawn, %d expected, the furthest off by %.5f",
                mesh.vertexCount(),
                expected.size(),
                off));
        return off <= tolerance;
    }

    /** The ghost's emitter draws the copy the call handed back. */
    private static boolean drawsWhatWasReturned(TestContext ctx, PoseCopy copy) {
        PhotonMesh mesh = PoseCopyChecks.meshOf(ghostEmitter(ghost(ctx)));
        if (mesh == null || mesh.vertexCount() != copy.vertexCount()) {
            return false;
        }
        float[] geometry = mesh.geometry();
        float[] positions = copy.positions();
        for (int v = 0; v < copy.vertexCount(); v++) {
            int at = PhotonMesh.geometryOffset(v);
            for (int k = 0; k < 3; k++) {
                if (geometry[at + k] != positions[v * 3 + k]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static float furthest(float[] a, float[] b) {
        if (a.length != b.length) {
            return Float.POSITIVE_INFINITY;
        }
        float worst = 0f;
        for (int i = 0; i + 2 < a.length; i += 3) {
            worst = Math.max(worst, new Vector3f(a[i], a[i + 1], a[i + 2]).distance(b[i], b[i + 1], b[i + 2]));
        }
        return worst;
    }

    private static void takeOffArmor(ServerContext sc) {
        for (String slot : List.of("head", "chest", "legs", "feet")) {
            command(sc, "item replace entity @s armor." + slot + " with minecraft:air");
        }
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
