package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.SurfaceSupports;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Buildable colliders (doc 83): a box on a scene entity, its top at a whole block, met by vanilla as the faces of the
 * cells it fills. What holds on it, where a click puts a block, what drops when it goes and what stays while it is away.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BuildableSurfaceGameTest {

    /** A batch each: the slabs reach over three blocks, and a neighbour's would be met. */
    private static final String BATCH = "es_buildable_surface";

    /** Three blocks across and one high, its bottom on the cell it stands in: it fills x and z 2 to 5, y 3 to 4. */
    private static final ResourceLocation SLAB = ResourceLocation.fromNamespaceAndPath("estest", "buildable_slab");
    /** Half a block across in the middle of its cell: a middle to stand on, no rim. */
    private static final ResourceLocation POST = ResourceLocation.fromNamespaceAndPath("estest", "buildable_post");

    /** Where the slab stands: its cell's bottom middle. */
    private static final BlockPos SLAB_AT = new BlockPos(3, 3, 3);
    /** On the slab's top. */
    private static final BlockPos ON_TOP = new BlockPos(3, 4, 3);
    /** The empty cell under {@link #ON_TOP}, inside the slab. */
    private static final BlockPos INSIDE = new BlockPos(3, 3, 3);
    /** Against its east face. */
    private static final BlockPos EAST_OF = new BlockPos(5, 3, 3);
    /** Under its bottom, above the floor. */
    private static final BlockPos UNDER = new BlockPos(3, 2, 3);

    /** The slab as it is after its prefab was edited: the same box, not ticked Buildable. */
    private static final ResourceLocation PLAIN = ResourceLocation.fromNamespaceAndPath("estest", "plain_slab");

    /** A rigid body whose shape is a buildable box. */
    private static final ResourceLocation CRATE = ResourceLocation.fromNamespaceAndPath("estest", "buildable_crate");

    /** The slab two blocks high: y 3 to 5. */
    private static final ResourceLocation THICK = ResourceLocation.fromNamespaceAndPath("estest", "buildable_thick");

    /** A quarter of a block thick, its top the slab's: y 3.75 to 4. */
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath("estest", "buildable_sheet");

    static {
        Prefabs.register(SLAB, () -> surface(1.5f, 0.5f, 1.5f, true));
        Prefabs.register(POST, () -> surface(0.25f, 0.5f, 0.25f, true));
        Prefabs.register(PLAIN, () -> surface(1.5f, 0.5f, 1.5f, false));
        Prefabs.register(THICK, () -> surface(1.5f, 1.0f, 1.5f, true));
        Prefabs.register(SHEET, () -> {
            ESObject sheet = surface(1.5f, 0.125f, 1.5f, true);
            sheet.getComponent(ColliderComponent.class).offset().set(0f, 0.875f, 0f);
            return sheet;
        });
        Prefabs.register(CRATE, () -> {
            ESObject root = new ESObject("crate");
            root.addComponent(new RigidBodyComponent());
            root.addChild(surface(0.5f, 0.5f, 0.5f, true));
            return root;
        });
    }

    private BuildableSurfaceGameTest() {}

    private static ESObject surface(float hx, float hy, float hz, boolean buildable) {
        ESObject root = new ESObject("surface");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(hx, hy, hz);
        collider.offset().set(0f, hy, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(buildable);
        root.addComponent(collider);
        return root;
    }

    /**
     * {@code body} unloaded with its chunk and loaded back, as from the save: the same entity, its trees built again on
     * its first tick — from {@code prefab} instead, when given, as if its prefab had been edited meanwhile.
     */
    private static Entity reload(GameTestHelper helper, Entity body, @Nullable ResourceLocation prefab) {
        return back(helper, away(helper, body), prefab);
    }

    /** {@code body} unloaded with its chunk: away, not gone. What it saved, to come {@link #back}. */
    private static CompoundTag away(GameTestHelper helper, Entity body) {
        CompoundTag saved = new CompoundTag();
        assertTrue(helper, "the body saves", body.save(saved));
        body.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        return saved;
    }

    private static Entity back(GameTestHelper helper, CompoundTag saved, @Nullable ResourceLocation prefab) {
        ServerLevel level = helper.getLevel();
        Entity back = EntityType.loadEntityRecursive(saved, level, loaded -> loaded);
        assertTrue(helper, "and loads, the same", back != null && back.getUUID().equals(saved.getUUID("UUID")));
        level.addFreshEntity(back);
        if (prefab != null && back instanceof StudioEntity studio) {
            studio.setPrefabRef(prefab);
        }
        return back;
    }

    /** A mock player off the server's list again: discarded alone, it stays there, collecting every packet sent. */
    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private record Placed(StudioEntity body, ColliderComponent collider) {}

    private static Placed place(GameTestHelper helper, ResourceLocation prefab, BlockPos cell) {
        Vec3 at = helper.absoluteVec(new Vec3(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5));
        ColliderComponent[] found = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                prefab,
                at,
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> found[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "the surface's entity is in", body != null && found[0] != null);
        return new Placed(body, found[0]);
    }

    private static boolean ready(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return false;
        }
        ESGameTestHelpers.buildFloor(helper);
        return true;
    }

    private static BlockState at(GameTestHelper helper, BlockPos relative) {
        return helper.getLevel().getBlockState(helper.absolutePos(relative));
    }

    private static boolean survives(GameTestHelper helper, BlockState state, BlockPos relative) {
        return state.canSurvive(helper.getLevel(), helper.absolutePos(relative));
    }

    /** A click as a player's: {@code item} in hand, on {@code face} of {@code cell} at {@code where}. */
    private static void click(GameTestHelper helper, Item item, BlockPos cell, Direction face, Vec3 where) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        BlockHitResult hit = new BlockHitResult(helper.absoluteVec(where), face, helper.absolutePos(cell), false);
        player.getItemInHand(InteractionHand.MAIN_HAND).useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        leave(helper, player);
    }

    /** A torch put on the slab's top by a click, as a player puts one. */
    private static void torchOnTop(GameTestHelper helper) {
        click(helper, Items.TORCH, INSIDE, Direction.UP, new Vec3(3.5, 4.0, 3.5));
        assertTrue(
                helper,
                "the torch went on the top: " + at(helper, ON_TOP),
                at(helper, ON_TOP).is(Blocks.TORCH));
    }

    private static int torchesDropped(GameTestHelper helper) {
        AABB round = new AABB(helper.absolutePos(ON_TOP)).inflate(2);
        return helper.getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class, round, item -> item.getItem().is(Items.TORCH))
                .size();
    }

    /**
     * Every way a block asks what it hangs on or stands on: a face whole (a wall torch, a wall sign, snow, a vine), its
     * middle (a torch, a hanging lantern, a sign, a carpet, an item frame) and its rim (a rail) — and the rim not where
     * only the middle is there. Nothing spawns on it, though its top is sturdy, and the floor beside it is as it was.
     */
    @GameTest(template = "empty", batch = BATCH + "_holds", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSurfaceHoldsWhatABlockFaceWould(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        Placed post = place(helper, POST, new BlockPos(7, 3, 6));
        ServerLevel level = helper.getLevel();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "both are surfaces",
                        BuildableSurfaces.isSurface(slab.collider()) && BuildableSurfaces.isSurface(post.collider())))
                .thenExecute(() -> {
                    assertTrue(
                            helper, "a torch on the top", survives(helper, Blocks.TORCH.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "not off its edge",
                            !survives(helper, Blocks.TORCH.defaultBlockState(), new BlockPos(1, 4, 3)));
                    assertTrue(
                            helper,
                            "a wall torch on its east face",
                            survives(
                                    helper,
                                    Blocks.WALL_TORCH
                                            .defaultBlockState()
                                            .setValue(WallTorchBlock.FACING, Direction.EAST),
                                    EAST_OF));
                    assertTrue(
                            helper,
                            "but not facing away from it",
                            !survives(
                                    helper,
                                    Blocks.WALL_TORCH
                                            .defaultBlockState()
                                            .setValue(WallTorchBlock.FACING, Direction.WEST),
                                    EAST_OF));
                    assertTrue(
                            helper,
                            "a lantern hanging under it",
                            survives(
                                    helper,
                                    Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true),
                                    UNDER));
                    assertTrue(helper, "a rail on the top", survives(helper, Blocks.RAIL.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper, "a sign on the top", survives(helper, Blocks.OAK_SIGN.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "a sign on its east face",
                            survives(
                                    helper,
                                    Blocks.OAK_WALL_SIGN
                                            .defaultBlockState()
                                            .setValue(WallSignBlock.FACING, Direction.EAST),
                                    EAST_OF));
                    assertTrue(
                            helper,
                            "a banner on the top",
                            survives(helper, Blocks.WHITE_BANNER.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "a banner on its east face",
                            survives(
                                    helper,
                                    Blocks.WHITE_WALL_BANNER
                                            .defaultBlockState()
                                            .setValue(WallBannerBlock.FACING, Direction.EAST),
                                    EAST_OF));
                    assertTrue(helper, "a cake on the top", survives(helper, Blocks.CAKE.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "a cake with a candle on the top",
                            survives(helper, Blocks.CANDLE_CAKE.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "a carpet on the top",
                            survives(helper, Blocks.WHITE_CARPET.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "not off its edge",
                            !survives(helper, Blocks.WHITE_CARPET.defaultBlockState(), new BlockPos(1, 4, 3)));
                    assertTrue(helper, "snow on the top", survives(helper, Blocks.SNOW.defaultBlockState(), ON_TOP));
                    assertTrue(
                            helper,
                            "a vine on its east face",
                            survives(helper, Blocks.VINE.defaultBlockState().setValue(VineBlock.WEST, true), EAST_OF));
                    assertTrue(
                            helper,
                            "glow lichen on its east face",
                            survives(
                                    helper,
                                    Blocks.GLOW_LICHEN
                                            .defaultBlockState()
                                            .setValue(MultifaceBlock.getFaceProperty(Direction.WEST), true),
                                    EAST_OF));
                    ItemFrame frame = new ItemFrame(level, helper.absolutePos(EAST_OF), Direction.EAST);
                    assertTrue(helper, "an item frame on its east face", frame.survives());
                    BlockPos onPost = new BlockPos(7, 4, 6);
                    assertTrue(
                            helper,
                            "a torch on the post's middle",
                            survives(helper, Blocks.TORCH.defaultBlockState(), onPost));
                    assertTrue(
                            helper,
                            "no rail on a post with no rim",
                            !survives(helper, Blocks.RAIL.defaultBlockState(), onPost));
                    BlockPos inside = helper.absolutePos(INSIDE);
                    assertTrue(
                            helper,
                            "its top is sturdy",
                            Blocks.AIR.defaultBlockState().isFaceSturdy(level, inside, Direction.UP, SupportType.FULL));
                    assertTrue(
                            helper,
                            "and nothing spawns on it",
                            !Blocks.AIR.defaultBlockState().isValidSpawn(level, inside, EntityType.ZOMBIE));
                    assertTrue(
                            helper,
                            "the floor beside it is the floor",
                            survives(helper, Blocks.TORCH.defaultBlockState(), new BlockPos(0, 2, 0)));
                })
                .thenSucceed();
    }

    /**
     * Ticked off, Vanilla Aim ignored or not on at all, it holds nothing: the box alone is no block face.
     */
    @GameTest(template = "empty", batch = BATCH + "_not", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void onlyABuildableColliderThatBlocksVanillaAimHolds(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> slab.collider().setBuildable(false))
                .thenExecuteAfter(1, () -> {
                    assertTrue(helper, "unticked, no surface", !BuildableSurfaces.isSurface(slab.collider()));
                    assertTrue(
                            helper, "and no torch on it", !survives(helper, Blocks.TORCH.defaultBlockState(), ON_TOP));
                    slab.collider().setBuildable(true);
                    slab.collider().setResponse(CollisionChannels.VANILLA_AIM_ID, ChannelResponse.IGNORE);
                })
                .thenExecuteAfter(1, () -> {
                    assertTrue(
                            helper, "ignoring Vanilla Aim, no surface", !BuildableSurfaces.isSurface(slab.collider()));
                    assertTrue(
                            helper, "and no torch on it", !survives(helper, Blocks.TORCH.defaultBlockState(), ON_TOP));
                })
                .thenSucceed();
    }

    /**
     * A click on the top puts a block on it, not in the empty cell clicked; a click on its east face hangs a torch there;
     * a spawn egg's creature comes out on it. A click on empty air no surface is at is vanilla's.
     */
    @GameTest(template = "empty", batch = BATCH + "_click", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aClickOnASurfacePutsTheBlockInFrontOfIt(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    click(helper, Items.STONE, INSIDE, Direction.UP, new Vec3(3.5, 4.0, 3.5));
                    assertTrue(helper, "stone on the top", at(helper, ON_TOP).is(Blocks.STONE));
                    assertTrue(
                            helper,
                            "the cell clicked left empty",
                            at(helper, INSIDE).isAir());
                    click(helper, Items.TORCH, new BlockPos(4, 3, 3), Direction.EAST, new Vec3(5.0, 3.5, 3.5));
                    assertTrue(
                            helper,
                            "a wall torch on the east face: " + at(helper, EAST_OF),
                            at(helper, EAST_OF).is(Blocks.WALL_TORCH));
                    // near the edge, the cell's middle still on it but the click a hair from falling off
                    click(helper, Items.STONE, new BlockPos(2, 3, 2), Direction.UP, new Vec3(2.02, 4.0, 2.02));
                    assertTrue(
                            helper,
                            "stone on the corner",
                            at(helper, new BlockPos(2, 4, 2)).is(Blocks.STONE));
                    click(helper, Items.PIG_SPAWN_EGG, new BlockPos(4, 3, 4), Direction.UP, new Vec3(4.5, 4.0, 4.5));
                    Pig pig = helper
                            .getLevel()
                            .getEntitiesOfClass(
                                    Pig.class, new AABB(helper.absolutePos(new BlockPos(4, 3, 4))).inflate(1.5))
                            .stream()
                            .findFirst()
                            .orElse(null);
                    double top = helper.absoluteVec(new Vec3(0, 4, 0)).y;
                    assertTrue(
                            helper,
                            "the pig came out on the top: " + (pig == null ? "none" : pig.getY() + " for " + top),
                            pig != null && pig.getY() >= top - 1.0E-3);
                    // nowhere near a surface: vanilla puts a block into the air cell clicked
                    BlockPos air = new BlockPos(0, 6, 6);
                    click(helper, Items.STONE, air, Direction.UP, new Vec3(0.5, 7.0, 6.5));
                    assertTrue(
                            helper, "vanilla's own air click", at(helper, air).is(Blocks.STONE));
                    if (pig != null) {
                        pig.discard();
                    }
                })
                .thenSucceed();
    }

    /**
     * A right click on the top, as a player's through the game's own handling, is on the top and not on what is in the
     * cell under it: a lever there is not pulled, and stone in hand still goes on the top. Not where the block in the
     * cell is flush with the top, as a full one is: the click is on it.
     */
    @GameTest(template = "empty", batch = BATCH + "_behind", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aClickOnASurfaceLeavesWhatIsBehindItAlone(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        ServerLevel level = helper.getLevel();
        BlockPos inside = helper.absolutePos(INSIDE);
        Vec3 onTop = helper.absoluteVec(new Vec3(3.5, 4.0, 3.5));
        BlockHitResult hit = new BlockHitResult(onTop, Direction.UP, inside, false);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    // not told to its neighbours: nothing holds the lever or the wheat there
                    level.setBlock(
                            inside,
                            Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR),
                            Block.UPDATE_CLIENTS);
                    assertTrue(
                            helper,
                            "the click is on the top",
                            BuildableSurfaces.clicked(level, inside, Direction.UP, onTop));
                    ServerPlayer player = helper.makeMockServerPlayerInLevel();
                    player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
                    assertTrue(
                            helper,
                            "an empty hand does not pull the lever",
                            !at(helper, INSIDE).getValue(LeverBlock.POWERED));
                    ItemStack stand = new ItemStack(Items.ARMOR_STAND);
                    player.setItemInHand(InteractionHand.MAIN_HAND, stand);
                    player.gameMode.useItemOn(player, level, stand, InteractionHand.MAIN_HAND, hit);
                    AABB onIt = new AABB(helper.absolutePos(ON_TOP));
                    List<ArmorStand> stands = level.getEntitiesOfClass(ArmorStand.class, onIt);
                    assertTrue(helper, "an armour stand still goes on the top", stands.size() == 1);
                    stands.forEach(Entity::discard);
                    ItemStack stone = new ItemStack(Items.STONE);
                    player.setItemInHand(InteractionHand.MAIN_HAND, stone);
                    player.gameMode.useItemOn(player, level, stone, InteractionHand.MAIN_HAND, hit);
                    assertTrue(
                            helper,
                            "stone in hand goes on the top",
                            at(helper, ON_TOP).is(Blocks.STONE));
                    assertTrue(
                            helper,
                            "and neither pulls it",
                            at(helper, INSIDE).is(Blocks.LEVER)
                                    && !at(helper, INSIDE).getValue(LeverBlock.POWERED));
                    leave(helper, player);
                    level.setBlock(inside, Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
                    assertTrue(
                            helper,
                            "a chest short of the top is behind it",
                            BuildableSurfaces.clicked(level, inside, Direction.UP, onTop));
                    level.setBlock(inside, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    assertTrue(
                            helper,
                            "a full block flush with it is clicked itself",
                            !BuildableSurfaces.clicked(level, inside, Direction.UP, onTop));
                    level.setBlock(inside, Blocks.WHEAT.defaultBlockState(), Block.UPDATE_CLIENTS);
                    ServerPlayer farmer = helper.makeMockServerPlayerInLevel();
                    ItemStack boneMeal = new ItemStack(Items.BONE_MEAL, 4);
                    farmer.setItemInHand(InteractionHand.MAIN_HAND, boneMeal);
                    farmer.gameMode.useItemOn(farmer, level, boneMeal, InteractionHand.MAIN_HAND, hit);
                    assertTrue(
                            helper,
                            "bone meal on the top does not grow the wheat under it",
                            at(helper, INSIDE).getValue(CropBlock.AGE) == 0 && boneMeal.getCount() == 4);
                    leave(helper, farmer);
                    level.setBlock(inside, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    // a layer of snow along the east face's foot, on ground of its own to outlast the stone's update,
                    // its outline at the click: still behind the face
                    BlockPos foot = new BlockPos(4, 3, 3);
                    level.setBlock(
                            helper.absolutePos(foot.below()), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    level.setBlock(helper.absolutePos(foot), Blocks.SNOW.defaultBlockState(), Block.UPDATE_CLIENTS);
                    click(helper, Items.STONE, foot, Direction.EAST, new Vec3(5.0, 3.05, 3.5));
                    assertTrue(
                            helper,
                            "stone against the foot of the face goes in front: " + at(helper, EAST_OF),
                            at(helper, EAST_OF).is(Blocks.STONE)
                                    && at(helper, foot).is(Blocks.SNOW));
                })
                .thenSucceed();
    }

    /**
     * Water on the top, walled in round it, spreads over the top and not into the slab, and between two sources becomes
     * one as on a block. Its entity away — unloaded with its chunk — the water is kept out past the grace, made to
     * spread again; back from an edited prefab, no longer buildable, the water pours in.
     */
    @GameTest(template = "empty", batch = BATCH + "_water", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void waterDoesNotFlowThroughASurface(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        ServerLevel level = helper.getLevel();
        CompoundTag[] saved = new CompoundTag[1];
        Entity[] back = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    for (int x = 1; x <= 5; x++) {
                        for (int z = 1; z <= 5; z++) {
                            if (x == 1 || x == 5 || z == 1 || z == 5) {
                                helper.setBlock(new BlockPos(x, 4, z), Blocks.GLASS);
                            }
                        }
                    }
                    helper.setBlock(new BlockPos(2, 4, 3), Blocks.WATER);
                    helper.setBlock(new BlockPos(4, 4, 3), Blocks.WATER);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the water spreads to the top's corner",
                        at(helper, new BlockPos(2, 4, 2)).getFluidState().is(Fluids.FLOWING_WATER)))
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "and between the sources becomes one",
                        at(helper, ON_TOP).getFluidState().isSource()))
                .thenExecuteAfter(10, () -> {
                    for (BlockPos cell : BlockPos.betweenClosed(new BlockPos(2, 3, 2), new BlockPos(4, 3, 4))) {
                        assertTrue(
                                helper,
                                "and not into the slab at " + cell.toShortString(),
                                at(helper, cell).getFluidState().isEmpty());
                    }
                    SurfaceSupports supports = BuildableSurfaces.supportsOf(level);
                    assertTrue(helper, "what keeps it out written down", supports != null && supports.size() > 0);
                    saved[0] = away(helper, slab.body());
                })
                .thenExecuteAfter(1, () -> {
                    assertTrue(helper, "away: no surface now", !BuildableSurfaces.isSurface(slab.collider()));
                    // settled water does not tick: one made to, so the record is what keeps it out
                    BlockPos source = helper.absolutePos(ON_TOP);
                    level.scheduleTick(source, level.getFluidState(source).getType(), 1);
                })
                .thenExecuteAfter((int) SurfaceSupports.GRACE + 10, () -> {
                    assertTrue(
                            helper,
                            "held while it is away, past the grace",
                            at(helper, INSIDE).getFluidState().isEmpty());
                    back[0] = back(helper, saved[0], PLAIN);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "back no longer buildable, it pours in",
                        !at(helper, INSIDE).getFluidState().isEmpty()))
                .thenExecute(() -> {
                    drain(helper);
                    back[0].discard();
                })
                .thenSucceed();
    }

    /**
     * Water inside the slab — it stood in water, or was poured in while it was off — stays in: out through its bottom
     * and sides is across a surface as in. Not out and back each time the cell outside dries, as it would were only the
     * outside's side of each face asked. One cell of it walled in by stone, nothing beside it to set it going, pours out
     * once the slab is gone.
     */
    @GameTest(template = "empty", batch = BATCH + "_water_in", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void waterInsideASurfaceStaysIn(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        BlockPos from = new BlockPos(2, 3, 2);
        BlockPos to = new BlockPos(4, 3, 4);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> helper.setBlock(INSIDE, Blocks.WATER))
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "it spreads through the slab",
                        at(helper, new BlockPos(2, 3, 2)).getFluidState().is(Fluids.FLOWING_WATER)))
                .thenExecuteAfter(20, () -> {
                    for (BlockPos cell : BlockPos.betweenClosed(new BlockPos(1, 2, 1), new BlockPos(5, 3, 5))) {
                        boolean inside = cell.getY() == 3
                                && cell.getX() >= 2
                                && cell.getX() <= 4
                                && cell.getZ() >= 2
                                && cell.getZ() <= 4;
                        assertTrue(
                                helper,
                                "and not out of it, at " + cell.toShortString(),
                                inside || at(helper, cell).getFluidState().isEmpty());
                    }
                    drain(helper);
                    for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
                        if (!cell.equals(INSIDE)) {
                            helper.setBlock(cell, Blocks.STONE);
                        }
                    }
                    helper.setBlock(INSIDE, Blocks.WATER);
                })
                .thenExecuteAfter(15, () -> {
                    assertTrue(
                            helper,
                            "walled in, it stays",
                            at(helper, UNDER).getFluidState().isEmpty());
                    slab.body().discard();
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the slab gone, it pours out",
                        !at(helper, UNDER).getFluidState().isEmpty()))
                .thenExecute(() -> {
                    drain(helper);
                    for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
                        helper.setBlock(cell, Blocks.AIR);
                    }
                })
                .thenSucceed();
    }

    /** No water left round the site for the next batch. */
    private static void drain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos from = helper.absolutePos(new BlockPos(-1, 2, -1));
        BlockPos to = helper.absolutePos(new BlockPos(8, 5, 7));
        for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
            if (!level.getFluidState(cell).isEmpty()) {
                level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * A vine under a surface two blocks thick hangs from its underside, which vanilla asks as the top face of the cell
     * above the vine — the slab's inside here, no face of it. Under a sheet whose top is that face, and whose underside
     * is short of the vine, it does not: it would float.
     */
    @GameTest(template = "empty", batch = BATCH + "_vine", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aVineHangsFromTheUndersideOfASurface(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        BlockState hanging = Blocks.VINE.defaultBlockState().setValue(VineBlock.UP, true);
        // the sheet first: the thick one's underside, once held, stays held through the grace
        Placed sheet = place(helper, SHEET, SLAB_AT);
        Placed[] thick = new Placed[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a sheet", BuildableSurfaces.isSurface(sheet.collider())))
                .thenExecute(() -> {
                    assertTrue(
                            helper, "no vine a quarter of a block under the sheet", !survives(helper, hanging, UNDER));
                    sheet.body().discard();
                    thick[0] = place(helper, THICK, SLAB_AT);
                })
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(thick[0].collider())))
                .thenExecute(() -> assertTrue(helper, "a vine under it", survives(helper, hanging, UNDER)))
                .thenSucceed();
    }

    /**
     * Sand put on it stays; sand and an anvil dropped on it land as blocks, not items; suspicious sand stays. Its
     * entity gone, after the grace they fall to the floor.
     */
    @GameTest(template = "empty", batch = BATCH + "_falling", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aFallingBlockStaysOnASurfaceAndFallsWhenItGoes(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        long grace = SurfaceSupports.GRACE;
        BlockPos sandAbove = new BlockPos(4, 9, 4);
        BlockPos sandLanded = new BlockPos(4, 4, 4);
        BlockPos anvilAbove = new BlockPos(2, 9, 2);
        BlockPos anvilLanded = new BlockPos(2, 4, 2);
        BlockPos suspicious = new BlockPos(2, 4, 4);
        AABB round = new AABB(helper.absolutePos(SLAB_AT)).inflate(8);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    helper.setBlock(ON_TOP, Blocks.SAND);
                    helper.setBlock(sandAbove, Blocks.SAND);
                    helper.setBlock(anvilAbove, Blocks.ANVIL);
                    helper.setBlock(suspicious, Blocks.SUSPICIOUS_SAND);
                })
                .thenExecuteAfter(
                        5,
                        () -> assertTrue(
                                helper,
                                "the ones dropped are falling",
                                !helper.getLevel()
                                        .getEntitiesOfClass(FallingBlockEntity.class, round)
                                        .isEmpty()))
                .thenExecuteAfter(55, () -> {
                    assertTrue(
                            helper,
                            "sand put on it stays: " + at(helper, ON_TOP),
                            at(helper, ON_TOP).is(Blocks.SAND));
                    assertTrue(
                            helper,
                            "sand dropped on it lands as a block: " + at(helper, sandLanded),
                            at(helper, sandLanded).is(Blocks.SAND)
                                    && at(helper, sandAbove).isAir());
                    assertTrue(
                            helper,
                            "an anvil too (chipped or not, as a landing may): " + at(helper, anvilLanded),
                            at(helper, anvilLanded).is(BlockTags.ANVIL)
                                    && at(helper, anvilAbove).isAir());
                    assertTrue(
                            helper,
                            "suspicious sand stays: " + at(helper, suspicious),
                            at(helper, suspicious).is(Blocks.SUSPICIOUS_SAND));
                    assertTrue(
                            helper,
                            "nothing is falling or an item",
                            helper.getLevel()
                                            .getEntitiesOfClass(FallingBlockEntity.class, round)
                                            .isEmpty()
                                    && helper.getLevel()
                                            .getEntitiesOfClass(ItemEntity.class, round)
                                            .isEmpty());
                    slab.body().discard();
                })
                .thenExecuteAfter((int) grace + 40, () -> {
                    assertTrue(
                            helper,
                            "gone, the sand put on it falls to the floor: " + at(helper, UNDER),
                            at(helper, ON_TOP).isAir() && at(helper, UNDER).is(Blocks.SAND));
                    assertTrue(
                            helper,
                            "and the sand and the anvil that landed",
                            at(helper, sandLanded.below(2)).is(Blocks.SAND)
                                    && at(helper, anvilLanded.below(2)).is(BlockTags.ANVIL));
                    assertTrue(
                            helper,
                            "and the suspicious sand: " + at(helper, suspicious),
                            !at(helper, suspicious).is(Blocks.SUSPICIOUS_SAND));
                })
                .thenSucceed();
    }

    /** Ticked off, a torch on it stays for the grace, then drops; ticked on again within it, the torch stays. */
    @GameTest(template = "empty", batch = BATCH + "_drops", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void whatASurfaceHeldDropsWhenItGoesAndStaysWhenItComesBack(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        long grace = SurfaceSupports.GRACE;
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    torchOnTop(helper);
                    slab.collider().setBuildable(false);
                })
                .thenExecuteAfter(5, () -> {
                    assertTrue(
                            helper, "held through the grace", at(helper, ON_TOP).is(Blocks.TORCH));
                    slab.collider().setBuildable(true);
                })
                .thenExecuteAfter(
                        (int) grace + 10,
                        () -> assertTrue(
                                helper,
                                "back within the grace, the torch stays: " + at(helper, ON_TOP),
                                at(helper, ON_TOP).is(Blocks.TORCH)))
                .thenExecute(() -> slab.collider().setBuildable(false))
                .thenExecuteAfter((int) grace + 10, () -> {
                    assertTrue(
                            helper,
                            "gone, the torch drops: " + at(helper, ON_TOP),
                            at(helper, ON_TOP).isAir());
                    assertTrue(helper, "as an item", torchesDropped(helper) > 0);
                })
                .thenSucceed();
    }

    /**
     * Its entity unloaded, a torch on it is held: a neighbour changing, the grace over, it stays. Its entity removed for
     * good, the torch drops.
     */
    @GameTest(template = "empty", batch = BATCH + "_away", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void whatASurfaceHeldStaysWhileItsEntityIsAwayAndDropsWhenItIsGone(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        long grace = SurfaceSupports.GRACE;
        ServerLevel level = helper.getLevel();
        BlockPos inside = helper.absolutePos(INSIDE);
        Placed[] back = new Placed[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    torchOnTop(helper);
                    slab.body().remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                })
                .thenExecuteAfter(1, () -> {
                    assertTrue(helper, "away: no surface now", !BuildableSurfaces.isSurface(slab.collider()));
                    // what a block going there would tell it: the torch asks again
                    Blocks.AIR.defaultBlockState().updateNeighbourShapes(level, inside, Block.UPDATE_ALL);
                    level.updateNeighborsAt(inside, Blocks.AIR);
                    assertTrue(
                            helper, "held while it is away", at(helper, ON_TOP).is(Blocks.TORCH));
                })
                .thenExecuteAfter((int) grace + 5, () -> {
                    assertTrue(helper, "and after the grace", at(helper, ON_TOP).is(Blocks.TORCH));
                    back[0] = place(helper, SLAB, SLAB_AT);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "another surface", BuildableSurfaces.isSurface(back[0].collider())))
                .thenExecute(() -> {
                    // the torch is the new one's once it asks again
                    Blocks.AIR.defaultBlockState().updateNeighbourShapes(level, inside, Block.UPDATE_ALL);
                    assertTrue(helper, "held by the new one", at(helper, ON_TOP).is(Blocks.TORCH));
                    back[0].body().discard();
                })
                .thenExecuteAfter((int) grace + 10, () -> {
                    assertTrue(
                            helper,
                            "its entity gone, the torch drops: " + at(helper, ON_TOP),
                            at(helper, ON_TOP).isAir());
                    assertTrue(helper, "as an item", torchesDropped(helper) > 0);
                })
                .thenSucceed();
    }

    /**
     * Its entity untracked but alive (its chunk no longer ticking entities): away, not gone. A torch on it stays, and
     * nothing is due.
     */
    @GameTest(template = "empty", batch = BATCH + "_untracked", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void whatASurfaceHeldStaysWhenItsEntityIsOnlyUntracked(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        ServerLevel level = helper.getLevel();
        BlockPos inside = helper.absolutePos(INSIDE);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    torchOnTop(helper);
                    NeoForge.EVENT_BUS.post(new EntityLeaveLevelEvent(slab.body(), level));
                    assertTrue(helper, "untracked: no surface now", !BuildableSurfaces.isSurface(slab.collider()));
                    Blocks.AIR.defaultBlockState().updateNeighbourShapes(level, inside, Block.UPDATE_ALL);
                    assertTrue(
                            helper,
                            "held while it is untracked",
                            at(helper, ON_TOP).is(Blocks.TORCH));
                })
                .thenExecuteAfter((int) SurfaceSupports.GRACE + 5, () -> {
                    SurfaceSupports supports = BuildableSurfaces.supportsOf(level);
                    assertTrue(helper, "and after the grace", at(helper, ON_TOP).is(Blocks.TORCH));
                    assertTrue(
                            helper,
                            "nothing of its is due",
                            supports != null
                                    && supports.staleCountOf(slab.body().getUUID()) == 0);
                    slab.body().discard();
                })
                .thenSucceed();
    }

    /**
     * Its entity back from a prefab edited meanwhile, its slab no longer buildable, and gone before it has run long
     * enough to be compared: what it held drops all the same.
     */
    @GameTest(template = "empty", batch = BATCH + "_gone_early", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void whatASurfaceHeldDropsWhenItsEntityGoesBeforeItIsCompared(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        Entity[] back = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    torchOnTop(helper);
                    back[0] = reload(helper, slab.body(), PLAIN);
                })
                .thenExecuteAfter(1, () -> back[0].discard())
                .thenExecuteAfter((int) SurfaceSupports.GRACE + 10, () -> {
                    assertTrue(
                            helper,
                            "its entity gone, the torch drops: " + at(helper, ON_TOP),
                            at(helper, ON_TOP).isAir());
                    assertTrue(helper, "as an item", torchesDropped(helper) > 0);
                })
                .thenSucceed();
    }

    /** A shape of a rigid body moves with the body, which a block cannot follow: ticked Buildable, it is no surface. */
    @GameTest(template = "empty", batch = BATCH + "_rigid", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aShapeOfARigidBodyIsNoSurface(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed crate = place(helper, CRATE, SLAB_AT);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "a rigid body's shape", RigidBodyComponent.holding(crate.collider()) != null))
                .thenExecuteAfter(3, () -> {
                    assertTrue(
                            helper,
                            "ticked Buildable and no surface",
                            crate.collider().isBuildable() && !BuildableSurfaces.isSurface(crate.collider()));
                    crate.body().discard();
                })
                .thenSucceed();
    }

    /**
     * Its entity loaded back, what a surface held is compared with what it holds: back as it was, the torch on it stays
     * and nothing is looked at again; back from a prefab edited meanwhile, its slab no longer buildable, the torch drops.
     */
    @GameTest(template = "empty", batch = BATCH + "_back", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void whatASurfaceHeldIsComparedWithItWhenItsEntityComesBack(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        ServerLevel level = helper.getLevel();
        Entity[] back = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    torchOnTop(helper);
                    back[0] = reload(helper, slab.body(), null);
                    SurfaceSupports supports = BuildableSurfaces.supportsOf(level);
                    assertTrue(
                            helper,
                            "back, and to be compared",
                            supports != null && supports.isReturning(back[0].getUUID()));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "compared once it has run",
                        !BuildableSurfaces.supportsOf(level).isReturning(back[0].getUUID())))
                .thenExecute(() -> {
                    SurfaceSupports supports = BuildableSurfaces.supportsOf(level);
                    assertTrue(
                            helper,
                            "back as it was, the torch stays",
                            at(helper, ON_TOP).is(Blocks.TORCH));
                    int due = supports.staleCountOf(back[0].getUUID());
                    assertTrue(helper, "and nothing of its is due: " + due, due == 0);
                    back[0] = reload(helper, back[0], PLAIN);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "back from an edited prefab, the torch drops: " + at(helper, ON_TOP),
                        at(helper, ON_TOP).isAir()))
                .thenExecute(() -> {
                    assertTrue(helper, "as an item", torchesDropped(helper) > 0);
                    back[0].discard();
                })
                .thenSucceed();
    }

    /** A wall added as the Solid preset is Buildable; a collider added bare is not. */
    @GameTest(template = "empty", batch = BATCH + "_preset", timeoutTicks = 20)
    @PrefixGameTestTemplate(false)
    public static void theSolidPresetIsBuildableAndABareColliderIsNot(GameTestHelper helper) {
        ESComponentType.Preset solid = ESComponents.of(ColliderComponent.TYPE).presets().stream()
                .filter(preset -> preset.id().equals("solid"))
                .findFirst()
                .orElse(null);
        assertTrue(helper, "a Solid preset", solid != null);
        ColliderComponent made = (ColliderComponent) solid.factory().get();
        assertTrue(
                helper,
                "Block All and Buildable",
                CollisionProfiles.BLOCK_ALL.equals(made.profile()) && made.isBuildable());
        assertTrue(helper, "a bare collider is not Buildable", !new ColliderComponent().isBuildable());
        helper.succeed();
    }

    /**
     * A bucket's own look meets a surface as the crosshair does: water poured on the top goes on it, and stays. Not
     * where the cell behind holds something the item would take for the block's: an empty bucket's look past water
     * inside the slab, a full one's past a chest; nor a boat's. The surface ticked off, the look goes through to the
     * floor.
     */
    @GameTest(template = "empty", batch = BATCH + "_look", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anItemsOwnLookMeetsASurfaceAsABlocksFace(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed slab = place(helper, SLAB, SLAB_AT);
        ServerLevel level = helper.getLevel();
        BlockPos inside = helper.absolutePos(INSIDE);
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(slab.collider())))
                .thenExecute(() -> {
                    player[0] = helper.makeMockServerPlayerInLevel();
                    Vec3 on = helper.absoluteVec(new Vec3(3.5, 4.0, 3.5));
                    player[0].moveTo(on.x, on.y, on.z, 0f, 90f);
                    BlockHitResult look = Item.getPlayerPOVHitResult(level, player[0], ClipContext.Fluid.NONE);
                    assertTrue(
                            helper,
                            "the top, as a block's: " + look.getType() + " " + look.getBlockPos(),
                            look.getType() == HitResult.Type.BLOCK
                                    && look.getDirection() == Direction.UP
                                    && look.getBlockPos().equals(inside));
                    level.setBlock(inside, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                    assertTrue(
                            helper,
                            "water inside: not for an empty bucket's look",
                            Item.getPlayerPOVHitResult(level, player[0], ClipContext.Fluid.SOURCE_ONLY)
                                            .getType()
                                    == HitResult.Type.MISS);
                    assertTrue(
                            helper,
                            "and still a face for a full one's",
                            Item.getPlayerPOVHitResult(level, player[0], ClipContext.Fluid.NONE)
                                            .getType()
                                    == HitResult.Type.BLOCK);
                    level.setBlock(inside, Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
                    assertTrue(
                            helper,
                            "a chest inside: not for any",
                            Item.getPlayerPOVHitResult(level, player[0], ClipContext.Fluid.NONE)
                                            .getType()
                                    == HitResult.Type.MISS);
                    level.setBlock(inside, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    assertTrue(
                            helper,
                            "nor for a boat's, after any fluid: put on the face, it would fall into the slab",
                            Item.getPlayerPOVHitResult(level, player[0], ClipContext.Fluid.ANY)
                                            .getType()
                                    == HitResult.Type.MISS);
                    ItemStack bucket = new ItemStack(Items.WATER_BUCKET);
                    player[0].setItemInHand(InteractionHand.MAIN_HAND, bucket);
                    bucket.use(level, player[0], InteractionHand.MAIN_HAND);
                    assertTrue(
                            helper,
                            "the water went on the top: " + at(helper, ON_TOP),
                            at(helper, ON_TOP).getFluidState().isSourceOfType(Fluids.WATER)
                                    && at(helper, INSIDE).isAir());
                })
                .thenExecuteAfter(10, () -> {
                    assertTrue(
                            helper,
                            "and stays out of the slab",
                            at(helper, INSIDE).isAir());
                    level.setBlock(helper.absolutePos(ON_TOP), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    slab.collider().setBuildable(false);
                })
                .thenExecuteAfter(1, () -> {
                    HitResult look = Item.getPlayerPOVHitResult(level, player[0], ClipContext.Fluid.NONE);
                    assertTrue(
                            helper,
                            "unticked, through to the floor: " + look.getType(),
                            look.getType() == HitResult.Type.BLOCK
                                    && !((BlockHitResult) look).getBlockPos().equals(inside));
                    leave(helper, player[0]);
                })
                .thenSucceed();
    }

    /**
     * An arrow sticks in a surface as in a block — shot down onto the sheet's top, and up into its underside — rather
     * than bouncing off the entity and dropping as an item; is held there past its first second, as is one saved and
     * loaded back, and comes loose once the surface is no longer buildable. Up into the underside the cell behind the face is
     * above the sheet: a target standing there is not hit. A pig standing on the top is hit. A snowball, through
     * vanilla's other way of flying, meets the face too. One shot by a rider of the sheet goes through it until clear of
     * the shooter, as vanilla's hits nothing of its shooter's ride.
     */
    @GameTest(template = "empty", batch = BATCH + "_arrow", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anArrowSticksInASurfaceAndFallsWhenItGoes(GameTestHelper helper) {
        if (!ready(helper)) {
            return;
        }
        Placed sheet = place(helper, SHEET, SLAB_AT);
        ServerLevel level = helper.getLevel();
        BlockPos above = new BlockPos(4, 4, 4);
        Arrow[] arrows = new Arrow[3];
        Pig[] standing = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "a surface", BuildableSurfaces.isSurface(sheet.collider())))
                .thenExecute(() -> {
                    level.setBlock(helper.absolutePos(above), Blocks.TARGET.defaultBlockState(), Block.UPDATE_ALL);
                    arrows[0] = arrow(helper, new Vec3(2.5, 7.0, 2.5), -1.5);
                    arrows[1] = arrow(helper, new Vec3(4.5, 2.3, 4.5), 1.5);
                    standing[0] = EntityType.PIG.create(level);
                    Vec3 on = helper.absoluteVec(new Vec3(4.5, 4.0, 2.5));
                    standing[0].moveTo(on.x, on.y, on.z);
                    standing[0].setNoAi(true);
                    standing[0].setNoGravity(true);
                    level.addFreshEntity(standing[0]);
                    arrow(helper, new Vec3(4.5, 7.0, 2.5), -1.5);
                    Snowball snowball = new Snowball(level, 0, 0, 0);
                    Vec3 from = helper.absoluteVec(new Vec3(3.5, 5.0, 2.5));
                    snowball.setPos(from.x, from.y, from.z);
                    snowball.setDeltaMovement(0, -1.5, 0);
                    HitResult met = ProjectileUtil.getHitResultOnMoveVector(snowball, entity -> true);
                    assertTrue(
                            helper,
                            "a snowball meets the top as a block's: " + met.getType(),
                            met instanceof BuildableSurfaces.Struck struck && struck.getDirection() == Direction.UP);

                    Pig rider = EntityType.PIG.create(level);
                    Vec3 seat = helper.absoluteVec(new Vec3(3.5, 4.0, 3.5));
                    rider.moveTo(seat.x, seat.y, seat.z);
                    level.addFreshEntity(rider);
                    rider.startRiding(sheet.body(), true);
                    Vec3 high = helper.absoluteVec(new Vec3(3.5, 5.0, 3.5));
                    Vec3 low = helper.absoluteVec(new Vec3(3.5, 2.5, 3.5));
                    Arrow shot = new Arrow(level, high.x, high.y, high.z, new ItemStack(Items.ARROW), null);
                    shot.setOwner(rider);
                    BlockHitResult vanilla = level.clip(
                            new ClipContext(high, low, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shot));
                    assertTrue(
                            helper,
                            "shot by one riding the sheet, not yet clear of it: through the sheet",
                            !(BuildableSurfaces.struck(shot, high, low, vanilla) instanceof BuildableSurfaces.Struck));
                    Arrow free = new Arrow(level, high.x, high.y, high.z, new ItemStack(Items.ARROW), null);
                    assertTrue(
                            helper,
                            "shot by nobody: the top",
                            BuildableSurfaces.struck(free, high, low, vanilla) instanceof BuildableSurfaces.Struck);
                    rider.stopRiding();
                    assertTrue(
                            helper,
                            "and by the pig once it is off: the top",
                            BuildableSurfaces.struck(shot, high, low, vanilla) instanceof BuildableSurfaces.Struck);
                    rider.discard();
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "both stuck: " + arrows[0].position() + " " + arrows[1].position(),
                        stuck(arrows[0]) && stuck(arrows[1])))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "a pig standing on the top is hit, not the face behind it",
                            standing[0].getHealth() < standing[0].getMaxHealth());
                    standing[0].discard();
                    // as a world loaded back finds it: no block state saved, held or not by what is there
                    CompoundTag saved = new CompoundTag();
                    arrows[0].saveWithoutId(saved);
                    saved.remove("UUID");
                    arrows[2] = new Arrow(EntityType.ARROW, level);
                    arrows[2].load(saved);
                    level.addFreshEntity(arrows[2]);
                })
                .thenExecuteAfter(SharedConstants.TICKS_PER_SECOND + 10, () -> {
                    double top = helper.absoluteVec(new Vec3(0, 4.0, 0)).y;
                    double bottom = helper.absoluteVec(new Vec3(0, 3.75, 0)).y;
                    assertTrue(
                            helper,
                            "and still there past their first second, held by the faces, the one loaded back too: "
                                    + arrows[0].getY() + " " + arrows[1].getY() + " " + arrows[2].getY(),
                            !arrows[0].isRemoved()
                                    && !arrows[1].isRemoved()
                                    && !arrows[2].isRemoved()
                                    && Math.abs(arrows[0].getY() - top) < 0.1
                                    && Math.abs(arrows[1].getY() - bottom) < 0.1
                                    && Math.abs(arrows[2].getY() - top) < 0.1);
                    AABB round = new AABB(helper.absolutePos(SLAB_AT)).inflate(4);
                    assertTrue(
                            helper,
                            "not dropped as items",
                            level.getEntitiesOfClass(ItemEntity.class, round).isEmpty());
                    assertTrue(
                            helper,
                            "the target above the sheet was not hit",
                            at(helper, above).getValue(BlockStateProperties.POWER) == 0);
                    sheet.collider().setBuildable(false);
                })
                // the two on the top then rest on the sheet as on any entity; with it gone they fall on
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the sheet no longer buildable, they come loose, the one under it to the floor: "
                                + arrows[0].getY() + " " + arrows[1].getY() + " " + arrows[2].getY(),
                        !stuck(arrows[0])
                                && !stuck(arrows[1])
                                && !stuck(arrows[2])
                                && arrows[1].getY() < helper.absoluteVec(new Vec3(0, 3.0, 0)).y))
                .thenExecute(() -> sheet.body().discard())
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "with the sheet gone the others fall too: " + arrows[0].getY() + " " + arrows[2].getY(),
                        arrows[0].getY() < helper.absoluteVec(new Vec3(0, 3.0, 0)).y
                                && arrows[2].getY() < helper.absoluteVec(new Vec3(0, 3.0, 0)).y))
                .thenExecute(() -> {
                    for (Arrow arrow : arrows) {
                        arrow.discard();
                    }
                })
                .thenSucceed();
    }

    /** An arrow anyone may pick up, at {@code from}, flying straight up or down at {@code speed}. */
    private static Arrow arrow(GameTestHelper helper, Vec3 from, double speed) {
        Vec3 at = helper.absoluteVec(from);
        Arrow arrow = new Arrow(helper.getLevel(), at.x, at.y, at.z, new ItemStack(Items.ARROW), null);
        arrow.pickup = AbstractArrow.Pickup.ALLOWED;
        arrow.setDeltaMovement(0, speed, 0);
        helper.getLevel().addFreshEntity(arrow);
        return arrow;
    }

    /** Whether an arrow is stuck, as it saves itself: in the ground, and in no block. */
    private static boolean stuck(Arrow arrow) {
        CompoundTag saved = new CompoundTag();
        arrow.saveWithoutId(saved);
        return saved.getBoolean("inGround") && !saved.contains("inBlockState");
    }
}
