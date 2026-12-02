package com.lowdragmc.entitystudio.runtime.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * What the editor asks for and what the server answers read back as they were written: the scene a Scene stage is made
 * of (doc 65 §10.22) and the spot a scene's own starts at (§10.23) with them, or none.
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
    void aRequestKeepsItsSceneAndWhereItStarts() {
        var onScene = SimulationPayloads.Request.start(
                PREFAB, SimulationMode.PLACE_LIVING, SimulationStage.SCENE_FILE, SimulationStage.Options.scene(SCENE));
        assertEquals(onScene, roundTrip(SimulationPayloads.Request.STREAM_CODEC, onScene));
        var fromCamera = SimulationPayloads.Request.start(
                SimulationPayloads.NO_PREFAB,
                SimulationMode.PLAY,
                SimulationStage.SCENE,
                SimulationStage.Options.from(
                        new SceneEditing.Spot(new Vec3(-12.25, -58.5, 30_000_000.75), 93.5f, -12f)));
        assertEquals(fromCamera, roundTrip(SimulationPayloads.Request.STREAM_CODEC, fromCamera));
        var stop = SimulationPayloads.Request.of(SimulationPayloads.Action.STOP);
        assertEquals(stop, roundTrip(SimulationPayloads.Request.STREAM_CODEC, stop));
    }

    @Test
    void theOptionsKeepHowThePrefabIsWorn() {
        var asItSays = SimulationStage.Options.NONE;
        assertEquals(ESObject.WORN_AS_AUTO, asItSays.wornAs());
        assertEquals(asItSays, roundTrip(SimulationStage.Options.STREAM_CODEC, asItSays));
        var asSkin = SimulationStage.Options.NONE.withWornAs(ESMountFlags.SKIN);
        assertEquals(asSkin, roundTrip(SimulationStage.Options.STREAM_CODEC, asSkin));
        var asAdditive = SimulationStage.Options.NONE.withWornAs(ESMountFlags.ADDITIVE);
        assertEquals(
                ESMountFlags.ADDITIVE,
                roundTrip(SimulationStage.Options.STREAM_CODEC, asAdditive).wornAs(),
                "additive is a choice, not the same as saying nothing");
        var everything = new SimulationStage.Options(
                Optional.of(SCENE),
                Optional.of(new SceneEditing.Spot(new Vec3(4.5, -60, -7.25), 180f, 30f)),
                ESMountFlags.REPLACE | ESMountFlags.FIT_HOST);
        assertEquals(everything, roundTrip(SimulationStage.Options.STREAM_CODEC, everything));
        var request = SimulationPayloads.Request.start(PREFAB, SimulationMode.PLAY, SimulationStage.FLAT, asSkin);
        assertEquals(request, roundTrip(SimulationPayloads.Request.STREAM_CODEC, request));
    }

    @Test
    void aSpotThatIsNoPlaceIsTold() {
        assertTrue(new SceneEditing.Spot(new Vec3(1, 2, 3), 4f, 5f).finite());
        assertFalse(new SceneEditing.Spot(new Vec3(Double.NaN, 2, 3), 4f, 5f).finite());
        assertFalse(new SceneEditing.Spot(new Vec3(1, Double.POSITIVE_INFINITY, 3), 4f, 5f).finite());
        assertFalse(new SceneEditing.Spot(new Vec3(1, 2, 3), Float.NaN, 5f).finite());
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
                SCENE.toString(),
                List.of());
        assertEquals(onScene, roundTrip(SimulationPayloads.State.STREAM_CODEC, onScene));
        assertEquals(
                SimulationPayloads.State.INACTIVE,
                roundTrip(SimulationPayloads.State.STREAM_CODEC, SimulationPayloads.State.INACTIVE));
    }
}
