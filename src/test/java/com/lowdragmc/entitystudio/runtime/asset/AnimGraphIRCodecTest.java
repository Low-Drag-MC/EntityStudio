package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

/** Round-trip semantics for {@link AnimGraphIRCodec} (arrays compared structurally, order preserved). */
public class AnimGraphIRCodecTest {

    /**
     * A four-wide type {@code core} does not define, derived rather than registered. The bake path stores type ids,
     * so a type the animation system was never told about has to survive one.
     */
    private static final VarType CUSTOM = EsVarTypes.of(EsVarTypes.handleFor(Vector4f.class));

    /** A zero-width type: no numbers to round-trip, only its identity and its place in the layout. */
    private static final VarType REFERENCE = EsVarTypes.of(EsVarTypes.handleFor(Runnable.class));

    /**
     * A reference type nothing registered (its mod was removed) must come back zero-width. Inferring width from the
     * {@code defaultN} keys is wrong here with no symptom: a scalar and a reference both write one {@code default}, so
     * the reference would take a float slot at width 1 and push every later variable onto somebody else's value. The
     * variable after it carries a distinctive number so that failure shows.
     */
    @Test
    void anAbsentReferenceTypeComesBackWithoutTakingASlot() {
        UUID out = UUID.randomUUID();
        IRGraph graph = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(new IRNode(out, "anim.output_pose", Map.of())),
                List.of(),
                List.of(IRVariable.reference("gone", REFERENCE), new IRVariable("after", VarType.FLOAT, 7.5f)),
                Map.of());

        CompoundTag tag = AnimGraphIRCodec.write(graph);
        // rewrite the type id to something nothing will ever register, exactly as removing the mod
        // that defined it would leave the file
        tag.getList("variables", 10).getCompound(0).putString("typeId", "somemod:absent_ref");

        IRGraph loaded = AnimGraphIRCodec.read(tag);
        assertEquals(
                0, loaded.variables().get(0).type().width(), "an absent reference type must not claim a float slot");
        assertEquals(
                7.5f,
                loaded.variables().get(1).defaultValue(),
                1e-6f,
                "and the variable after it must keep its own value");
    }

    @Test
    void roundTripPreservesEverything() {
        UUID out = UUID.randomUUID();
        UUID seq = UUID.randomUUID();
        UUID smNode = UUID.randomUUID();
        UUID entry = UUID.randomUUID();
        UUID idle = UUID.randomUUID();
        UUID walk = UUID.randomUUID();
        UUID result = UUID.randomUUID();
        UUID get = UUID.randomUUID();

        IRGraph rule = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.TRANSITION_RULE,
                List.of(
                        new IRNode(result, "rule.result", Map.of()),
                        new IRNode(get, "var.get", Map.of("var", "speed"))),
                List.of(new IRWire(get, "out", result, "in")),
                List.of(),
                Map.of());

        IRGraph stateBody = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(new IRNode(UUID.randomUUID(), "anim.output_pose", Map.of())),
                List.of(),
                List.of(),
                Map.of());

        IRGraph sm = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.STATE_MACHINE,
                List.of(
                        new IRNode(entry, "sm.entry", Map.of()),
                        new IRNode(idle, "sm.state", Map.of("name", "Idle")),
                        new IRNode(walk, "sm.state", Map.of("name", "Walk"))),
                List.of(
                        new IRWire(entry, "out", idle, "in"),
                        new IRWire(
                                idle,
                                "out",
                                walk,
                                "in",
                                Map.of("duration", 0.25f, "hasExitTime", true, "exitTime", 0.9f, "priority", 3),
                                "rule0")),
                List.of(),
                Map.of("rule0", rule, idle.toString(), stateBody, walk.toString(), stateBody));

        IRGraph root = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(
                        new IRNode(out, "anim.output_pose", Map.of()),
                        new IRNode(
                                seq,
                                "anim.sequence_player",
                                Map.of("clip", "walk", "loop", "Once", "startPosition", 0.5f, "pin.playRate", 2f)),
                        new IRNode(
                                smNode,
                                "anim.layered_blend_per_bone",
                                Map.of(
                                        "layers", 1,
                                        "layer0.bones", new String[] {"arm", "spine"},
                                        "layer0.depths", new int[] {0, -1},
                                        "weightsDebug", new float[] {0.25f, 0.75f},
                                        "enabled", true))),
                List.of(new IRWire(seq, "pose", out, "result")),
                List.of(
                        new IRVariable("speed", VarType.FLOAT, 1.5f),
                        new IRVariable("jump", VarType.BOOL, 0f),
                        // components deliberately all different: writing only the first used to
                        // survive this test because equality compared identities
                        new IRVariable("facing", VarType.VECTOR, new float[] {0.25f, -2f, 1f}),
                        // a type core does not define, at a width nothing here was written for (see CUSTOM)
                        new IRVariable("tint", CUSTOM, new float[] {0.1f, 0.2f, 0.3f, 0.4f}),
                        // a reference: no numbers; its type and its place in the layout must survive
                        IRVariable.reference("mount", REFERENCE)),
                Map.of(smNode.toString(), sm));

        CompoundTag tag = AnimGraphIRCodec.write(root);
        IRGraph loaded = AnimGraphIRCodec.read(tag);
        assertGraphEquals(root, loaded);
    }

    /** A variable that does not say its type is a malformed entry, not a Float. */
    @Test
    void aVariableWithoutATypeIdIsRejected() {
        IRGraph graph = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(new IRNode(UUID.randomUUID(), "anim.output_pose", Map.of())),
                List.of(),
                List.of(new IRVariable("speed", VarType.INT, 3f)),
                Map.of());
        CompoundTag tag = AnimGraphIRCodec.write(graph);
        tag.getList("variables", 10).getCompound(0).remove("typeId");
        assertThrows(IllegalArgumentException.class, () -> AnimGraphIRCodec.read(tag));
    }

    /**
     * A layer's fades (design doc 92 §3.4) come back as written, and a layer without any is written exactly as before
     * they existed: no {@code blend} entry, so updating the mod leaves an exported graph byte for byte the same.
     */
    @Test
    void layerFadesRoundTripAndAreAbsentWhenUnset() {
        IRGraph body = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.LAYER,
                List.of(new IRNode(UUID.randomUUID(), "anim.output_pose", Map.of())),
                List.of(),
                List.of(),
                Map.of());
        IRLayer faded = new IRLayer("UpperBody", List.of("Base"), new IRLayerBlend(0.2f, "fastArm", 0.35f, ""));
        IRLayer halfSet = new IRLayer("Hands", List.of(), new IRLayerBlend(-1f, "", 0f, "slow"));
        IRLayer plain = IRLayer.of("Legs", "Base");
        IRGraph root = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(new IRNode(UUID.randomUUID(), "anim.output_pose", Map.of())),
                List.of(),
                List.of(),
                Map.of(
                        IRGraph.layerKey("UpperBody"),
                        body,
                        IRGraph.layerKey("Hands"),
                        body,
                        IRGraph.layerKey("Legs"),
                        body),
                RootMotionMode.DEFAULT,
                List.of(faded, halfSet, plain));

        CompoundTag tag = AnimGraphIRCodec.write(root);
        IRGraph loaded = AnimGraphIRCodec.read(tag);
        assertEquals(List.of(faded, halfSet, plain), loaded.layers());
        assertEquals(faded.blend(), loaded.layers().get(0).blend(), "the record's equality includes the fades");
        assertEquals(halfSet.blend(), loaded.layers().get(1).blend());
        assertTrue(loaded.layers().get(2).blend().isNone());

        ListTag layers = tag.getList("layers", Tag.TAG_COMPOUND);
        assertFalse(layers.getCompound(2).contains("blend"), "nothing written for a layer without fades");
        CompoundTag half = layers.getCompound(1).getCompound("blend");
        assertFalse(half.contains("inTime"), "an unset side is left out, not written as -1");
        assertEquals(0f, half.getFloat("outTime"));

        // a graph saved before the fades existed: no blend entry at all reads as none
        layers.getCompound(0).remove("blend");
        assertTrue(AnimGraphIRCodec.read(tag).layers().get(0).blend().isNone());
    }

    @Test
    void unsupportedOptionTypeRejected() {
        IRGraph bad = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(new IRNode(UUID.randomUUID(), "anim.output_pose", Map.of("weird", 3.0d))),
                List.of(),
                List.of(),
                Map.of());
        assertThrows(IllegalArgumentException.class, () -> AnimGraphIRCodec.write(bad));
    }

    private static void assertGraphEquals(IRGraph expected, IRGraph actual) {
        assertEquals(expected.irVersion(), actual.irVersion());
        assertEquals(expected.graphType(), actual.graphType());
        assertEquals(expected.nodes().size(), actual.nodes().size());
        for (int i = 0; i < expected.nodes().size(); i++) {
            IRNode e = expected.nodes().get(i);
            IRNode a = actual.nodes().get(i);
            assertEquals(e.id(), a.id());
            assertEquals(e.typeId(), a.typeId());
            assertValueMapEquals(e.options(), a.options());
        }
        assertEquals(expected.wires().size(), actual.wires().size());
        for (int i = 0; i < expected.wires().size(); i++) {
            IRWire e = expected.wires().get(i);
            IRWire a = actual.wires().get(i);
            assertEquals(e.fromNode(), a.fromNode());
            assertEquals(e.fromPort(), a.fromPort());
            assertEquals(e.toNode(), a.toNode());
            assertEquals(e.toPort(), a.toPort());
            assertEquals(e.nestedKey(), a.nestedKey());
            assertValueMapEquals(e.attrs(), a.attrs());
        }
        assertEquals(expected.variables(), actual.variables());
        assertEquals(expected.nested().keySet(), actual.nested().keySet());
        for (String key : expected.nested().keySet()) {
            assertGraphEquals(expected.nested().get(key), actual.nested().get(key));
        }
    }

    private static void assertValueMapEquals(Map<String, Object> expected, Map<String, Object> actual) {
        assertEquals(expected.keySet(), actual.keySet());
        for (String key : expected.keySet()) {
            Object e = expected.get(key);
            Object a = actual.get(key);
            if (e instanceof int[] ints) {
                assertArrayEquals(ints, (int[]) a, key);
            } else if (e instanceof float[] floats) {
                assertArrayEquals(floats, (float[]) a, 0f, key);
            } else if (e instanceof String[] strings) {
                assertArrayEquals(strings, (String[]) a, key);
            } else {
                assertEquals(e, a, key);
            }
        }
    }
}
