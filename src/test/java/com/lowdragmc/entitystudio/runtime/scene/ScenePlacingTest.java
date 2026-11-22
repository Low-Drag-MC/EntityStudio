package com.lowdragmc.entitystudio.runtime.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Where a placed clip's box goes turned and mirrored, what a placement keeps, and a scene's marks (doc 65 §10.20). */
class ScenePlacingTest {

    /** A clip 3 across, 2 high and 5 deep with every cell empty: only its box is used. */
    private static SceneClip clip() {
        Vec3i size = new Vec3i(3, 2, 5);
        int[] cells = new int[3 * 2 * 5];
        Arrays.fill(cells, -1);
        return SceneClip.of("box", size, new BlockState[0], cells, Map.of(), List.of());
    }

    private static void assertBox(BoundingBox box, int minX, int minZ, int maxX, int maxZ) {
        assertEquals(
                new BoundingBox(minX, 0, minZ, maxX, 1, maxZ), box, "the box turned and mirrored about its corner");
    }

    /**
     * Turned about its near corner as vanilla turns a structure: a quarter clockwise takes (x, z) to (-z, x), so 3
     * across and 5 deep becomes 5 across (-4..0) and 3 deep (0..2); mirrored left to right, z runs back; front to back,
     * x does.
     */
    @Test
    void itsBoxIsTurnedAndMirroredAboutItsCorner() {
        SceneClip clip = clip();
        assertBox(clip.atZero(Rotation.NONE, Mirror.NONE), 0, 0, 2, 4);
        assertBox(clip.atZero(Rotation.CLOCKWISE_90, Mirror.NONE), -4, 0, 0, 2);
        assertBox(clip.atZero(Rotation.CLOCKWISE_180, Mirror.NONE), -2, -4, 0, 0);
        assertBox(clip.atZero(Rotation.COUNTERCLOCKWISE_90, Mirror.NONE), 0, -2, 4, 0);
        assertBox(clip.atZero(Rotation.NONE, Mirror.LEFT_RIGHT), 0, -4, 2, 0);
        assertBox(clip.atZero(Rotation.NONE, Mirror.FRONT_BACK), -2, 0, 0, 4);
    }

    /** Whatever it is turned to, the box it fills starts at the anchor, and the clip's corner goes where that needs. */
    @Test
    void itsBoxStartsAtTheAnchor() {
        SceneClip clip = clip();
        BlockPos anchor = new BlockPos(10, 64, -7);
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                BoundingBox box = clip.boxAt(anchor, rotation, mirror);
                assertEquals(anchor, new BlockPos(box.minX(), box.minY(), box.minZ()), rotation + " " + mirror);
                boolean across = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
                assertEquals(across ? 5 : 3, box.getXSpan(), rotation + " " + mirror);
                assertEquals(across ? 3 : 5, box.getZSpan(), rotation + " " + mirror);
            }
        }
        // a quarter clockwise: the near corner of the box is the clip's (0, 0, 4), so its origin is 4 further along x
        assertEquals(new BlockPos(14, 64, -7), clip.origin(anchor, Rotation.CLOCKWISE_90, Mirror.NONE));
    }

    /**
     * A placement written and read back is the same: its objects, anchors and what is kept for later, with their names
     * and tags, the saves too.
     */
    @Test
    void aPlacementReadsBackAsItWasWritten() {
        UUID pig = UUID.randomUUID();
        UUID pigNow = UUID.randomUUID();
        UUID spot = UUID.randomUUID();
        UUID patrol = UUID.randomUUID();
        UUID boss = UUID.randomUUID();
        CompoundTag bossSave = new CompoundTag();
        bossSave.putString("id", "minecraft:zombie");
        ScenePlacements table = new ScenePlacements();
        ScenePlacement written = new ScenePlacement(
                table,
                3,
                ResourceLocation.fromNamespaceAndPath("es", "arenas/wither"),
                new BoundingBox(1, 2, 3, 10, 20, 30),
                Rotation.CLOCKWISE_90,
                Mirror.FRONT_BACK,
                Map.of(pig, pigNow),
                List.of(
                        new ScenePlacement.Anchor(
                                spot, "boss_spot", List.of("start"), new Vec3(1.5, 2, -3.5), 90f, 10f),
                        new ScenePlacement.Anchor(patrol, "p1", List.of("patrol"), new Vec3(4, 2, 4), 0f, 0f)),
                List.of(new ScenePlacement.Later(
                        new ScenePlacement.Kept(boss, "the boss", List.of("wave_2")), bossSave)));
        written.setSceneOrigin(new Vec3(6.5, -60.25, 2.75), 90f);
        ScenePlacement read = ScenePlacement.read(table, written.write());
        assertNotNull(read);
        assertEquals(3, read.id());
        assertEquals(written.scene(), read.scene());
        assertEquals(written.box(), read.box());
        assertEquals(Rotation.CLOCKWISE_90, read.rotation());
        assertEquals(Mirror.FRONT_BACK, read.mirror());
        assertEquals(Map.of(pig, pigNow), read.objects());
        assertEquals(written.anchors(), read.anchors());
        assertEquals(Optional.of(written.anchors().getFirst()), read.anchor("boss_spot"));
        assertEquals(List.of(written.anchors().get(1)), read.anchorsTagged("patrol"));
        assertEquals(List.of(new ScenePlacement.Kept(boss, "the boss", List.of("wave_2"))), read.later());
        assertEquals(new Vec3(6.5, -60.25, 2.75), read.sceneOrigin(), "where the scene's own origin was put");
        assertEquals(90f, read.sceneOriginYaw());
        assertEquals(written.write(), read.write(), "the saves kept for later too");
    }

    /**
     * Bounds as wide as a scene may be fit and one wider do not, nor do bounds whose span overflows an int (to 0 for
     * MIN..MAX, negative for ±2^30): each would hold every chunk column across them loaded.
     */
    @Test
    void boundsWiderThanAnIntCanCountDoNotFit() {
        int width = SceneSettings.MAX_WIDTH;
        assertTrue(SceneSettings.fitsWidth(new BoundingBox(0, 0, 0, width - 1, 0, width - 1)));
        assertFalse(SceneSettings.fitsWidth(new BoundingBox(0, 0, 0, width, 0, 0)));
        assertFalse(SceneSettings.fitsWidth(new BoundingBox(0, 0, 0, 0, 0, width)));
        assertFalse(SceneSettings.fitsWidth(new BoundingBox(Integer.MIN_VALUE, 0, 0, Integer.MAX_VALUE, 0, 0)));
        assertFalse(SceneSettings.fitsWidth(new BoundingBox(0, 0, -(1 << 30), 0, 0, 1 << 30)));
    }

    /** A scene's spawn anchor is saved with its settings; one written before it had none has none. */
    @Test
    void theSpawnAnchorIsASetting() {
        UUID anchor = UUID.randomUUID();
        SceneSettings settings = SceneSettings.DEFAULT.withSpawn(Optional.of(anchor));
        assertEquals(settings, SceneSettings.read(settings.write()));
        CompoundTag older = SceneSettings.DEFAULT.write();
        older.remove("spawn");
        assertEquals(Optional.empty(), SceneSettings.read(older).spawn());
    }

    /** The scene's marks are the entity's own tags; taken off what a world gets, its riders' too, its own tags kept. */
    @Test
    void theMarksAreTagsTakenOffWhatAWorldGets() {
        CompoundTag rider = new CompoundTag();
        rider.put("Tags", tags(SceneObjects.SPAWN_LATER));
        ListTag riders = new ListTag();
        riders.add(rider);
        CompoundTag save = new CompoundTag();
        save.put("Tags", tags("boss", SceneObjects.EDITOR_ONLY, SceneObjects.SPAWN_LATER));
        save.put("Passengers", riders);
        assertTrue(SceneObjects.isMarked(save, SceneObjects.EDITOR_ONLY));
        assertTrue(SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER));
        SceneObjects.unmarked(save);
        assertFalse(SceneObjects.isMarked(save, SceneObjects.EDITOR_ONLY));
        assertFalse(SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER));
        assertEquals(tags("boss"), save.getList("Tags", 8), "its own tag kept");
        assertFalse(
                save.getList("Passengers", 10).getCompound(0).contains("Tags"),
                "a rider's marks gone, and its tags with them when there is nothing else");
    }

    private static ListTag tags(String... names) {
        ListTag list = new ListTag();
        for (String name : names) {
            list.add(StringTag.valueOf(name));
        }
        return list;
    }
}
