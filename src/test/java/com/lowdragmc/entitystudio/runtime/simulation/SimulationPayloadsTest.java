package com.lowdragmc.entitystudio.runtime.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Optional;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * What the editor asks for and what the server answers read back as they were written: the scene a Scene stage is made
 * of (doc 65 §10.22) with them, or none.
 */
class SimulationPayloadsTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "walker");
    private static final ResourceLocation SCENE = ResourceLocation.fromNamespaceAndPath("estest", "arenas/wither");

    private static <T> T roundTrip(StreamCodec<ByteBuf, T> codec, T value) {
        ByteBuf buffer = Unpooled.buffer();
        codec.encode(buffer, value);
        T read = codec.decode(buffer);
        assertEquals(0, buffer.readableBytes(), "all of it read");
        return read;
    }

    @Test
    void aRequestKeepsItsScene() {
        var onScene = SimulationPayloads.Request.start(
                PREFAB, SimulationMode.PLACE_LIVING, SimulationStage.SCENE_FILE, Optional.of(SCENE));
        assertEquals(onScene, roundTrip(SimulationPayloads.Request.STREAM_CODEC, onScene));
        var stop = SimulationPayloads.Request.of(SimulationPayloads.Action.STOP);
        assertEquals(stop, roundTrip(SimulationPayloads.Request.STREAM_CODEC, stop));
    }

    @Test
    void aStateKeepsItsSceneAndItsRefusal() {
        var onScene = new SimulationPayloads.State(
                true,
                PREFAB,
                SimulationMode.PLAY,
                SimulationStage.SCENE_FILE,
                Optional.of(SCENE),
                "es.simulation.refused.scene",
                SCENE.toString());
        assertEquals(onScene, roundTrip(SimulationPayloads.State.STREAM_CODEC, onScene));
        assertEquals(
                SimulationPayloads.State.INACTIVE,
                roundTrip(SimulationPayloads.State.STREAM_CODEC, SimulationPayloads.State.INACTIVE));
    }
}
