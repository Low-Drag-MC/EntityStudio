package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.fx.FrozenPoseMesh;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.runtime.animation.PoseCopy;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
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
import com.lowdragmc.photon.client.gameobject.emitter.data.model.DynamicMeshSource;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.data.shape.MeshData;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleRendererSetting;
import com.lowdragmc.photon.gui.editor.FXProject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An afterimage of the built-in player (doc 95): a Play Effect on a swing, played while the body walks, copies the
 * body's pose into a model emitter of its effect, and the copy is the body as it was drawn, bone for bone and vertex
 * for vertex, standing where the body stood; and it stays as it was while the body walks on. The Java call the script
 * node makes does the same mid-swing. The effect's pickers name its emitter as its author did.
 *
 * <p>Each expected vertex is skinned here from the mesh's own data and the bones the body drew, not through the copy's
 * skinner, and put in the world through the effect's emitter as a particle at its origin would draw it.
 */
@LDLRegisterClient(
        name = "es_pose_copy",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PoseCopyScenario implements UIScenario {

    /** Written into the run's own library for the scenario, under {@code es}: a namespace the packs already have. */
    private static final String FX_ID = "es:es_uitest_pose_ghost";

    private static final String GHOST = "Frozen pose";
    private static final String RECORDER = "es.pc_recorder";
    private static final String FIRED = "es.pc_fired";
    private static final String DIRECT = "es.pc_direct";
    private static final String SWING = "swing_right";
    /** Off the body and turned, so a copy laid out without the emitter's frame would land beside it. */
    private static final Vector3f OFFSET = new Vector3f(0.6f, 0.2f, 0.4f);

    private static final Vector3f ROTATION = new Vector3f(0f, 90f, 0f);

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
            writeGhostEffect();
            FXHelper.invalidate(List.of(ResourceLocation.parse(FX_ID)));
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
        s.server("stand level, wear the built-in player", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
        });
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(15_000)
                .waitUntil("the body is drawn, posed", ctx -> !drawnBones(ctx).isEmpty());
        s.settleMs(300);

        s.step("walk on", ctx -> HeldKeys.forward(ctx.mc().player));
        s.waitMs(900);
        s.check("it walks, its legs moving under the swing to come", ctx -> {
            LocalPlayer player = ctx.mc().player;
            double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
            ctx.log(String.format(Locale.ROOT, "%.3f blocks a tick", speed));
            return speed > 0.05;
        });

        s.step("swing while walking, its Play Effect copying the pose into the ghost", ctx -> {
            ctx.put(RECORDER, new Recorder());
            ctx.<Recorder>get(RECORDER).sample(ctx);
            ctx.require("no ghost yet", ghost(ctx) == null);
            blueprint(ctx).montages().play(swing(), "", 1f, 0f, true);
        });
        s.timeoutMs(5_000).waitUntil("the effect starts, the body recorded frame by frame", ctx -> {
            ctx.<Recorder>get(RECORDER).sample(ctx);
            PhotonFxInstance ghost = ghost(ctx);
            if (ghost == null) {
                return false;
            }
            ctx.put(FIRED, copyIn(ghost));
            return true;
        });
        s.check("⭐ the ghost wears the pose the body was drawn in as the swing fired it", ctx -> {
            PoseCopy fired = ctx.get(FIRED);
            if (fired == null) {
                ctx.log("the ghost's emitter does not wear a copied pose");
                return false;
            }
            Recorder recorder = ctx.get(RECORDER);
            int frame = recorder.matching(fired);
            ctx.log("the copy is the pose of the frame " + frame + " back of " + recorder.frames.size() + " recorded, "
                    + fired.parts().size() + " meshes, " + fired.vertexCount() + " vertices");
            if (frame < 0 || frame > 2) {
                return false;
            }
            Frame drawn = recorder.frames.get(recorder.frames.size() - 1 - frame);
            return recorder.differsFrom(drawn, 0.02f)
                    && sameVertices(ctx, fired, drawn, ghostEmitter(ghost(ctx)), 0.03f);
        });

        s.waitMs(150);
        s.check("⭐ a copy taken now, mid-swing, through the Java call is the body as drawn now", ctx -> {
            PhotonFxInstance ghost = ghost(ctx);
            Frame now = Frame.now(ctx);
            long started = System.nanoTime();
            PoseCopy copy = ghost == null ? null : ghost.copyPose(GHOST, body(ctx), null);
            long took = System.nanoTime() - started;
            if (copy == null || now == null) {
                ctx.log("no copy: ghost " + ghost);
                return false;
            }
            ctx.log(String.format(
                    Locale.ROOT,
                    "copied %d vertices of %d meshes in %.2f ms",
                    copy.vertexCount(),
                    copy.parts().size(),
                    took / 1e6));
            ctx.put(DIRECT, copy);
            return now.sameBones(copy, ctx) && sameVertices(ctx, copy, now, ghostEmitter(ghost), 2e-3f);
        });
        s.check("and the emitter draws that copy now", ctx -> copyIn(ghost(ctx)) == ctx.get(DIRECT));
        s.step("time a copy, warmed up", ctx -> {
            ESObject body = body(ctx);
            long[] took = new long[40];
            for (int i = 0; i < took.length; i++) {
                long started = System.nanoTime();
                PoseCopy.of(body, new Matrix4f());
                took[i] = System.nanoTime() - started;
            }
            java.util.Arrays.sort(took);
            ctx.log(String.format(
                    Locale.ROOT,
                    "a copy of the body: median %.3f ms, slowest %.3f ms of %d",
                    took[took.length / 2] / 1e6,
                    took[took.length - 1] / 1e6,
                    took.length));
        });

        s.step("record what the ghost wears", ctx -> ctx.put(FIRED, copyIn(ghost(ctx))));
        s.waitMs(400);
        s.check("⭐ the body went on and the ghost stayed as it was", ctx -> {
            PhotonFxInstance ghost = ghost(ctx);
            PoseCopy then = ctx.get(FIRED);
            Frame now = Frame.now(ctx);
            if (ghost == null || then == null || now == null) {
                return false;
            }
            boolean bodyMoved = !now.sameBones(then, null);
            ctx.log("body moved on " + bodyMoved);
            return bodyMoved && copyIn(ghost) == then;
        });
        s.screenshot("pose_copy_ghost");

        s.step("first person, still walking", ctx -> {
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
            ctx.put(RECORDER, new Recorder());
        });
        s.waitMs(200);
        s.step("record the body", ctx -> ctx.<Recorder>get(RECORDER).sample(ctx));
        s.waitMs(300);
        s.check("in first person the copy is still the whole body, as it is posed now", ctx -> {
            PhotonFxInstance ghost = ghost(ctx);
            Frame now = Frame.now(ctx);
            PoseCopy copy = ghost == null ? null : ghost.copyPose(GHOST, body(ctx), null);
            PoseCopy thirdPerson = ctx.get(FIRED);
            if (copy == null || now == null || thirdPerson == null) {
                ctx.log("no copy in first person: ghost " + ghost);
                return false;
            }
            ctx.log("first person: " + copy.vertexCount() + " vertices (third person " + thirdPerson.vertexCount()
                    + ")");
            return copy.vertexCount() == thirdPerson.vertexCount() && now.sameBones(copy, ctx);
        });
        // Nothing of this body is drawn in first person, so it is not posed (its animation is WHEN_DRAWN): it holds
        // the pose it was last drawn in, and that is what a copy gets. Unreal's character mesh does the same
        // (AlwaysTickPose: bones refreshed only when rendered). Kept here so a change to either shows (doc 95 §1.3).
        s.check("and a body nobody draws holds the pose it was last drawn in, though it walks on", ctx -> {
            Recorder before = ctx.get(RECORDER);
            Frame now = Frame.now(ctx);
            LocalPlayer player = ctx.mc().player;
            double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
            boolean held = now != null
                    && !before.frames.isEmpty()
                    && before.frames.get(0).sameBones(now);
            ctx.log(String.format(Locale.ROOT, "held %s, walking at %.3f blocks a tick", held, speed));
            return held && speed > 0.05;
        });
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player));

        s.teardown("let go of the keys", ctx -> HeldKeys.release(ctx.mc().player));
        s.teardownServer("take the body off", sc -> command(sc, "es unmount @s " + ESMount.BODY));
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

    /**
     * One model emitter, nothing else: its particle born at the emitter's origin, not moving, not turned, size 1 — the
     * particle the copy is laid out for — and one at a time.
     */
    private static void writeGhostEffect() {
        ParticleEmitter ghost = new ParticleEmitter();
        ghost.setName(GHOST);
        var config = ghost.config;
        config.renderer.setRenderMode(ParticleRendererSetting.Mode.Model);
        config.shape.setEnable(false);
        config.setStartSpeed(NumberFunction.constant(0));
        config.setStartSize(new NumberFunction3(1, 1, 1));
        config.setStartRotation(new NumberFunction3(0, 0, 0));
        config.setStartLifetime(NumberFunction.constant(60));
        config.setMaxParticles(1);
        config.setLooping(false);
        config.setDuration(60);
        var provider = Platform.getFrozenRegistry();
        CompoundTag root = new CompoundTag();
        root.put("fxData", new FXData(new ArrayList<>(List.of(ghost))).serializeNBT(provider));
        root.putInt("version", FXProject.VERSION);
        try {
            Path file = ghostFile();
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(root, file);
        } catch (IOException e) {
            throw new IllegalStateException("could not write the ghost effect", e);
        }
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

    /** The skinned meshes of the body's tree with the bones they would be drawn with now. */
    private static Map<SkinnedMeshRendererComponent, Matrix4f[]> drawnBones(TestContext ctx) {
        Map<SkinnedMeshRendererComponent, Matrix4f[]> out = new IdentityHashMap<>();
        ESObject body = body(ctx);
        if (body != null) {
            collect(body.root(), out);
        }
        return out;
    }

    private static void collect(ESObject object, Map<SkinnedMeshRendererComponent, Matrix4f[]> out) {
        for (ESComponent component : object.components()) {
            if (component instanceof SkinnedMeshRendererComponent renderer) {
                Matrix4f[] live = renderer.boneMatrices(false);
                if (live != null) {
                    Matrix4f[] copy = new Matrix4f[live.length];
                    for (int i = 0; i < live.length; i++) {
                        copy[i] = new Matrix4f(live[i]);
                    }
                    out.put(renderer, copy);
                }
            }
        }
        for (ESObject child : object.childObjects()) {
            collect(child, out);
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

    /** The copy the ghost's emitter draws, or null while it draws its own model. */
    @Nullable
    private static PoseCopy copyIn(@Nullable PhotonFxInstance ghost) {
        ParticleEmitter emitter = ghostEmitter(ghost);
        if (emitter == null) {
            return null;
        }
        MeshData model = emitter.runtime().renderer.model.get();
        return model != null
                        && model.getSource() instanceof DynamicMeshSource source
                        && source.getDynamic() instanceof FrozenPoseMesh frozen
                ? frozen.copy()
                : null;
    }

    // ---- what is compared

    /** The bones the body would draw with, and where its tree is drawn, at one moment. */
    private record Frame(Map<SkinnedMeshRendererComponent, Matrix4f[]> bones, Matrix4f treeToWorld, double[] origin) {

        @Nullable
        static Frame now(TestContext ctx) {
            ESObject body = body(ctx);
            PrefabInstance tree = body == null ? null : body.tree();
            if (tree == null) {
                return null;
            }
            LocalPlayer player = ctx.mc().player;
            double[] origin = {player.getX(), player.getY(), player.getZ()};
            Matrix4f treeToWorld =
                    tree.hostToWorld(new Matrix4f(), ClientFrames.partialTicks(), origin[0], origin[1], origin[2]);
            return new Frame(drawnBones(ctx), treeToWorld, origin);
        }

        /** Every mesh of the copy posed with exactly these bones. */
        boolean sameBones(PoseCopy copy, @Nullable TestContext log) {
            if (copy.parts().isEmpty()) {
                return false;
            }
            for (PoseCopy.Part part : copy.parts()) {
                Matrix4f[] drawn = bones.get(part.renderer());
                if (drawn == null || drawn.length != part.bones().length) {
                    return false;
                }
                for (int i = 0; i < drawn.length; i++) {
                    if (!drawn[i].equals(part.bones()[i], 1e-5f)) {
                        if (log != null) {
                            log.log("bone " + part.renderer().mesh().skinJointName(i) + " differs");
                        }
                        return false;
                    }
                }
            }
            return true;
        }

        /** The same bones as {@code other}, mesh for mesh. */
        boolean sameBones(Frame other) {
            if (bones.isEmpty() || !bones.keySet().equals(other.bones.keySet())) {
                return false;
            }
            for (var entry : bones.entrySet()) {
                Matrix4f[] them = other.bones.get(entry.getKey());
                if (them.length != entry.getValue().length) {
                    return false;
                }
                for (int i = 0; i < them.length; i++) {
                    if (!entry.getValue()[i].equals(them[i], 1e-5f)) {
                        return false;
                    }
                }
            }
            return true;
        }
    }

    /** The body's bones every frame of the swing's start. */
    private static final class Recorder {

        final List<Frame> frames = new ArrayList<>();

        void sample(TestContext ctx) {
            Frame frame = Frame.now(ctx);
            if (frame != null) {
                frames.add(frame);
            }
        }

        /** How many frames back the copy's bones were drawn, or -1 for none of them. */
        int matching(PoseCopy copy) {
            for (int back = 0; back < frames.size(); back++) {
                if (frames.get(frames.size() - 1 - back).sameBones(copy, null)) {
                    return back;
                }
            }
            return -1;
        }

        /** Control: the body moves from frame to frame, so matching one frame's bones says which frame. */
        boolean differsFrom(Frame frame, float atLeast) {
            float most = 0f;
            for (Frame other : frames) {
                for (var entry : frame.bones().entrySet()) {
                    Matrix4f[] them = other.bones().get(entry.getKey());
                    if (them == null) {
                        continue;
                    }
                    for (int i = 0; i < them.length; i++) {
                        Vector3f a = entry.getValue()[i].getTranslation(new Vector3f());
                        most = Math.max(most, a.distance(them[i].getTranslation(new Vector3f())));
                    }
                }
            }
            return most > atLeast;
        }
    }

    /**
     * Each vertex of the copy, put in the world by the emitter as a particle at its origin draws it, against the same
     * vertex of the body skinned here from the frame's bones and put in the world by its tree.
     */
    private static boolean sameVertices(
            TestContext ctx, PoseCopy copy, Frame frame, @Nullable ParticleEmitter emitter, float tolerance) {
        if (emitter == null) {
            return false;
        }
        Vector3f at = emitter.getEffectiveEmitterToWorld().getTranslation(new Vector3f());
        Matrix4f drawnBy = new Matrix4f()
                .translation((float) (at.x - frame.origin()[0]), (float) (at.y - frame.origin()[1]), (float)
                        (at.z - frame.origin()[2]))
                .rotate(new Quaternionf(emitter.getSimSpaceRotation()))
                .scale(emitter.getSimSpaceScale());
        float worst = 0f;
        int checked = 0;
        Vector3f ghost = new Vector3f();
        for (PoseCopy.Part part : copy.parts()) {
            Matrix4f[] bones = frame.bones().get(part.renderer());
            if (bones == null) {
                return false;
            }
            Mesh mesh = part.renderer().mesh();
            Matrix4f[] skin = new Matrix4f[bones.length];
            for (int i = 0; i < bones.length; i++) {
                skin[i] = new Matrix4f(frame.treeToWorld()).mul(bones[i]).mul(mesh.inverseBind(i));
            }
            int vertex = part.firstVertex();
            for (int s = 0; s < mesh.submeshCount(); s++) {
                SubMesh submesh = mesh.submesh(s);
                if (!part.renderer().isSectionShown(s)
                        || !part.renderer().isMaterialSectionShown(submesh.materialSlot())
                        || !submesh.isSkinned()) {
                    continue;
                }
                float[] positions = submesh.positions();
                float[] weights = part.renderer().morphWeightsFor(submesh);
                if (weights != null) {
                    positions = new float[submesh.vertexCount() * 3];
                    MorphDeformer.deform(submesh, weights, positions, new float[positions.length]);
                }
                for (int v = 0; v < submesh.vertexCount(); v++) {
                    Vector3f expected = skinned(submesh, positions, skin, v);
                    int c = (vertex + v) * 3;
                    drawnBy.transformPosition(
                            copy.positions()[c], copy.positions()[c + 1], copy.positions()[c + 2], ghost);
                    worst = Math.max(worst, ghost.distance(expected));
                    checked++;
                }
                vertex += submesh.vertexCount();
            }
        }
        ctx.log(String.format(Locale.ROOT, "%d vertices, the furthest off by %.5f", checked, worst));
        return checked == copy.vertexCount() && worst <= tolerance;
    }

    private static Vector3f skinned(SubMesh submesh, float[] positions, Matrix4f[] skin, int v) {
        Vector3f sum = new Vector3f();
        Vector3f one = new Vector3f();
        for (int c = 0; c < 4; c++) {
            float weight = submesh.weights()[v * 4 + c];
            if (weight == 0f) {
                continue;
            }
            skin[submesh.joints()[v * 4 + c] & 0xFF].transformPosition(
                    positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2], one);
            sum.fma(weight, one);
        }
        return sum;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
