package com.lowdragmc.entitystudio.runtime.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * An edit level's id goes with what names its steps: the state the editor is told, each step, and the undo and redo it
 * asks for — read back as they were written.
 */
class SceneEditPayloadsTest {

    private static final UUID LEVEL = UUID.fromString("3f2a8c1e-5b7d-4e9a-a1c3-0d6f8e2b4a71");
    private static final ResourceLocation DIMENSION = ResourceLocation.fromNamespaceAndPath("es", "scene/abcd1234_0");

    private static <T> T roundTrip(StreamCodec<ByteBuf, T> codec, T value) {
        ByteBuf buffer = Unpooled.buffer();
        codec.encode(buffer, value);
        T read = codec.decode(buffer);
        assertEquals(0, buffer.readableBytes(), "all of it read");
        return read;
    }

    @Test
    void anUndoAndARedoNameTheLevelOfTheirStep() {
        var undo = SceneEditPayloads.Request.undo(LEVEL, 7);
        assertEquals(undo, roundTrip(SceneEditPayloads.Request.STREAM_CODEC, undo));
        assertEquals(Optional.of(LEVEL), undo.level());
        var redo = SceneEditPayloads.Request.redo(LEVEL, 7);
        assertEquals(redo, roundTrip(SceneEditPayloads.Request.STREAM_CODEC, redo));
        var close = SceneEditPayloads.Request.close();
        assertEquals(close, roundTrip(SceneEditPayloads.Request.STREAM_CODEC, close));
        assertEquals(Optional.empty(), close.level());
    }

    @Test
    void theStateAndAStepCarryTheLevelsId() {
        var editing = new SceneEditPayloads.State(
                true,
                Optional.of(ResourceLocation.fromNamespaceAndPath("es", "arenas/wither")),
                Optional.of(new SceneEditPayloads.EditLevel(DIMENSION, LEVEL)),
                3,
                "",
                "");
        assertEquals(editing, roundTrip(SceneEditPayloads.State.STREAM_CODEC, editing));
        assertEquals(
                SceneEditPayloads.State.IDLE,
                roundTrip(SceneEditPayloads.State.STREAM_CODEC, SceneEditPayloads.State.IDLE));
        var step = new SceneEditPayloads.Step(LEVEL, 2, 3, "es.scene.history.place", "block.minecraft.oak_planks", "");
        assertEquals(step, roundTrip(SceneEditPayloads.Step.STREAM_CODEC, step));
    }
}
