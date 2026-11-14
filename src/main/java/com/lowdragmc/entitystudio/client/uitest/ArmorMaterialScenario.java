package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Rotations;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.minecraft.world.item.armortrim.TrimMaterials;
import net.minecraft.world.item.armortrim.TrimPatterns;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A mesh wearing the armor in the wearer's chest slot</b> — the built-in {@code es_armor_chest}
 * material (design doc 48 §5.6) — and the enchantment glint as an overlay (§5.5).
 *
 * <h2>What it pins</h2>
 *
 * <ul>
 *   <li><b>The passes are vanilla's</b>, in vanilla's order: a dyed leather chestplate with a trim and a
 *       glint is the leather base, the leather overlay, the trim's atlas and the glint. An iron one with
 *       none of those is one pass; an empty slot is none.</li>
 *   <li><b>The dye reaches the screen</b>, against a control without it.</li>
 *   <li>A slot's own overlays replace the renderer's.</li>
 *   <li><b>In the world, batched, the glint lands on top of the armor</b> — an A/B of the same camera with
 *       the glint on and off. The world draws through the instanced batch, which flushes the passes in
 *       their order; a glint flushed before its base would be painted over and the two frames would be
 *       the same.</li>
 * </ul>
 *
 * <p>The breastplate is vanilla's chestplate geometry, every face mapped onto the armor sheet
 * ({@link EsFixtures#breastplateMesh()}). The last three pictures put it beside the same chestplate on an
 * armor stand — vanilla drawing it — with the glint moving, for a person to compare; nothing asserts them.
 *
 * The editor has no wearer, so the local player stands in (doc 38's rule); the armor is put on them.
 * In the world the wearer is a living studio body — armor slots, alive in a peaceful world, and drawn
 * through the instanced batch.
 */
@LDLRegisterClient(
        name = "es_armor_material",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ArmorMaterialScenario implements UIScenario {

    private static final String MESH_PATH = "es.armor_material.mesh_path";
    private static final String CHEST = "es.armor_material.chest";
    private static final String CLOAK = "es.armor_material.cloak";
    private static final String PREFAB = "es.armor_material.prefab";
    private static final String GLINT_ON = "es.armor_material.glint_on";
    private static final String GLINT_SPEED = "es.armor_material.glint_speed";
    private static final String GLINT_OFF = "es.armor_material.glint_off";
    private static final String REFERENCE_TAG = "es_armor_material_reference";
    /** How far right of the camera the wearer stands, and the armor stand left. */
    private static final double SIDE = 1.2;
    /**
     * How far each is turned from facing the camera's way — the wearer one way and the armor stand the
     * other, so the two are mirror images, each seen front and side.
     *
     * <p>⚠️ Turned, the front faces of vanilla's body and arm boxes — coplanar where the grown boxes
     * overlap, beside the neck — fight for depth in stripes, in vanilla's own drawing as much as in ours;
     * facing the camera square they tie, and the arm drawn second wins.
     */
    private static final float TURN = 30f;

    private static final ResourceLocation LEATHER = vanilla("textures/models/armor/leather_layer_1.png");
    private static final ResourceLocation LEATHER_OVERLAY =
            vanilla("textures/models/armor/leather_layer_1_overlay.png");
    private static final ResourceLocation IRON = vanilla("textures/models/armor/iron_layer_1.png");
    private static final ResourceLocation TRIMS = vanilla("textures/atlas/armor_trims.png");
    private static final ResourceLocation GLINT = vanilla("textures/misc/enchanted_glint_entity.png");
    private static final int RED_DYE = 0xFF0000;

    /** Strongly red: the dyed leather. */
    private static final IntPredicate RED =
            abgr -> (abgr & 0xFF) > 90 && ((abgr >> 8) & 0xFF) < 50 && ((abgr >> 16) & 0xFF) < 50;
    /** Red of any shade, nothing else in it — a pure red material, lit or not. */
    private static final IntPredicate REDDISH =
            abgr -> (abgr & 0xFF) > 40 && ((abgr >> 8) & 0xFF) < 12 && ((abgr >> 16) & 0xFF) < 12;
    /** Red at full strength: the tint itself, which only an unlit face is everywhere. */
    private static final IntPredicate EXACT_RED =
            abgr -> (abgr & 0xFF) >= 250 && ((abgr >> 8) & 0xFF) < 12 && ((abgr >> 16) & 0xFF) < 12;
    /** Red with full blue on top: the lit red with its emission. */
    private static final IntPredicate GLOWING =
            abgr -> (abgr & 0xFF) > 40 && ((abgr >> 8) & 0xFF) < 12 && ((abgr >> 16) & 0xFF) >= 240;

    private static final String SHADER_MATERIALS = "es.armor_material.shader_materials";
    private static final String UNLIT_RED = "es.armor_material.unlit_red";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "render")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        // ⚠️ Before the editor opens: single-player stops ticking its server behind a screen, so an
        // inventory written while the editor is up would never reach the client
        s.server("dress the player in a red leather chestplate with a gold coast trim and a glint", sc -> sc.player()
                .setItemSlot(EquipmentSlot.CHEST, leatherChestplate(sc.level().registryAccess())));
        s.teardownServer(
                "take the chestplate back off", sc -> sc.player().setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY));

        editorSection(s);
        worldSection(s);

        s.teardown("stop recording", ctx -> MeshDrawing.recordTextures(false));
        s.teardown("let the glint move again", ctx -> {
            Double speed = ctx.get(GLINT_SPEED);
            if (speed != null) {
                ctx.mc().options.glintSpeed().set(speed);
            }
        });
        s.teardownServer("remove the living studio body and the armor stand", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioLivingEntity || entity.getTags().contains(REFERENCE_TAG)) {
                    entity.discard();
                }
            }
        });
        s.teardown("take the mesh out of the library", ctx -> {
            IResourcePath mesh = ctx.get(MESH_PATH);
            var provider = EsUiTest.fileProvider(MeshResource.INSTANCE);
            if (mesh != null && provider != null) {
                provider.removeResource(mesh);
            }
        });
        s.teardown("and the three red materials", ctx -> {
            List<IResourcePath> paths = ctx.get(SHADER_MATERIALS);
            var provider = EsUiTest.fileProvider(MaterialResource.INSTANCE);
            if (paths != null && provider != null) {
                paths.forEach(provider::removeResource);
            }
        });
    }

    private static void editorSection(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("put a breastplate in the document, in the built-in chest armor material", ctx -> {
                    var provider = EsUiTest.fileProvider(MeshResource.INSTANCE);
                    ctx.require("the library can take a mesh", provider != null);
                    IResourcePath mesh = provider.createSubPath("uitest_breastplate");
                    provider.addResource(mesh, EsFixtures.breastplateMesh());
                    ctx.put(MESH_PATH, mesh);
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ctx.require(
                            "the player is wearing it on this side",
                            ctx.mc().player.getItemBySlot(EquipmentSlot.CHEST).is(Items.LEATHER_CHESTPLATE));
                    ctx.put(CHEST, addMesh(root, "Chest", mesh, 0f, RuntimeMaterials.ARMOR.get(ArmorSlot.CHEST)));
                    MeshDrawing.recordTextures(true);
                })
                .settleMs(1200)
                .step("let it draw", ctx -> {})
                .screenshot("armor_material_leather")
                .check("the passes are vanilla's: base, overlay, trim, glint", ctx -> {
                    List<ResourceLocation> passes = chestPasses();
                    ctx.log("passes " + passes);
                    return List.of(LEATHER, LEATHER_OVERLAY, TRIMS, GLINT).equals(passes);
                })
                .check("the dye reaches the screen", ctx -> {
                    int red = previewPixels(ctx, RED);
                    ctx.log("red pixels " + red);
                    return red > 200;
                })
                .check(
                        "the glint's program linked",
                        ctx -> ShaderPrograms.get(Shaders.byId(BuiltinShaders.GLINT_ID), ShaderPrograms.Variant.RIGID)
                                != null);

        s.step(
                        "an iron chestplate instead: one layer, no trim, no glint",
                        ctx -> ctx.mc().player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE)))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("armor_material_iron")
                .check("one pass, the iron layer", ctx -> {
                    List<ResourceLocation> passes = chestPasses();
                    ctx.log("passes " + passes);
                    return List.of(IRON).equals(passes);
                })
                // the control for the dye check: the red has to have come from the leather's tint
                .check("and the red went with the leather", ctx -> {
                    int red = previewPixels(ctx, RED);
                    ctx.log("red pixels " + red);
                    return red < 50;
                });

        s.step("nothing in the chest slot", ctx -> ctx.mc().player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .check("the slot draws nothing at all", ctx -> {
                    List<ResourceLocation> passes = chestPasses();
                    ctx.log("passes " + passes);
                    return passes != null && passes.isEmpty();
                });

        shaderSection(s);

        s.step("a cloak in the player's skin with the glint as the renderer's overlay", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ESObject cloak = addMesh(root, "Cloak", ctx.get(MESH_PATH), 2.5f, MaterialData.PLAYER);
                    cloak.getComponent(MeshRendererComponent.class)
                            .setOverlayMaterial(RuntimeMaterials.ENCHANT_GLINT, false, 0);
                    ctx.put(CLOAK, cloak);
                })
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("armor_material_overlay")
                .check("the skin, then the glint over it", ctx -> {
                    List<ResourceLocation> passes = MeshDrawing.recordedPassesForMaterial(MaterialData.PLAYER);
                    ctx.log("passes " + passes);
                    return passes != null && passes.size() == 2 && GLINT.equals(passes.get(1));
                });
        s.step("slot 0's own overlay: the skin again", ctx -> ((ESObject) ctx.get(CLOAK))
                        .getComponent(MeshRendererComponent.class)
                        .setOverlayMaterial(MaterialData.PLAYER, true, 0))
                .settleMs(600)
                .step("let it draw", ctx -> {})
                .check("replaces the renderer's glint for that slot, rather than adding to it", ctx -> {
                    List<ResourceLocation> passes = MeshDrawing.recordedPassesForMaterial(MaterialData.PLAYER);
                    ctx.log("passes " + passes);
                    return passes != null
                            && passes.size() == 2
                            && !passes.contains(GLINT)
                            && passes.get(0).equals(passes.get(1));
                });

        s.step("take the meshes back out", ctx -> {
            for (String key : new String[] {CHEST, CLOAK}) {
                ESObject object = ctx.get(key);
                if (object != null) {
                    object.setParent(null, false);
                }
            }
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null)).settleMs(400);
    }

    /**
     * <b>The shader a material names is the one that draws it</b> (doc 48 §5.3) — the same red breastplate
     * three ways. Unlit is its colour exactly on every face, whichever way the face points; lit is shaded,
     * so its faces turned from the light are darker; and Emission adds a colour no light takes away.
     */
    private static void shaderSection(ScenarioBuilder s) {
        s.step("three materials, all pure red on white: unlit, lit, and lit with blue emission", ctx -> {
            var provider = EsUiTest.fileProvider(MaterialResource.INSTANCE);
            ctx.require("the library can take a material", provider != null);
            MaterialData lit = MaterialData.defaultMaterial("UiTestLitRed")
                    .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
                    .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 0f, 0f, 1f));
            List<IResourcePath> paths = new ArrayList<>();
            for (MaterialData material : List.of(
                    lit.withName("UiTestUnlitRed").withShader(BuiltinShaders.UNLIT_ID),
                    lit,
                    lit.withName("UiTestGlowingRed")
                            .withParam(BuiltinShaders.EMISSION, MaterialValue.texture(TextureBinding.WHITE))
                            .withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(0f, 0f, 1f, 1f)))) {
                IResourcePath path = provider.createSubPath(material.name());
                provider.addResource(path, material);
                paths.add(path);
            }
            ctx.put(SHADER_MATERIALS, paths);
        });
        for (int i = 0; i < 3; i++) {
            int which = i;
            s.step(
                            "the breastplate in "
                                    + List.of("the unlit", "the lit", "the glowing")
                                            .get(i) + " red",
                            ctx -> {
                                List<IResourcePath> paths = ctx.get(SHADER_MATERIALS);
                                ((ESObject) ctx.get(CHEST))
                                        .getComponent(MeshRendererComponent.class)
                                        .setMaterials(
                                                new String[] {paths.get(which).getPathWithType()});
                            })
                    .settleMs(600)
                    .step("let it draw", ctx -> {});
            switch (which) {
                case 0 ->
                    s.check("unlit: every red face is the tint exactly", ctx -> {
                        int red = previewPixels(ctx, REDDISH);
                        int exact = previewPixels(ctx, EXACT_RED);
                        ctx.log("red " + red + ", exactly the tint " + exact);
                        ctx.put(UNLIT_RED, red);
                        return red > 200 && exact > red * 0.95;
                    });
                case 1 ->
                    s.check("lit: the faces turned from the light are darker", ctx -> {
                        int red = previewPixels(ctx, REDDISH);
                        int exact = previewPixels(ctx, EXACT_RED);
                        ctx.log("red " + red + ", exactly the tint " + exact);
                        return red > 200 && exact < red * 0.8;
                    });
                default ->
                    s.check("emission: every face has the blue the light did not give it", ctx -> {
                        int glowing = previewPixels(ctx, GLOWING);
                        int red = ctx.<Integer>get(UNLIT_RED);
                        ctx.log("red and blue " + glowing + " of the unlit red " + red);
                        return glowing > red * 0.9;
                    });
            }
        }
    }

    private static void worldSection(ScenarioBuilder s) {
        s.step("author the breastplate prefab", ctx -> ctx.put(PREFAB, EsFixtures.createArmorPrefab()));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground, looking north", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 30, player.getZ(), 180f, 0f);
                })
                .settleMs(600);
        // ⚠️ A studio LIVING entity, not an armour stand. Both are living and wear armor, but a mount on a
        // vanilla mob is drawn from RenderLivingEvent, which draws one subject at a time — and the
        // instanced batch, whose flush order the glint depends on, is only reached by a studio body.
        s.server("a living studio body ahead and to the right, in the leather chestplate, wearing the prefab", sc -> {
                    var player = sc.player();
                    StudioLivingEntity wearer = ESEntities.STUDIO_LIVING.get().create(sc.level());
                    if (wearer == null) {
                        throw new IllegalStateException("could not create a studio_living");
                    }
                    // its chest (1.125 up the body) at eye height, facing the camera turned a little, so
                    // its front and a side are both in view
                    wearer.moveTo(player.getX() + SIDE, player.getEyeY() - 1.125, player.getZ() - 2.4, -TURN, 0f);
                    // ⚠️ before it is sent: a client's body yaw is the spawn packet's head yaw, and nothing
                    // after it turns the body of one that stands still
                    wearer.setYHeadRot(-TURN);
                    wearer.setYBodyRot(-TURN);
                    wearer.setNoGravity(true);
                    wearer.setInvulnerable(true);
                    wearer.setSilent(true);
                    wearer.setItemSlot(
                            EquipmentSlot.CHEST, leatherChestplate(sc.level().registryAccess()));
                    sc.level().addFreshEntity(wearer);
                    // after it is in the world: the prefab is a mount, a synced attachment (ESCommands.spawn)
                    wearer.setPrefabRef(sc.get(PREFAB));
                })
                .timeoutMs(20_000)
                .waitUntil(
                        "its tree reaches the client",
                        ctx -> stand(ctx) != null && ESEntityRuntime.instance(stand(ctx), ESMount.BODY) != null)
                // ⚠️ The glint scrolls with the wall clock (setupGlintTexturing), and how much of its bright
                // streak lies on the chestplate swings with it — measured 2 to 34 of blue on average.
                // Speed 0 holds it at one place, so the A/B below reads the same every run.
                .step("hold the glint still", ctx -> {
                    ctx.put(GLINT_SPEED, ctx.mc().options.glintSpeed().get());
                    ctx.mc().options.glintSpeed().set(0.0);
                })
                .step("record what it draws", ctx -> MeshDrawing.recordTextures(true))
                .settleMs(1200)
                .step("photograph it with its glint", ctx -> ctx.put(GLINT_ON, EsUiTest.screenSnapshot()))
                .screenshot("armor_material_world")
                .check("the wearer's own passes: base, overlay, trim, glint", ctx -> {
                    Entity stand = stand(ctx);
                    var sections = stand == null
                            ? List.<List<ResourceLocation>>of()
                            : MeshDrawing.recordedPassesForEntity(stand.getId());
                    ctx.log("sections " + sections);
                    return sections.contains(List.of(LEATHER, LEATHER_OVERLAY, TRIMS, GLINT));
                })
                .step("take the glint off this client's copy of the chestplate", ctx -> {
                    Entity wearer = stand(ctx);
                    ctx.require("the wearer is on this side", wearer instanceof StudioLivingEntity);
                    ((StudioLivingEntity) wearer)
                            .getItemBySlot(EquipmentSlot.CHEST)
                            .set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
                })
                .settleMs(800)
                .step("photograph it without", ctx -> ctx.put(GLINT_OFF, EsUiTest.screenSnapshot()))
                .screenshot("armor_material_world_no_glint")
                .settleMs(400)
                // ⚠️ Measured as the blue the glint ADDS to the same red pixels, not as "purple pixels":
                // in daylight the glint over dyed leather is faint, so a per-pixel colour threshold
                // reads zero either way. Same camera, same pixels, one variable — and a second frame
                // without it as the control, for how much a still scene moves on its own. Measured,
                // held still: mean 1.4 of blue over 52% of the pixels, against exactly 0 for the
                // control. A glint under the armor is painted over and reads the control's 0, so the
                // bar sits well under the measurement and well over the control.
                .check("the glint was on top of the armor, not under it", ctx -> {
                    int[] without = ctx.get(GLINT_OFF);
                    double[] glint = blueAdded(ctx.get(GLINT_ON), without);
                    double[] still = blueAdded(EsUiTest.screenSnapshot(), without);
                    ctx.log("red pixels " + (int) glint[0] + "; blue added with the glint: mean " + glint[1]
                            + ", share of pixels " + glint[2] + "; without, a frame later: mean " + still[1]
                            + ", share " + still[2]);
                    return glint[0] > 200 && still[2] < 0.01 && glint[1] > 0.5 && glint[2] > 0.15;
                })
                // Pictures only, for a person to compare by eye: the same chestplate on vanilla's own armor
                // model to the left, and the glint moving again on both
                .step("let the glint move again, on the wearer's chestplate too", ctx -> {
                    Double speed = ctx.get(GLINT_SPEED);
                    ctx.mc().options.glintSpeed().set(speed != null ? speed : 0.5);
                    Entity wearer = stand(ctx);
                    ctx.require("the wearer is on this side", wearer instanceof StudioLivingEntity);
                    ((StudioLivingEntity) wearer)
                            .getItemBySlot(EquipmentSlot.CHEST)
                            .set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                })
                .server("vanilla's armor to the left: an invisible armor stand in the same chestplate", sc -> {
                    var player = sc.player();
                    ArmorStand reference = EntityType.ARMOR_STAND.create(sc.level());
                    if (reference == null) {
                        throw new IllegalStateException("could not create an armor stand");
                    }
                    reference.moveTo(player.getX() - SIDE, player.getEyeY() - 1.125, player.getZ() - 2.4, TURN, 0f);
                    reference.setInvisible(true);
                    reference.setNoBasePlate(true);
                    reference.setNoGravity(true);
                    // arms straight down, as the breastplate's are: a stand's default pose holds them out
                    reference.setLeftArmPose(new Rotations(0f, 0f, 0f));
                    reference.setRightArmPose(new Rotations(0f, 0f, 0f));
                    reference.setItemSlot(
                            EquipmentSlot.CHEST, leatherChestplate(sc.level().registryAccess()));
                    reference.addTag(REFERENCE_TAG);
                    sc.level().addFreshEntity(reference);
                })
                .settleMs(1000)
                .step("let it draw", ctx -> {})
                .screenshot("armor_material_vs_vanilla_1")
                .settleMs(500)
                .step("let the glint move", ctx -> {})
                .screenshot("armor_material_vs_vanilla_2")
                .settleMs(500)
                .step("let the glint move", ctx -> {})
                .screenshot("armor_material_vs_vanilla_3");

        // Unreal's OverlayMaterialMaxDrawDistance, and a kind's own overlay (the armor's glint) is held to it too
        s.step("a draw distance for the overlays shorter than the wearer is far", ctx -> {
                    MeshRendererBase renderer = wearerRenderer(ctx);
                    ctx.require("the wearer's renderer is on this side", renderer != null);
                    renderer.setOverlayMaterialMaxDrawDistance(1f);
                })
                .settleMs(400)
                .step("let it draw", ctx -> {})
                .check("the glint is not drawn, the armor still is", ctx -> {
                    var sections =
                            MeshDrawing.recordedPassesForEntity(stand(ctx).getId());
                    ctx.log("sections " + sections);
                    return sections.contains(List.of(LEATHER, LEATHER_OVERLAY, TRIMS));
                })
                .step("back in reach", ctx -> wearerRenderer(ctx).setOverlayMaterialMaxDrawDistance(0f))
                .settleMs(400)
                .step("let it draw", ctx -> {})
                .check("and the glint is back", ctx -> MeshDrawing.recordedPassesForEntity(
                                stand(ctx).getId())
                        .contains(List.of(LEATHER, LEATHER_OVERLAY, TRIMS, GLINT)));

        // ⚠️⚠️ The flush order needs two subjects to mean anything: one in iron and one in diamond, both with
        // a glint, have their bases in two batches and their glints in one. Whichever is queued first opens
        // its base and the shared glint before the other's base exists — drawn in the order queued, that
        // glint goes out before the second base and is lost under it (doc 48 §5.4). By pass order, never.
        s.server("two bodies in the prefab instead: one in iron, one in diamond, both with a glint", sc -> {
                    for (var entity : sc.level().getEntities().getAll()) {
                        if (entity instanceof StudioLivingEntity
                                || entity.getTags().contains(REFERENCE_TAG)) {
                            entity.discard();
                        }
                    }
                    var player = sc.player();
                    for (int i = 0; i < 2; i++) {
                        StudioLivingEntity wearer =
                                ESEntities.STUDIO_LIVING.get().create(sc.level());
                        if (wearer == null) {
                            throw new IllegalStateException("could not create a studio_living");
                        }
                        double side = i == 0 ? SIDE : -SIDE;
                        wearer.moveTo(player.getX() + side, player.getEyeY() - 1.125, player.getZ() - 2.4, 0f, 0f);
                        wearer.setNoGravity(true);
                        wearer.setInvulnerable(true);
                        wearer.setSilent(true);
                        ItemStack chest = new ItemStack(i == 0 ? Items.IRON_CHESTPLATE : Items.DIAMOND_CHESTPLATE);
                        chest.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                        wearer.setItemSlot(EquipmentSlot.CHEST, chest);
                        sc.level().addFreshEntity(wearer);
                        wearer.setPrefabRef(sc.get(PREFAB));
                    }
                })
                .timeoutMs(20_000)
                .waitUntil("both trees reach the client", ctx -> {
                    int up = 0;
                    for (var entity : ctx.level().entitiesForRendering()) {
                        if (entity instanceof StudioLivingEntity
                                && ESEntityRuntime.instance(entity, ESMount.BODY) != null) {
                            up++;
                        }
                    }
                    return up == 2;
                })
                .settleMs(800)
                .step("let them draw", ctx -> {})
                .screenshot("armor_material_iron_and_diamond")
                .check("the batch drew both bases, then the glint they share — every base before any glint", ctx -> {
                    int[] orders = InstanceBatcher.drawnOrdersLastFlush();
                    ctx.log("groups drawn, by pass: " + Arrays.toString(orders));
                    int bases = 0;
                    int glints = 0;
                    for (int i = 0; i < orders.length; i++) {
                        if (i > 0 && orders[i] < orders[i - 1]) {
                            return false;
                        }
                        bases += orders[i] == 0 ? 1 : 0;
                        glints += orders[i] == 1 ? 1 : 0;
                    }
                    return bases == 2 && glints == 1;
                });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);
    }

    /**
     * Over the pixels that are red in {@code base}: their count, the blue {@code frame} has on top of
     * them on average, and the share of them with at least 2 more blue.
     */
    private static double[] blueAdded(int[] frame, int[] base) {
        long added = 0;
        int red = 0;
        int raised = 0;
        for (int i = 0; i < Math.min(frame.length, base.length); i++) {
            if (RED.test(base[i])) {
                red++;
                int delta = ((frame[i] >> 16) & 0xFF) - ((base[i] >> 16) & 0xFF);
                added += delta;
                if (delta >= 2) {
                    raised++;
                }
            }
        }
        return red == 0 ? new double[] {0, 0, 0} : new double[] {red, (double) added / red, (double) raised / red};
    }

    /** A red leather chestplate with a gold coast trim and a glint. */
    private static ItemStack leatherChestplate(RegistryAccess registries) {
        ItemStack chest = new ItemStack(Items.LEATHER_CHESTPLATE);
        chest.set(DataComponents.DYED_COLOR, new DyedItemColor(RED_DYE, true));
        chest.set(
                DataComponents.TRIM,
                new ArmorTrim(
                        registries.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                        registries.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.COAST)));
        chest.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return chest;
    }

    @Nullable
    private static List<ResourceLocation> chestPasses() {
        return MeshDrawing.recordedPassesForMaterial(RuntimeMaterials.ARMOR.get(ArmorSlot.CHEST));
    }

    /** The wearer's breastplate renderer on this client, or null while its tree has not arrived. */
    @Nullable
    private static MeshRendererBase wearerRenderer(TestContext ctx) {
        Entity wearer = stand(ctx);
        var tree = wearer == null ? null : ESEntityRuntime.instance(wearer, ESMount.BODY);
        return tree == null ? null : tree.root().getComponentInChildren(MeshRendererBase.class);
    }

    /** This client's copy of the living studio body wearing the chestplate, or null while it has not arrived. */
    @Nullable
    private static Entity stand(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity) {
                return entity;
            }
        }
        return null;
    }

    private static ESObject addMesh(ESObject root, String name, IResourcePath mesh, float x, String material) {
        ESObject object = new ESObject(name);
        object.transform().localPosition().set(x, 0f, 0f);
        MeshRendererComponent renderer = new MeshRendererComponent();
        renderer.setMesh(AssetRef.of(mesh.getPathWithType()));
        renderer.setMaterials(new String[] {material});
        object.addComponent(renderer);
        root.addChild(object);
        return object;
    }

    private static ResourceLocation vanilla(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }

    /** Pixels of the editor's preview that match — by hue, so the light on the faces cannot hide them. */
    private static int previewPixels(TestContext ctx, IntPredicate match) {
        int count = 0;
        for (int[] row : EsUiTest.pixelRows(EsUiTest.prefab(ctx).sceneView)) {
            for (int abgr : row) {
                if (match.test(abgr)) {
                    count++;
                }
            }
        }
        return count;
    }
}
