package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * A renderer's material values set tick after tick are drawn between the ticks ({@code withParameterValues}): which
 * sets move and from where, what each kind of parameter draws part of the way between two ticks, and that nothing is
 * made again while nothing moves. The ticks and where a frame is between them are driven here as the client's driver
 * drives them; the client's own ticks and frames, and the pixels they draw, are the uitest's ({@code es_shader_graph}).
 */
@GameTestHolder(EntityStudio.MODID)
public final class MaterialParameterSmoothingGameTest {

    private static final String BATCH = "material_smoothing";

    private static final String AMOUNT = "Amount";
    private static final String OFFSET = "Offset";
    private static final String WEIGHTS = "Weights";
    private static final String TINT = "Tint";

    /** A shader with one parameter of each kind a number can be set on, and a texture. */
    private static final ShaderDescription SHADER = new ShaderDescription(
            "estest:smoothing",
            List.of(
                    MaterialParam.scalar(AMOUNT, 0f, 0f, 1f),
                    new MaterialParam(OFFSET, MaterialParamType.VEC3, MaterialValue.vec3(0f, 0f, 0f), 0f, 0f, null),
                    new MaterialParam(
                            WEIGHTS, MaterialParamType.VEC4, MaterialValue.vec4(0f, 0f, 0f, 0f), 0f, 0f, null),
                    MaterialParam.color(TINT, 1f, 1f, 1f, 1f),
                    MaterialParam.texture(BuiltinShaders.BASE_COLOR)),
            BuiltinShaders.LIT.defaults());

    /** How far into the tick the frame being drawn is, as the client's timer says. */
    private static float along = 1f;

    private MaterialParameterSmoothingGameTest() {}

    /**
     * Set in a tick and the tick before it, a number is drawn between the two by how far into the tick the frame is,
     * from what the earlier tick left to the latest the later one set; set alone, after a tick that left it, or during a
     * frame, it shows at once. Vectors and colours move channel by channel, a texture never.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aValueSetTickAfterTickIsDrawnBetweenThem(GameTestHelper helper) {
        ESCommonComponents.register();
        Shaders.register(SHADER);
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData pass = material("smoothing");
        FrameTime.install(() -> along);
        try {
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.2f));
            assertEq(helper, "the first value shows at once", 0.2f, amount(renderer, pass, 0f), 1e-6f);
            tick(() -> {
                renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.5f);
                renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.6f);
            });
            assertEq(helper, "set again a tick later, at the tick's start", 0.2f, amount(renderer, pass, 0f), 1e-6f);
            assertEq(helper, "a quarter of the way", 0.3f, amount(renderer, pass, 0.25f), 1e-6f);
            assertEq(
                    helper,
                    "half way, to the later of two set in the one tick",
                    0.4f,
                    amount(renderer, pass, 0.5f),
                    1e-6f);
            assertEq(helper, "the whole tick in, what it set", 0.6f, amount(renderer, pass, 1f), 0f);
            tick(() -> {});
            assertEq(helper, "the tick after, which sets nothing, holds it", 0.6f, amount(renderer, pass, 0.5f), 0f);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 1f));
            assertEq(
                    helper,
                    "set after a tick that left it alone, it shows at once",
                    1f,
                    amount(renderer, pass, 0f),
                    0f);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0f));
            assertEq(helper, "and moves again from there", 0.5f, amount(renderer, pass, 0.5f), 1e-6f);
            // between ticks: what an animation's notify sets during a frame
            renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.8f);
            assertEq(helper, "set during a frame, that frame draws it", 0.8f, amount(renderer, pass, 0.5f), 0f);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.4f));
            assertEq(
                    helper,
                    "and the tick after a frame set it does not move from there",
                    0.4f,
                    amount(renderer, pass, 0f),
                    0f);

            tick(() -> {
                renderer.setVectorParameterValueOnMaterials(OFFSET, new Vector3f(0f, 0f, 0f));
                renderer.setVectorParameterValueOnMaterials(WEIGHTS, new Vector3f(0f, 0f, 0f));
                renderer.setColorParameterValueOnMaterials(TINT, new Vector4f(1f, 1f, 1f, 1f));
                renderer.setTextureParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, "estest_first");
            });
            tick(() -> {
                renderer.setVectorParameterValueOnMaterials(OFFSET, new Vector3f(2f, 4f, 6f));
                renderer.setVectorParameterValueOnMaterials(WEIGHTS, new Vector3f(1f, 2f, 3f));
                renderer.setColorParameterValueOnMaterials(TINT, new Vector4f(0f, 0f, 1f, 0.5f));
                renderer.setTextureParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, "estest_second");
            });
            along = 0.5f;
            MaterialData half = renderer.withParameterValues(pass);
            assertFloats(helper, "a vector moves channel by channel", new float[] {1f, 2f, 3f}, half, OFFSET);
            assertFloats(
                    helper,
                    "a four-channel one too, its alpha 1 throughout",
                    new float[] {0.5f, 1f, 1.5f, 1f},
                    half,
                    WEIGHTS);
            assertFloats(helper, "a colour, its alpha too", new float[] {0.5f, 0.5f, 1f, 0.75f}, half, TINT);
            assertEq(
                    helper,
                    "a texture does not: the later shows at once",
                    "estest_second",
                    half.baseColor().ref());
            assertEq(
                    helper,
                    "and a number not set in the tick holds",
                    0.4f,
                    half.param(AMOUNT).asFloat(),
                    0f);
            assertTrue(helper, "the material asset is untouched", pass.params().isEmpty());
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * What a draw asks per pass per frame is made once: while nothing moves, never again whatever the frame, and a value
     * set tick after tick to what it already is moves nothing; while one moves, once per frame however often the frame
     * asks, and the material it stops at is the one it would have had without moving.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void nothingIsMadeAgainWhileNothingMoves(GameTestHelper helper) {
        ESCommonComponents.register();
        Shaders.register(SHADER);
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData pass = material("smoothing");
        MaterialData overlay = material("smoothing_overlay");
        FrameTime.install(() -> along);
        try {
            assertTrue(helper, "with nothing set, the pass as it is", renderer.withParameterValues(pass) == pass);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.2f));
            along = 0.3f;
            MaterialData still = renderer.withParameterValues(pass);
            along = 0.7f;
            assertTrue(helper, "nothing moving, every frame the same one", renderer.withParameterValues(pass) == still);
            for (int i = 0; i < 3; i++) {
                tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.2f));
                assertTrue(
                        helper,
                        "set to what it holds tick after tick, nothing is made again",
                        renderer.withParameterValues(pass) == still);
            }

            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.6f));
            along = 0.5f;
            MaterialData moving = renderer.withParameterValues(pass);
            assertTrue(
                    helper,
                    "asked again in one frame (an overlay's pass, a shadow's), the same one",
                    renderer.withParameterValues(pass) == moving);
            MaterialData overlaid = renderer.withParameterValues(overlay);
            assertTrue(
                    helper,
                    "another pass gets its own, at the same point",
                    overlaid != moving
                            && overlaid.param(AMOUNT).asFloat()
                                    == moving.param(AMOUNT).asFloat());
            along = 0.6f;
            assertTrue(helper, "the next frame is drawn further on", renderer.withParameterValues(pass) != moving);
            along = 1f;
            MaterialData arrived = renderer.withParameterValues(pass);
            tick(() -> {});
            along = 0.5f;
            assertTrue(
                    helper,
                    "stopped, the same one it arrived at, made once",
                    renderer.withParameterValues(pass) == arrived
                            && arrived.param(AMOUNT).asFloat() == 0.6f);

            // A lenient ceiling, not a benchmark: what would fail it is a cost that grows wrong (a copy per value per
            // value), which is orders over it. The figure itself goes to the log.
            MeshRendererComponent busy = new MeshRendererComponent();
            tick(() -> setThree(busy, 0f));
            tick(() -> setThree(busy, 1f));
            int frames = 20_000;
            long started = System.nanoTime();
            for (int frame = 0; frame < frames; frame++) {
                along = (frame % 997) / 997f;
                busy.withParameterValues(pass);
                busy.withParameterValues(overlay);
            }
            long movingNanos = System.nanoTime() - started;
            tick(() -> {});
            started = System.nanoTime();
            for (int frame = 0; frame < frames; frame++) {
                along = (frame % 997) / 997f;
                busy.withParameterValues(pass);
                busy.withParameterValues(overlay);
            }
            long stillNanos = System.nanoTime() - started;
            EntityStudio.LOGGER.info(
                    "material values over two passes, per frame: three moving {} ns, still {} ns",
                    movingNanos / frames,
                    stillNanos / frames);
            assertTrue(
                    helper,
                    "three moving values on two passes cost microseconds a frame, not milliseconds",
                    movingNanos / frames < 200_000);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * With the renderer's Smooth Parameters off, a value set tick after tick shows as it is set; turned off while one is
     * on its way, it is drawn where it was set from the next frame; turned back on, values move again from the second
     * tick that sets them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void withSmoothingOffEveryValueShowsAtOnce(GameTestHelper helper) {
        ESCommonComponents.register();
        Shaders.register(SHADER);
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData pass = material("smoothing");
        FrameTime.install(() -> along);
        try {
            assertTrue(helper, "on unless turned off", renderer.smoothsParameters());
            renderer.setSmoothParameters(false);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.2f));
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.6f));
            assertEq(helper, "off, set tick after tick, at once", 0.6f, amount(renderer, pass, 0.5f), 0f);
            tick(() -> setThree(renderer, 0f));
            tick(() -> setThree(renderer, 1f));
            along = 0.5f;
            MaterialData off = renderer.withParameterValues(pass);
            assertFloats(helper, "a vector too", new float[] {1f, 1f, 1f}, off, OFFSET);
            assertFloats(helper, "and a colour", new float[] {1f, 1f, 1f, 1f}, off, TINT);

            renderer.setSmoothParameters(true);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.2f));
            assertEq(helper, "back on, the first tick's shows at once", 0.2f, amount(renderer, pass, 0f), 0f);
            tick(() -> renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.6f));
            assertEq(helper, "and the second tick's moves", 0.4f, amount(renderer, pass, 0.5f), 1e-6f);
            renderer.setSmoothParameters(false);
            assertEq(helper, "turned off on its way, where it was set", 0.6f, amount(renderer, pass, 0.5f), 0f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /** Only the thread running the tick is in it: a server's thread, beside the client's, sets nothing that moves. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onlyTheTickingThreadIsInTheTick(GameTestHelper helper) {
        AtomicLong elsewhere = new AtomicLong(Long.MIN_VALUE);
        FrameTime.beginTick();
        try {
            assertTrue(helper, "this thread is in it", FrameTime.tickInProgress() == FrameTime.ticks());
            Thread other = new Thread(() -> elsewhere.set(FrameTime.tickInProgress()), "estest-other-thread");
            other.start();
            other.join(5_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            FrameTime.endTick();
        }
        assertEq(helper, "another thread is not", FrameTime.NO_TICK, elsewhere.get());
        assertEq(helper, "and nobody is once it ends", FrameTime.NO_TICK, FrameTime.tickInProgress());
        helper.succeed();
    }

    /**
     * A value set on one slot is drawn on that slot's passes over what is set on all of them, and on no other slot's;
     * taken back, the slot draws what is set on all again. With nothing set on a slot, a slot's pass is the one every
     * slot gets, made no second time.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aValueSetOnOneSlotIsDrawnOverTheOnesSetOnAll(GameTestHelper helper) {
        ESCommonComponents.register();
        Shaders.register(SHADER);
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData pass = material("slots");
        renderer.setScalarParameterValueOnMaterials(AMOUNT, 0.2f);
        assertTrue(
                helper,
                "nothing on a slot: its pass is every slot's",
                renderer.withParameterValues(1, pass) == renderer.withParameterValues(pass));

        int before = renderer.materialParameterVersion();
        renderer.setMaterialParameterValue(1, AMOUNT, new float[] {0.7f});
        renderer.setMaterialParameterValue(1, TINT, new float[] {0f, 0f, 1f, 0.5f});
        renderer.setMaterialParameterValue(1, OFFSET, new float[] {1f, 2f, 3f, 1f});
        assertTrue(helper, "a value set is a change", renderer.materialParameterVersion() != before);
        MaterialData second = renderer.withParameterValues(1, pass);
        assertEq(helper, "⭐ the slot's own number", 0.7f, second.param(AMOUNT).asFloat(), 0f);
        assertFloats(helper, "its colour", new float[] {0f, 0f, 1f, 0.5f}, second, TINT);
        assertFloats(helper, "a vector, as many numbers as it has", new float[] {1f, 2f, 3f}, second, OFFSET);
        assertTrue(helper, "made once", renderer.withParameterValues(1, pass) == second);
        MaterialData first = renderer.withParameterValues(0, pass);
        assertEq(
                helper,
                "⭐ another slot draws what is set on all",
                0.2f,
                first.param(AMOUNT).asFloat(),
                0f);
        assertFloats(helper, "and the material's own colour", new float[] {1f, 1f, 1f, 1f}, first, TINT);
        assertEq(
                helper,
                "as every slot's pass does",
                0.2f,
                renderer.withParameterValues(pass).param(AMOUNT).asFloat(),
                0f);
        assertTrue(helper, "the material asset is untouched", pass.params().isEmpty());

        assertFloats(
                helper,
                "what is set on it, read back",
                new float[] {0.7f},
                renderer.getMaterialParameterValue(1, AMOUNT, true));
        assertTrue(helper, "nothing set on the other", renderer.getMaterialParameterValue(0, AMOUNT, true) == null);
        assertTrue(
                helper,
                "a number is not the vector of its name",
                renderer.getMaterialParameterValue(1, AMOUNT, false) == null);
        assertFloats(
                helper,
                "what is set on all, read back",
                new float[] {0.2f},
                renderer.getMaterialParameterValue(MeshRendererBase.ALL_SLOTS, AMOUNT, true));
        renderer.getMaterialParameterValue(1, AMOUNT, true)[0] = 9f;
        assertFloats(helper, "a copy", new float[] {0.7f}, renderer.getMaterialParameterValue(1, AMOUNT, true));

        int set = renderer.materialParameterVersion();
        renderer.setMaterialParameterValue(1, AMOUNT, new float[] {0.7f});
        assertEq(helper, "set to what it was, no change", set, renderer.materialParameterVersion());
        renderer.setMaterialParameterValue(1, AMOUNT, new float[] {0.1f, 0.2f});
        assertEq(
                helper,
                "two numbers are neither a number nor a vector: nothing set",
                set,
                renderer.materialParameterVersion());
        renderer.setMaterialParameterValue(-7, AMOUNT, new float[] {0.3f});
        assertFloats(
                helper,
                "a slot below the first is every slot",
                new float[] {0.3f},
                renderer.getMaterialParameterValue(MeshRendererBase.ALL_SLOTS, AMOUNT, true));

        renderer.clearMaterialParameterValue(1, AMOUNT, true);
        assertEq(
                helper,
                "⭐ taken back, the slot draws what is set on all",
                0.3f,
                renderer.withParameterValues(1, pass).param(AMOUNT).asFloat(),
                0f);
        assertFloats(
                helper,
                "and keeps the rest of its own",
                new float[] {0f, 0f, 1f, 0.5f},
                renderer.withParameterValues(1, pass),
                TINT);
        int cleared = renderer.materialParameterVersion();
        renderer.clearMaterialParameterValue(1, AMOUNT, true);
        assertEq(helper, "taken back twice, no change", cleared, renderer.materialParameterVersion());
        renderer.clearMaterialParameterValue(1, TINT, false);
        renderer.clearMaterialParameterValue(1, OFFSET, false);
        assertTrue(
                helper,
                "nothing on a slot again: every slot's pass",
                renderer.withParameterValues(1, pass) == renderer.withParameterValues(pass));
        renderer.clearMaterialParameterValue(MeshRendererBase.ALL_SLOTS, AMOUNT, true);
        assertTrue(helper, "nothing set at all: the pass as it is", renderer.withParameterValues(1, pass) == pass);
        helper.succeed();
    }

    /** A value set on one slot tick after tick is drawn between the ticks as one set on all is. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aValueOnOneSlotIsDrawnBetweenTicksToo(GameTestHelper helper) {
        ESCommonComponents.register();
        Shaders.register(SHADER);
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData pass = material("slot_smoothing");
        FrameTime.install(() -> along);
        try {
            tick(() -> renderer.setMaterialParameterValue(0, AMOUNT, new float[] {0.2f}));
            tick(() -> renderer.setMaterialParameterValue(0, AMOUNT, new float[] {0.6f}));
            along = 0.5f;
            MaterialData half = renderer.withParameterValues(0, pass);
            assertEq(helper, "⭐ half way", 0.4f, half.param(AMOUNT).asFloat(), 1e-6f);
            along = 0.75f;
            MaterialData further = renderer.withParameterValues(0, pass);
            assertEq(
                    helper,
                    "and further on the next frame",
                    0.5f,
                    further.param(AMOUNT).asFloat(),
                    1e-6f);
            assertEq(
                    helper,
                    "another slot has nothing of it",
                    0f,
                    renderer.withParameterValues(1, pass).param(AMOUNT).asFloat(),
                    0f);
            assertTrue(helper, "made once in a frame", renderer.withParameterValues(0, pass) == further);
            along = 1f;
            assertEq(
                    helper,
                    "⭐ the whole tick in, what it set, not the frame before's",
                    0.6f,
                    renderer.withParameterValues(0, pass).param(AMOUNT).asFloat(),
                    0f);
            tick(() -> {});
            along = 0.5f;
            assertEq(
                    helper,
                    "⭐ half way through the tick after, nothing set in it: still what it set",
                    0.6f,
                    renderer.withParameterValues(0, pass).param(AMOUNT).asFloat(),
                    0f);
            renderer.setSmoothParameters(false);
            tick(() -> renderer.setMaterialParameterValue(0, AMOUNT, new float[] {1f}));
            along = 0.5f;
            assertEq(
                    helper,
                    "smoothing off, what the tick set",
                    1f,
                    renderer.withParameterValues(0, pass).param(AMOUNT).asFloat(),
                    0f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    private static void assertFloats(GameTestHelper helper, String label, float[] expected, float[] actual) {
        boolean near = actual != null && actual.length == expected.length;
        for (int i = 0; near && i < expected.length; i++) {
            near = Math.abs(actual[i] - expected[i]) < 1e-6f;
        }
        assertTrue(
                helper, label + ": expected " + Arrays.toString(expected) + ", got " + Arrays.toString(actual), near);
    }

    private static MaterialData material(String name) {
        return new MaterialData(name, SHADER.id(), Map.of(), RenderStateOverrides.NONE);
    }

    /** One client tick, as the client's driver brackets it. */
    private static void tick(Runnable sets) {
        FrameTime.beginTick();
        try {
            sets.run();
        } finally {
            FrameTime.endTick();
        }
    }

    private static void setThree(MeshRendererComponent renderer, float value) {
        renderer.setScalarParameterValueOnMaterials(AMOUNT, value);
        renderer.setVectorParameterValueOnMaterials(OFFSET, new Vector3f(value, value, value));
        renderer.setColorParameterValueOnMaterials(TINT, new Vector4f(value, value, value, 1f));
    }

    private static float amount(MeshRendererComponent renderer, MaterialData pass, float at) {
        along = at;
        return renderer.withParameterValues(pass).param(AMOUNT).asFloat();
    }

    private static void assertFloats(
            GameTestHelper helper, String label, float[] expected, MaterialData drawn, String parameter) {
        float[] actual = drawn.param(parameter).floats();
        boolean near = actual.length == expected.length;
        for (int i = 0; near && i < expected.length; i++) {
            near = Math.abs(actual[i] - expected[i]) < 1e-6f;
        }
        assertTrue(
                helper, label + ": expected " + Arrays.toString(expected) + ", got " + Arrays.toString(actual), near);
    }
}
