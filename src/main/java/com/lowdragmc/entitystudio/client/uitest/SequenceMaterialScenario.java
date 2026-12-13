package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceTracks;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.CustomPrimitiveDataTrack;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * <b>Material parameter and custom primitive data tracks, played and keyed</b> (doc 69 §37). A prop of two spheres
 * on one mesh, a material slot each and one material on both, and a sphere whose glow is its own data, played a
 * sequence on in a client's world, then keyed in the sequence editor.
 *
 * <ul>
 *   <li><b>Played</b>: what is keyed on every material and on one slot's is each drawn on its own sections, the slot's
 *       over every slot's; the data is drawn where the playback is held, followed when it is put elsewhere.</li>
 *   <li><b>Stopped</b>: each value is put back as it was — the one a script set, none where there was none, the data's
 *       defaults — and what a track keeps stays. With a second playback on the same slot, the first over leaves the
 *       slot to it, and the last over puts back what was there before either.</li>
 *   <li><b>Keyed</b>: a renderer in the + menu offers its materials' parameters per slot and its data; the row added
 *       has a channel for each thing its materials have, the first key starts from what they have, and an undo takes
 *       each step back.</li>
 * </ul>
 *
 * <p>What the GameTests cannot reach: the tracks are a client's (a server draws nothing), so whether they start at all,
 * write the renderer drawn and give it back is only seen here.
 */
@LDLRegisterClient(
        name = "es_sequence_material",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequenceMaterialScenario implements UIScenario {

    /** Floats 6 to 9: the data sphere's glow. */
    private static final int GLOW_AT = 6;
    /** A number no material reads, keyed and kept. */
    private static final int KEPT_AT = 20;

    /** es:lit's GLSL with a black tint: all a sphere shows is its emission colour, a material's own here. */
    private static final ShaderDescription GLOW = new ShaderDescription(
            "es_uitest:seq_material_glow",
            List.of(
                    MaterialParam.texture(BuiltinShaders.BASE_COLOR),
                    MaterialParam.color(BuiltinShaders.TINT, 1f, 1f, 1f, 1f),
                    MaterialParam.texture(BuiltinShaders.EMISSION, MaterialParam.UnboundTexture.WHITE),
                    MaterialParam.color(BuiltinShaders.EMISSION_COLOR, 0f, 0f, 0f, 1f)),
            new RenderState(BlendMode.CUTOUT, false, 0.5f));

    private static final String EXTRA = "Extra";

    /** The same with one number more: the glowing material saved again on it while the sequence is open. */
    private static final ShaderDescription GLOW_MORE = new ShaderDescription(
            "es_uitest:seq_material_glow_more",
            List.of(
                    MaterialParam.texture(BuiltinShaders.BASE_COLOR),
                    MaterialParam.color(BuiltinShaders.TINT, 1f, 1f, 1f, 1f),
                    MaterialParam.texture(BuiltinShaders.EMISSION, MaterialParam.UnboundTexture.WHITE),
                    MaterialParam.color(BuiltinShaders.EMISSION_COLOR, 0f, 0f, 0f, 1f),
                    MaterialParam.scalar(EXTRA, 0f, 0f, 1f)),
            new RenderState(BlendMode.CUTOUT, false, 0.5f));

    /** A vector the data sphere's material reads from its data and draws nothing with: a row to key a vector on. */
    private static final String SPARE = "Spare";

    private static final int SPARE_AT = 12;

    /** The same, its emission colour the object's own data. */
    private static final ShaderDescription DATA = new ShaderDescription(
            "es_uitest:seq_material_data",
            List.of(
                    MaterialParam.texture(BuiltinShaders.BASE_COLOR),
                    MaterialParam.color(BuiltinShaders.TINT, 1f, 1f, 1f, 1f),
                    MaterialParam.texture(BuiltinShaders.EMISSION, MaterialParam.UnboundTexture.WHITE),
                    MaterialParam.color(BuiltinShaders.EMISSION_COLOR, 0f, 0f, 0f, 1f)
                            .withCustomPrimitiveData(GLOW_AT),
                    new MaterialParam(SPARE, MaterialParamType.VEC3, MaterialValue.vec3(0f, 0f, 0f), 0f, 0f, null)
                            .withCustomPrimitiveData(SPARE_AT)),
            new RenderState(BlendMode.CUTOUT, false, 0.5f));

    private static final String BODY = "Body";
    private static final String PAIR = "Pair";
    private static final String GLOWING = "Data";
    private static final ComponentPath PAIR_RENDERER = new ComponentPath(PAIR, "mesh_renderer", 0);
    private static final ComponentPath DATA_RENDERER = new ComponentPath(GLOWING, "mesh_renderer", 0);

    private static final String EDITED = "SequenceMaterialEdited";

    private static final String PREFAB = "es.seq_material.prefab";
    private static final String ENTITY = "es.seq_material.entity";
    private static final String FIRST = "es.seq_material.first";
    private static final String DAY_TIME = "es.seq_material.day_time";
    private static final String PATH = "es.seq_material.path";

    /** Well under a sphere's pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

    private static final IntPredicate IS_LEAF = abgr -> near(abgr, 64, 128, 0);
    private static final IntPredicate IS_YELLOW = abgr -> near(abgr, 255, 255, 0);
    private static final IntPredicate IS_RED = abgr -> near(abgr, 255, 0, 0);
    private static final IntPredicate IS_GREEN = abgr -> near(abgr, 0, 255, 0);
    private static final IntPredicate IS_BLUE = abgr -> near(abgr, 0, 0, 255);
    private static final IntPredicate IS_MAROON = abgr -> near(abgr, 128, 0, 64);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "editor", "sequence", "render")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("stop whatever plays, and give the day its time back", sc -> {
            Sequences.stopAll(sc.level());
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });

        s.step("register a plain shader glowing by its material, and one glowing by the object's data", ctx -> {
            for (ShaderDescription shader : List.of(GLOW, DATA, GLOW_MORE)) {
                Shaders.register(shader);
                ShaderPrograms.register(
                        shader,
                        ShaderProgram.builder(ResourceLocation.fromNamespaceAndPath("es", "es_lit"))
                                .build());
            }
        });
        s.step("author the pair on one material, a slot each, and the sphere glowing by its data", ctx -> {
            String pair = ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "SeqMatPair", spheres("SeqMatPair", 2));
            String sphere = ShaderGraphScenario.write(
                    ctx,
                    MeshResource.INSTANCE,
                    "SeqMatSphere",
                    IrisPbrScenario.uvSphere("SeqMatSphere", 0.85f, 32, 20));
            String glow = ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, "SeqMatGlow", glowing(GLOW));
            String data = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "SeqMatData",
                    MaterialData.defaultMaterial("SeqMatData")
                            .withShader(DATA.id())
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(0f, 0f, 0f, 1f)));
            ESObject root = new ESObject("SequenceMaterialProps");
            ESObject both = new ESObject(PAIR);
            both.transform().localPosition(-1f, 1.9f, 0f);
            MeshRendererComponent two = both.addComponent(new MeshRendererComponent());
            two.setMeshName(pair);
            two.setMaterials(new String[] {glow, glow});
            root.addChild(both);
            ESObject one = new ESObject(GLOWING);
            one.transform().localPosition(3f, 1.9f, 0f);
            MeshRendererComponent glowing = one.addComponent(new MeshRendererComponent());
            glowing.setMeshName(sphere);
            glowing.setMaterials(new String[] {data});
            glowing.setDefaultCustomPrimitiveDataVector4(GLOW_AT, new Vector4f(0.5f, 0f, 0.25f, 1f));
            root.addChild(one);
            ctx.put(PREFAB, EsFixtures.writePrefab("SequenceMaterialProps", root));
        });

        played(s);
        keyed(s);
    }

    // ------------------------------------------------------------------------------------------- played

    private static void played(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("at noon in the air: the props, the camera before them", sc -> {
                    var player = sc.player();
                    sc.put(DAY_TIME, sc.level().getDayTime());
                    command(sc, "time set 6000");
                    Vec3 from = player.position().add(0, 20, 0);
                    player.connection.teleport(from.x, from.y, from.z, 0f, 0f);
                    command(sc, "es spawn " + sc.<ResourceLocation>get(PREFAB));
                    StudioEntity spawned = null;
                    for (var entity : sc.level().getEntities().getAll()) {
                        if (entity instanceof StudioEntity studio && studio.distanceToSqr(player) < 16 * 16) {
                            studio.setNoGravity(true);
                            spawned = studio;
                        }
                    }
                    if (spawned == null) {
                        throw new IllegalStateException("/es spawn spawned nothing");
                    }
                    sc.put(ENTITY, spawned.getId());
                    Vec3 at = spawned.position();
                    // a spectator's eye is 1.62 over its feet
                    player.connection.teleport(at.x, at.y + 1.9 - 1.62, at.z - 7.0, 0f, 0f);
                })
                .timeoutMs(20_000)
                .settleMs(1200)
                .waitUntil(
                        "the props reach the client",
                        ctx -> renderer(ctx, PAIR) != null && renderer(ctx, GLOWING) != null)
                .settleMs(600)
                .check("each draws its own: the pair its material's glow, the sphere its data's", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int leaf = count(screen, IS_LEAF);
                    int maroon = count(screen, IS_MAROON);
                    ctx.log("leaf " + leaf + ", maroon " + maroon);
                    return leaf > SEEN * 2 && maroon > SEEN;
                })
                .step("a script sets the pair's glow on all its materials", ctx -> renderer(ctx, PAIR)
                        .setColorParameterValueOnMaterials(BuiltinShaders.EMISSION_COLOR, new Vector4f(1f, 1f, 0f, 1f)))
                .settleMs(300)
                .check("both of the pair yellow", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int yellow = count(screen, IS_YELLOW);
                    int leaf = count(screen, IS_LEAF);
                    ctx.log("yellow " + yellow + ", leaf " + leaf);
                    return yellow > SEEN * 2 && leaf < 100;
                });

        s.server("play a sequence on it, held at one second", sc -> {
            Entity body = sc.level().getEntity(sc.<Integer>get(ENTITY));
            sc.put(
                    FIRST,
                    Sequences.play(sc.level(), sequence())
                            .bind(BODY, body)
                            .origin(body)
                            .startAt(1f)
                            .paused()
                            .start());
        });
        held(s, 1f);
        s.timeoutMs(10_000)
                .waitUntil("⭐ every slot's glow and the second slot's own are each the track's", ctx -> {
                    MeshRendererBase pair = renderer(ctx, PAIR);
                    float[] all = pair.getMaterialParameterValue(
                            MeshRendererBase.ALL_SLOTS, BuiltinShaders.EMISSION_COLOR, false);
                    float[] second = pair.getMaterialParameterValue(1, BuiltinShaders.EMISSION_COLOR, false);
                    float[] first = pair.getMaterialParameterValue(0, BuiltinShaders.EMISSION_COLOR, false);
                    ctx.log("all " + Arrays.toString(all) + ", slot 1 " + Arrays.toString(second) + ", slot 0 "
                            + Arrays.toString(first));
                    return Arrays.equals(all, new float[] {1f, 0f, 0f, 1f})
                            && Arrays.equals(second, new float[] {0f, 1f, 0f, 1f})
                            && first == null;
                })
                .check("⭐ the data is where the keys have it at one second, part of the way", ctx -> {
                    float[] data = renderer(ctx, GLOWING).getCustomPrimitiveData();
                    float blue = at(data, GLOW_AT + 2);
                    float kept = at(data, KEPT_AT);
                    ctx.log("blue " + blue + " (keyed " + keyed(GLOW_AT + 2, 1f) + "), kept " + kept + " (keyed "
                            + keyed(KEPT_AT, 1f) + ")");
                    return Math.abs(blue - keyed(GLOW_AT + 2, 1f)) < 1e-4f
                            && blue > 0.1f
                            && blue < 0.9f
                            && Math.abs(kept - keyed(KEPT_AT, 1f)) < 1e-4f
                            && at(data, GLOW_AT) == 0f;
                })
                .settleMs(300)
                .check("⭐ drawn so: one of the pair red, the other green, over the script's yellow", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int red = count(screen, IS_RED);
                    int green = count(screen, IS_GREEN);
                    int yellow = count(screen, IS_YELLOW);
                    ctx.log("red " + red + ", green " + green + ", yellow " + yellow);
                    return red > SEEN && green > SEEN && yellow < 100;
                })
                .screenshot("es_sequence_material_held");

        s.server("put it at three seconds", sc -> Sequences.playing(sc.level()).forEach(each -> each.seek(3f)));
        held(s, 3f);
        s.timeoutMs(10_000).waitUntil("⭐ the data follows: blue, past its last key", ctx -> {
            float[] data = renderer(ctx, GLOWING).getCustomPrimitiveData();
            int[] screen = EsUiTest.screenSnapshot();
            int blue = count(screen, IS_BLUE);
            ctx.log("blue " + at(data, GLOW_AT + 2) + ", kept " + at(data, KEPT_AT) + ", blue pixels " + blue);
            return at(data, GLOW_AT + 2) == 1f
                    && Math.abs(at(data, KEPT_AT) - keyed(KEPT_AT, 3f)) < 1e-4f
                    && blue > SEEN
                    && count(screen, IS_RED) > SEEN
                    && count(screen, IS_GREEN) > SEEN;
        });

        s.server("a second playback keys the second slot blue while the first still holds it", sc -> {
            Entity body = sc.level().getEntity(sc.<Integer>get(ENTITY));
            Sequences.play(sc.level(), secondSlotBlue())
                    .bind(BODY, body)
                    .origin(body)
                    .paused()
                    .start();
        });
        s.timeoutMs(20_000)
                .waitUntil("both play here", ctx -> playingHere(ctx) == 2)
                .settleMs(300);
        s.server("stop the first alone", sc -> sc.<SequencePlayer>get(FIRST).stop());
        s.timeoutMs(20_000).waitUntil("the second alone plays here", ctx -> playingHere(ctx) == 1);
        s.timeoutMs(10_000)
                .waitUntil("⭐ the first's values put back, but not the slot the second still keys", ctx -> {
                    MeshRendererBase pair = renderer(ctx, PAIR);
                    float[] all = pair.getMaterialParameterValue(
                            MeshRendererBase.ALL_SLOTS, BuiltinShaders.EMISSION_COLOR, false);
                    float[] second = pair.getMaterialParameterValue(1, BuiltinShaders.EMISSION_COLOR, false);
                    ctx.log("all " + Arrays.toString(all) + ", slot 1 " + Arrays.toString(second));
                    return Arrays.equals(all, new float[] {1f, 1f, 0f, 1f})
                            && Arrays.equals(second, new float[] {0f, 0f, 1f, 1f});
                })
                .settleMs(300)
                .check("drawn so: one of the pair yellow, the other blue, the sphere its own", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int yellow = count(screen, IS_YELLOW);
                    int blue = count(screen, IS_BLUE);
                    int maroon = count(screen, IS_MAROON);
                    int firstLeft = count(screen, IS_RED) + count(screen, IS_GREEN);
                    ctx.log("yellow " + yellow + ", blue " + blue + ", maroon " + maroon + ", red and green "
                            + firstLeft);
                    return yellow > SEEN && blue > SEEN && maroon > SEEN && firstLeft < 100;
                });

        s.server("stop it", sc -> Sequences.stopAll(sc.level()));
        s.timeoutMs(20_000).waitUntil("over here too", ctx -> playing(ctx) == null);
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ each value put back as it was before either: the script's on all, none on the slot, the "
                                + "data's defaults",
                        ctx -> {
                            MeshRendererBase pair = renderer(ctx, PAIR);
                            float[] all = pair.getMaterialParameterValue(
                                    MeshRendererBase.ALL_SLOTS, BuiltinShaders.EMISSION_COLOR, false);
                            float[] second = pair.getMaterialParameterValue(1, BuiltinShaders.EMISSION_COLOR, false);
                            float[] data = renderer(ctx, GLOWING).getCustomPrimitiveData();
                            float[] glow = {
                                at(data, GLOW_AT), at(data, GLOW_AT + 1), at(data, GLOW_AT + 2), at(data, GLOW_AT + 3)
                            };
                            ctx.log("all " + Arrays.toString(all) + ", slot 1 " + Arrays.toString(second) + ", glow "
                                    + Arrays.toString(glow) + ", kept " + at(data, KEPT_AT));
                            return Arrays.equals(all, new float[] {1f, 1f, 0f, 1f})
                                    && second == null
                                    && Arrays.equals(glow, new float[] {0.5f, 0f, 0.25f, 1f})
                                    && Math.abs(at(data, KEPT_AT) - keyed(KEPT_AT, 3f)) < 1e-4f;
                        })
                .settleMs(300)
                .check("⭐ and drawn so: both of the pair yellow again, the sphere its own", ctx -> {
                    int[] screen = EsUiTest.screenSnapshot();
                    int yellow = count(screen, IS_YELLOW);
                    int maroon = count(screen, IS_MAROON);
                    int keyedLeft = count(screen, IS_RED) + count(screen, IS_GREEN) + count(screen, IS_BLUE);
                    ctx.log("yellow " + yellow + ", maroon " + maroon + ", red green and blue " + keyedLeft);
                    return yellow > SEEN * 2 && maroon > SEEN && keyedLeft < 100;
                });
    }

    /**
     * Every slot's glow red and the second slot's green, held; the data's glow from black to blue over two seconds, put
     * back; a number nothing reads keyed alongside and kept.
     */
    private static Sequence sequence() {
        return Sequence.builder()
                .duration(4f)
                .role(BODY, tracks -> tracks.materialParameters(
                                PAIR_RENDERER, keys -> keys.color(BuiltinShaders.EMISSION_COLOR, 0f, 1f, 0f, 0f, 1f))
                        .materialParameters(PAIR_RENDERER, keys -> keys.slot(1)
                                .color(BuiltinShaders.EMISSION_COLOR, 0f, 0f, 1f, 0f, 1f))
                        .customPrimitiveData(DATA_RENDERER, keys -> keys.color(GLOW_AT, 0f, 0f, 0f, 0f, 1f)
                                .color(GLOW_AT, 2f, 0f, 0f, 1f, 1f))
                        .customPrimitiveData(DATA_RENDERER, keys -> keys.scalar(KEPT_AT, 0f, 0.25f)
                                .scalar(KEPT_AT, 2f, 0.75f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .build();
    }

    /** Another playback on the same slot: what was there before the first is what both of them leave. */
    private static Sequence secondSlotBlue() {
        return Sequence.builder()
                .duration(4f)
                .role(
                        BODY,
                        tracks -> tracks.materialParameters(PAIR_RENDERER, keys -> keys.slot(1)
                                .color(BuiltinShaders.EMISSION_COLOR, 0f, 0f, 0f, 1f, 1f)))
                .build();
    }

    /** What the sequence keys the data's number {@code index} at {@code time}. */
    private static float keyed(int index, float time) {
        for (SequenceTrack track : sequence().bindings().getFirst().tracks()) {
            if (track instanceof CustomPrimitiveDataTrack data) {
                for (CustomPrimitiveDataTrack.Channel channel : data.channels()) {
                    int offset = index - channel.index();
                    if (offset >= 0 && offset < channel.channels().size()) {
                        return channel.channels().get(offset).eval(time);
                    }
                }
            }
        }
        throw new IllegalStateException("the sequence keys no number " + index);
    }

    private static void held(ScenarioBuilder s, float at) {
        s.timeoutMs(20_000)
                .waitUntil("the client follows the server to " + at + " s and holds", ctx -> {
                    SequencePlayer playing = playing(ctx);
                    return playing != null
                            && playing.status() == SequencePlayer.Status.PAUSED
                            && Math.abs(playing.time() - at) < 1e-3f;
                })
                .settleMs(300);
    }

    // ------------------------------------------------------------------------------------------- keyed

    private static void keyed(ScenarioBuilder s) {
        s.group("in the editor, a renderer's materials and data are keyed from its + menu", g -> {
            EsUiTest.openEditorWithProject(g);
            g.teardown("take the edited sequence back out", ctx -> {
                var sequences = EsUiTest.fileProvider(SequenceResource.INSTANCE);
                IResourcePath path = ctx.get(PATH);
                if (sequences != null && path != null && sequences.hasResource(path)) {
                    sequences.removeResource(path);
                }
            });
            g.settleMs(300)
                    .step(
                            "open a sequence with the props as its role's stand-in",
                            ctx -> ctx.put(
                                    PATH,
                                    EsUiTest.addAndOpen(
                                            ctx,
                                            SequenceResource.INSTANCE,
                                            EDITED,
                                            Sequence.builder()
                                                    .duration(4f)
                                                    .role(
                                                            BODY,
                                                            ctx.<ResourceLocation>get(PREFAB)
                                                                    .toString(),
                                                            tracks -> {})
                                                    .build())));
            g.waitUntil("its tab", ctx -> ctx.exists("#es_sequence_view")).settleMs(500);

            EsUiTest.clickPoint(g, "the + on the role's row", ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_")));
            g.waitUntil("its menu", ctx -> !menuSays(ctx, ".__menu_leaf-node__").isEmpty())
                    .check("⭐ each renderer of the stand-in is offered, and no material kind on its own", ctx -> {
                        List<String> leaves = menuSays(ctx, ".__menu_leaf-node__");
                        List<String> branches = menuSays(ctx, ".__menu_branch-node__");
                        ctx.log("offered " + leaves + " and " + branches);
                        return branches.contains(rendererOn(PAIR))
                                && branches.contains(rendererOn(GLOWING))
                                && !leaves.contains(says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()))
                                && !leaves.contains(says(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA.nameKey()));
                    });
            EsUiTest.hoverMenuBranch(g, "the pair's renderer", rendererOn(PAIR));
            g.waitUntil(
                    "its materials, and its data",
                    ctx -> menuSays(ctx, ".__menu_branch-node__")
                                    .contains(says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()))
                            && menuSays(ctx, ".__menu_leaf-node__")
                                    .contains(says(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA.nameKey())));
            EsUiTest.hoverMenuBranch(
                    g, "its material parameters", says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()));
            g.waitUntil("⭐ all its materials, or one slot's, each slot by its material", ctx -> {
                List<String> leaves = menuSays(ctx, ".__menu_leaf-node__");
                ctx.log("slots " + leaves);
                return leaves.contains(says("es.sequence.material_slot.all"))
                        && leaves.stream().anyMatch(leaf -> isSlot(leaf, 0))
                        && leaves.stream().anyMatch(leaf -> isSlot(leaf, 1))
                        && leaves.stream().noneMatch(leaf -> isSlot(leaf, 2));
            });
            EsUiTest.clickMenuLeaf(g, "the second slot", "1: SeqMatGlow");
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a row keying the second slot, a channel for each number its material has, by name",
                            ctx -> {
                                SequenceDocument.Row row = row(ctx, SequenceRowTypes.MATERIAL_PARAMETERS);
                                if (row == null) {
                                    return false;
                                }
                                List<String> channels = labels(row);
                                ctx.log("slot " + SequenceRowTypes.materialSlotOf(row) + ", channels " + channels
                                        + " of "
                                        + row.children.stream()
                                                .map(child -> child.type.id())
                                                .toList());
                                return SequenceRowTypes.materialSlotOf(row) == 1
                                        && channels.equals(List.of(BuiltinShaders.TINT, BuiltinShaders.EMISSION_COLOR))
                                        && row.children.stream()
                                                .allMatch(
                                                        child -> child.type.id().equals("material_color"));
                            })
                    .check("and the timeline calls it by its renderer and slot", ctx -> {
                        SequenceDocument.Row row = row(ctx, SequenceRowTypes.MATERIAL_PARAMETERS);
                        String called = new SequenceTracks.TrackRow("named", row, body(ctx), 1, List.of())
                                .displayName()
                                .getString();
                        ctx.log("the row is called " + called);
                        return called.equals(rendererOn(PAIR) + ": "
                                + says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()) + " ("
                                + Component.translatable("es.sequence.material_slot.index", 1)
                                        .getString()
                                + ")");
                    });
            g.step("key its emission colour", ctx -> keyAt(ctx, BuiltinShaders.EMISSION_COLOR, 1f));
            g.timeoutMs(10_000).waitUntil("⭐ its first key starts from the material's own colour", ctx -> {
                SequenceDocument.Row channel = channel(ctx, SequenceRowTypes.MATERIAL_PARAMETERS, 1);
                if (channel == null || channel.points.size() != 1) {
                    return false;
                }
                float[] key = numbers(channel.points.getFirst(), 4);
                ctx.log("keyed at " + Arrays.toString(key));
                return Arrays.equals(key, new float[] {0.25f, 0.5f, 0f, 1f});
            });
            g.step("pick the key, as a click on it does", ctx -> inspectKey(ctx, BuiltinShaders.EMISSION_COLOR, 1f));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ its Details: one colour, picked as a material's is, not four numbers", ctx -> {
                        List<HDRColorConfigurator> colours = inInspector(ctx, HDRColorConfigurator.class);
                        boolean red = inInspector(ctx, NumberConfigurator.class).stream()
                                .anyMatch(row -> says("es.sequence.field.red").equals(labelOf(row)));
                        float[] shown = colours.size() == 1
                                ? floats(colours.getFirst().getValue().toVector4f())
                                : null;
                        ctx.log(colours.size() + " colour row(s), showing " + Arrays.toString(shown)
                                + ", a Red number row " + red);
                        return shown != null && near(shown, new float[] {0.25f, 0.5f, 0f, 1f}) && !red;
                    })
                    .step("pick red in it", ctx -> {
                        HDRColorConfigurator colour =
                                inInspector(ctx, HDRColorConfigurator.class).getFirst();
                        colour.show();
                        colour.colorSelector.setColor(0xFFFF0000, true);
                        colour.hide();
                    })
                    .waitUntil("⭐ the key's four numbers are the colour picked", ctx -> {
                        float[] key = numbers(
                                channel(ctx, SequenceRowTypes.MATERIAL_PARAMETERS, 1)
                                        .points
                                        .getFirst(),
                                4);
                        ctx.log("keyed at " + Arrays.toString(key));
                        return near(key, new float[] {1f, 0f, 0f, 1f});
                    })
                    .step(
                            "undo the pick",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("⭐ one undo takes the pick back", ctx -> {
                        float[] key = numbers(
                                channel(ctx, SequenceRowTypes.MATERIAL_PARAMETERS, 1)
                                        .points
                                        .getFirst(),
                                4);
                        ctx.log("keyed at " + Arrays.toString(key));
                        return Arrays.equals(key, new float[] {0.25f, 0.5f, 0f, 1f});
                    });
            g.step(
                    "pick the row, for its Details",
                    ctx -> selectRow(ctx, materialRows(ctx).getFirst()));
            g.timeoutMs(10_000).waitUntil("its slot field offers all materials and each slot", ctx -> {
                List<?> slots = offered(ctx, "es_sequence_material_slot");
                ctx.log("its slot field offers " + slots);
                return List.of(MeshRendererBase.ALL_SLOTS, 0, 1).equals(slots);
            });
            EsUiTest.clickPoint(
                    g, "the + on the role's row, for a second row", ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_")));
            g.waitUntil(
                    "its menu", ctx -> menuSays(ctx, ".__menu_branch-node__").contains(rendererOn(PAIR)));
            EsUiTest.hoverMenuBranch(g, "the pair's renderer", rendererOn(PAIR));
            g.waitUntil("its materials", ctx -> menuSays(ctx, ".__menu_branch-node__")
                    .contains(says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey())));
            EsUiTest.hoverMenuBranch(
                    g, "its material parameters", says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()));
            g.waitUntil("⭐ the second slot, which the row keys, is not offered again", ctx -> {
                List<String> leaves = menuSays(ctx, ".__menu_leaf-node__");
                ctx.log("slots " + leaves);
                return leaves.contains(says("es.sequence.material_slot.all"))
                        && leaves.stream().anyMatch(leaf -> isSlot(leaf, 0))
                        && leaves.stream().noneMatch(leaf -> isSlot(leaf, 1));
            });
            EsUiTest.clickMenuLeaf(g, "all its materials", says("es.sequence.material_slot.all"));
            g.timeoutMs(10_000)
                    .waitUntil("two rows", ctx -> materialRows(ctx).size() == 2)
                    .step(
                            "pick the first row again",
                            ctx -> selectRow(ctx, materialRows(ctx).getFirst()))
                    .waitUntil(
                            "⭐ its slot field offers each slot, but not all materials, which the new row keys", ctx -> {
                                List<?> slots = offered(ctx, "es_sequence_material_slot");
                                ctx.log("the first's slot field offers " + slots);
                                return List.of(0, 1).equals(slots);
                            })
                    .step(
                            "save the pair's mesh again with a third sphere, these Details up",
                            ctx -> ShaderGraphScenario.write(
                                    ctx, MeshResource.INSTANCE, "SeqMatPair", spheres("SeqMatPair", 3)))
                    .waitUntil("⭐ the Details up offer its third slot at once", ctx -> {
                        List<?> slots = offered(ctx, "es_sequence_material_slot");
                        ctx.log("with three spheres, the first's slot field offers " + slots);
                        return List.of(0, 1, 2).equals(slots);
                    });
            EsUiTest.clickPoint(g, "the + once more", ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_")));
            g.waitUntil(
                    "its menu", ctx -> menuSays(ctx, ".__menu_branch-node__").contains(rendererOn(GLOWING)));
            EsUiTest.hoverMenuBranch(g, "the glowing sphere's renderer", rendererOn(GLOWING));
            g.waitUntil("its materials", ctx -> menuSays(ctx, ".__menu_branch-node__")
                    .contains(says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey())));
            EsUiTest.hoverMenuBranch(
                    g, "its material parameters", says(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()));
            g.waitUntil("its slots", ctx -> menuSays(ctx, ".__menu_leaf-node__")
                    .contains(says("es.sequence.material_slot.all")));
            EsUiTest.clickMenuLeaf(g, "all its materials", says("es.sequence.material_slot.all"));
            g.timeoutMs(10_000)
                    .waitUntil("three rows", ctx -> materialRows(ctx).size() == 3)
                    .step(
                            "pick the pair's all-materials row",
                            ctx -> selectRow(ctx, materialRows(ctx).get(1)))
                    .waitUntil(
                            "⭐ its renderer field leaves out the sphere, whose materials another row keys all of;"
                                    + " its slot field the slot the first row keys",
                            ctx -> {
                                List<?> renderers = offered(ctx, "es_sequence_renderer");
                                List<?> slots = offered(ctx, "es_sequence_material_slot");
                                ctx.log("renderers " + renderers + ", slots " + slots);
                                return List.of(PAIR_RENDERER).equals(renderers)
                                        && List.of(MeshRendererBase.ALL_SLOTS, 0, 2)
                                                .equals(slots);
                            })
                    .step("undo both rows, and save the mesh back as it was", ctx -> {
                        EsUiTest.editor(ctx).historyView.undo();
                        EsUiTest.editor(ctx).historyView.undo();
                        ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "SeqMatPair", spheres("SeqMatPair", 2));
                    })
                    .waitUntil(
                            "the first row alone again",
                            ctx -> materialRows(ctx).size() == 1);
            g.step(
                    "save its material again on a shader with a number more, the sequence open",
                    ctx -> ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, "SeqMatGlow", glowing(GLOW_MORE)));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the open sequence lists that number at once", ctx -> {
                        List<String> channels = labels(materialRows(ctx).getFirst());
                        ctx.log("with the number more, channels " + channels);
                        return channels.equals(List.of(BuiltinShaders.TINT, BuiltinShaders.EMISSION_COLOR, EXTRA));
                    })
                    .step(
                            "save it back as it was",
                            ctx -> ShaderGraphScenario.write(
                                    ctx, MaterialResource.INSTANCE, "SeqMatGlow", glowing(GLOW)))
                    .waitUntil("⭐ the number gone again, the keyed colour kept", ctx -> {
                        SequenceDocument.Row row = materialRows(ctx).getFirst();
                        ctx.log("back, channels " + labels(row));
                        return labels(row).equals(List.of(BuiltinShaders.TINT, BuiltinShaders.EMISSION_COLOR))
                                && row.children.get(1).points.size() == 1;
                    });
            g.step("make another edit and take it back", ctx -> {
                SequenceDocument document = view(ctx).state().document;
                view(ctx).edit("es.sequence.edit.duration", () -> document.setDuration(document.duration() + 1));
                EsUiTest.editor(ctx).historyView.undo();
            });
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the channels in their material's order still, the keyed one among them", ctx -> {
                        SequenceDocument.Row row = row(ctx, SequenceRowTypes.MATERIAL_PARAMETERS);
                        SequenceDocument.Row keyed = channel(ctx, SequenceRowTypes.MATERIAL_PARAMETERS, 1);
                        ctx.log("channels " + (row == null ? null : labels(row)));
                        return row != null
                                && labels(row).equals(List.of(BuiltinShaders.TINT, BuiltinShaders.EMISSION_COLOR))
                                && keyed.points.size() == 1;
                    })
                    .step(
                            "undo the key",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("the channel unkeyed again, still listed", ctx -> {
                        SequenceDocument.Row keyed = channel(ctx, SequenceRowTypes.MATERIAL_PARAMETERS, 1);
                        return keyed != null && keyed.points.isEmpty();
                    })
                    .step(
                            "undo the row",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "⭐ an undo takes the row out",
                            ctx -> row(ctx, SequenceRowTypes.MATERIAL_PARAMETERS) == null);

            EsUiTest.clickPoint(g, "the + on the role's row again", ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_")));
            g.waitUntil(
                    "its menu", ctx -> menuSays(ctx, ".__menu_branch-node__").contains(rendererOn(GLOWING)));
            EsUiTest.hoverMenuBranch(g, "the glowing sphere's renderer", rendererOn(GLOWING));
            g.waitUntil("its data", ctx -> menuSays(ctx, ".__menu_leaf-node__")
                    .contains(says(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA.nameKey())));
            EsUiTest.clickMenuLeaf(
                    g, "its custom primitive data", says(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA.nameKey()));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a row with a channel for the run its material reads, by where it starts and what reads it",
                            ctx -> {
                                SequenceDocument.Row row = row(ctx, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA);
                                if (row == null) {
                                    return false;
                                }
                                ctx.log("channels " + labels(row));
                                return labels(row)
                                                .equals(List.of(
                                                        "[" + GLOW_AT + "] " + BuiltinShaders.EMISSION_COLOR,
                                                        "[" + SPARE_AT + "] " + SPARE))
                                        && row.children.get(0).type.id().equals("custom_data_color")
                                        && row.children.get(1).type.id().equals("custom_data_vector3");
                            });
            g.step("key it", ctx -> keyAt(ctx, "[" + GLOW_AT + "] " + BuiltinShaders.EMISSION_COLOR, 1f));
            g.timeoutMs(10_000).waitUntil("⭐ its first key starts from what the renderer holds there", ctx -> {
                SequenceDocument.Row channel = channel(ctx, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA, 0);
                if (channel == null || channel.points.size() != 1) {
                    return false;
                }
                float[] key = numbers(channel.points.getFirst(), 4);
                ctx.log("keyed at " + Arrays.toString(key));
                return Arrays.equals(key, new float[] {0.5f, 0f, 0.25f, 1f});
            });
            String spare = "[" + SPARE_AT + "] " + SPARE;
            g.step("key the vector, and pick that key", ctx -> {
                keyAt(ctx, spare, 1f);
                inspectKey(ctx, spare, 1f);
            });
            g.timeoutMs(10_000)
                    .waitUntil("⭐ its Details: one vector of three numbers", ctx -> {
                        Configurator vector = vectorRow(ctx);
                        List<NumberConfigurator> numbers =
                                vector == null ? List.of() : collect(vector, NumberConfigurator.class);
                        ctx.log("a vector row " + (vector != null) + " of " + numbers.size() + " numbers, showing "
                                + numbers.stream()
                                        .map(NumberConfigurator::getValue)
                                        .toList());
                        return numbers.size() == 3
                                && numbers.stream()
                                        .allMatch(number -> number.getValue().floatValue() == 0f);
                    })
                    .step("type 2 for its Y", ctx -> collect(vectorRow(ctx), NumberConfigurator.class)
                            .get(1)
                            .textField
                            .setText("2", true))
                    .waitUntil("⭐ the key's Y is 2, the rest as they were", ctx -> {
                        float[] key = numbers(
                                channel(ctx, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA, 1)
                                        .points
                                        .getFirst(),
                                3);
                        ctx.log("keyed at " + Arrays.toString(key));
                        return Arrays.equals(key, new float[] {0f, 2f, 0f});
                    })
                    .step("undo the Y", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("⭐ one undo takes it back", ctx -> {
                        float[] key = numbers(
                                channel(ctx, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA, 1)
                                        .points
                                        .getFirst(),
                                3);
                        ctx.log("keyed at " + Arrays.toString(key));
                        return Arrays.equals(key, new float[] {0f, 0f, 0f});
                    });
            g.step("undo both keys and the row", ctx -> {
                for (int i = 0; i < 3; i++) {
                    EsUiTest.editor(ctx).historyView.undo();
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil("⭐ both taken back", ctx -> row(ctx, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA) == null);
            g.step("close the editor", ctx -> ctx.mc().setScreen(null));
        });
    }

    /** What a double click on a channel's lane does, there. */
    private static void keyAt(TestContext ctx, String label, float time) {
        var timeline = view(ctx).timeline();
        ClipTrack row = trackOf(ctx, label);
        ((PointLaneEditor<?>) row.editor()).addAt(timeline, row, timeline.stateOf(row), time);
    }

    /** What a click on a channel's key does: it alone selected, its Details shown. */
    private static void inspectKey(TestContext ctx, String label, float time) {
        var timeline = view(ctx).timeline();
        ClipTrack row = trackOf(ctx, label);
        float x = timeline.timeToScreenX(time);
        timeline.dropSelections();
        row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
        timeline.inspectSelection();
    }

    private static ClipTrack trackOf(TestContext ctx, String label) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.TrackRow track
                    && track.row().label.equals(label)) {
                return row;
            }
        }
        throw new IllegalStateException("no channel " + label + " in the timeline");
    }

    private static List<SequenceDocument.Row> materialRows(TestContext ctx) {
        return body(ctx).rows.stream()
                .filter(row -> row.type == SequenceRowTypes.MATERIAL_PARAMETERS)
                .toList();
    }

    /** What a click on a track's name does: its Details shown. */
    private static void selectRow(TestContext ctx, SequenceDocument.Row row) {
        for (ClipTrack track : view(ctx).timeline().rows()) {
            if (track instanceof SequenceTracks.TrackRow shown && shown.row() == row) {
                view(ctx).timeline().selectTrack(track);
                return;
            }
        }
        throw new IllegalStateException("no track of " + row.type.id() + " in the timeline");
    }

    /** What the Details field of that id offers, or null while none is up. */
    @Nullable
    private static List<?> offered(TestContext ctx, String id) {
        for (SelectorConfigurator<?> field : inInspector(ctx, SelectorConfigurator.class)) {
            if (id.equals(field.getId())) {
                return field.selector.getCandidates();
            }
        }
        return null;
    }

    /** The sequence view's own Inspector shows what is picked on its timeline. */
    private static <T> List<T> inInspector(TestContext ctx, Class<T> type) {
        return collect(view(ctx), type);
    }

    @Nullable
    private static Configurator vectorRow(TestContext ctx) {
        for (Configurator row : inInspector(ctx, Configurator.class)) {
            if (says("es.sequence.field.vector").equals(labelOf(row))) {
                return row;
            }
        }
        return null;
    }

    private static <T> List<T> collect(@Nullable UIElement root, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (root != null) {
            for (UIElement child : root.getChildren()) {
                if (type.isInstance(child)) {
                    found.add(type.cast(child));
                }
                found.addAll(collect(child, type));
            }
        }
        return found;
    }

    @Nullable
    private static String labelOf(Configurator row) {
        return row.getLabel() == null ? null : row.getLabel().getString();
    }

    private static float[] floats(Vector4f vector) {
        return new float[] {vector.x, vector.y, vector.z, vector.w};
    }

    private static boolean near(float[] actual, float[] expected) {
        boolean near = actual.length == expected.length;
        for (int i = 0; near && i < expected.length; i++) {
            near = Math.abs(actual[i] - expected[i]) < 1e-4f;
        }
        return near;
    }

    private static float[] numbers(SequenceDocument.Point point, int count) {
        float[] numbers = new float[count];
        for (int i = 0; i < count; i++) {
            numbers[i] = point.number(SequenceRowTypes.parameterChannel(i));
        }
        return numbers;
    }

    // ------------------------------------------------------------------------------------------- helpers

    /** Black but for its own emission colour. */
    private static MaterialData glowing(ShaderDescription shader) {
        return MaterialData.defaultMaterial("SeqMatGlow")
                .withShader(shader.id())
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0f, 0f, 0f, 1f))
                .withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(0.25f, 0.5f, 0f, 1f));
    }

    /** Spheres side by side, a slot each. */
    private static Mesh spheres(String name, int count) {
        SubMesh sphere = IrisPbrScenario.uvSphere(name, 0.85f, 32, 20).submesh(0);
        SubMesh[] each = new SubMesh[count];
        for (int i = 0; i < count; i++) {
            each[i] = moved(sphere, i, -1.1f + 2.2f * i);
        }
        return new Mesh(name, new String[0], new Matrix4f[0], each);
    }

    private static SubMesh moved(SubMesh sphere, int slot, float x) {
        float[] positions = sphere.positions().clone();
        for (int i = 0; i < positions.length; i += 3) {
            positions[i] += x;
        }
        return new SubMesh(slot, positions, sphere.normals(), sphere.uv0(), null, null, null, sphere.indices());
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }

    /** This client's renderer on the object of that name, or null while the props have not arrived. */
    @Nullable
    private static MeshRendererBase renderer(TestContext ctx, String object) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        for (var entity : level.entitiesForRendering()) {
            PrefabInstance tree = entity == ctx.mc().player ? null : ESEntityRuntime.instance(entity, ESMount.BODY);
            MeshRendererBase found = tree == null
                    ? null
                    : tree.root()
                            .getComponentInChildren(
                                    MeshRendererBase.class,
                                    renderer -> object.equals(renderer.owner().name()));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static SequencePlayer playing(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (SequencePlayer each : Sequences.playing(ctx.mc().level)) {
            if (!each.isFinished()) {
                return each;
            }
        }
        return null;
    }

    private static int playingHere(TestContext ctx) {
        int count = 0;
        if (ctx.mc().level != null) {
            for (SequencePlayer each : Sequences.playing(ctx.mc().level)) {
                if (!each.isFinished()) {
                    count++;
                }
            }
        }
        return count;
    }

    private static float at(float[] data, int index) {
        return index < data.length ? data[index] : 0f;
    }

    private static SequenceEditorView view(TestContext ctx) {
        return ctx.el("#es_sequence_view").as(SequenceEditorView.class);
    }

    private static SequenceDocument.Slot body(TestContext ctx) {
        return view(ctx).state().document.slot(BODY);
    }

    @Nullable
    private static SequenceDocument.Row row(TestContext ctx, Object type) {
        for (SequenceDocument.Row row : body(ctx).rows) {
            if (row.type == type) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static SequenceDocument.Row channel(TestContext ctx, Object type, int index) {
        SequenceDocument.Row row = row(ctx, type);
        return row == null || row.children.size() <= index ? null : row.children.get(index);
    }

    private static List<String> labels(SequenceDocument.Row row) {
        return row.children.stream().map(child -> child.label).toList();
    }

    /** A slot's menu entry: the slot, then its material by the name it shows under, no folder or file kind. */
    private static boolean isSlot(String leaf, int slot) {
        return leaf.equals(Component.translatable("es.sequence.material_slot.named", slot, "SeqMatGlow")
                .getString());
    }

    private static String says(String key) {
        return Component.translatable(key).getString();
    }

    /** A renderer as the + menu and the timeline name it. */
    private static String rendererOn(String object) {
        return ESComponents.of("mesh_renderer").label().getString() + " (" + object + ")";
    }

    private static ClipTrack header(TestContext ctx) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.Header header
                    && header.slot() != null
                    && header.slot().name.equals(BODY)) {
                return row;
            }
        }
        throw new IllegalStateException("the timeline has no header for " + BODY);
    }

    private static String headerId(TestContext ctx, String what) {
        return view(ctx).timeline().idPrefix() + what + ClipTimelineContext.safeKey(header(ctx));
    }

    private static List<String> menuSays(TestContext ctx, String selector) {
        List<String> said = new ArrayList<>();
        for (var ref : ctx.query().select(selector).list()) {
            said.add(EsUiTest.textOf(ref.element()));
        }
        return said;
    }

    private static float @Nullable [] shownAt(TestContext ctx, String selector) {
        if (!ctx.exists(selector)) {
            return null;
        }
        UIElement element = ctx.el(selector).as(UIElement.class);
        var bounds = ElementBounds.of(element);
        return bounds.isEmpty() || !element.isDisplayed() ? null : new float[] {bounds.centerX(), bounds.centerY()};
    }

    // ---- pixels, as NativeImage packs them: ABGR

    private static boolean near(int abgr, int r, int g, int b) {
        return Math.abs((abgr & 0xFF) - r) <= 12
                && Math.abs(((abgr >> 8) & 0xFF) - g) <= 12
                && Math.abs(((abgr >> 16) & 0xFF) - b) <= 12;
    }

    private static int count(int[] screen, IntPredicate match) {
        int count = 0;
        for (int abgr : screen) {
            if (match.test(abgr)) {
                count++;
            }
        }
        return count;
    }
}
