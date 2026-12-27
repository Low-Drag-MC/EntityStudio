package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.RegistrySearchComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.DoubleSummaryStatistics;
import java.util.Set;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * <b>The three renderers that draw the game's own geometry</b> — an item, a block state, and
 * whatever the wearer is holding (doc 38).
 *
 * <p>Three sections, three questions nothing else answers. The <b>world</b>: does it reach the
 * screen, which no unit test can say, because everything between the submission and a pixel belongs
 * to the game. The <b>editor</b>: the local player standing in for the missing host, a branch that
 * exists nowhere else. A <b>living host</b>: that an inventory renderer reads <i>the wearer's</i>
 * slot rather than the viewer's.
 *
 * <p>⚠️ Which stack was submitted is read from {@link VanillaDrawing#recordedDraws()}, not from the
 * picture — a renderer pointed at the wrong slot draws the wrong item perfectly. The four items here
 * are all different so that a confusion between them cannot pass. The pixels are asserted too, but
 * only as "something appeared": the colours belong to whatever resource pack is loaded.
 */
@LDLRegisterClient(
        name = "es_item_render",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ItemRenderScenario implements UIScenario {

    private static final String PREFAB = "es.item_render.prefab";
    private static final String SUBJECT_ON = "es.item_render.subject_on";
    private static final String PREVIEW_OBJECT = "es.item_render.preview_object";

    /** What the player holds — distinct from the fixture's sword and gold block, on purpose. */
    private static final Item HELD = Items.GOLDEN_APPLE;
    /** What the living host holds, distinct again, so "whose hand" is answerable from the record. */
    private static final Item HOST_HELD = Items.NETHERITE_AXE;

    /**
     * Pixels that have to differ for "the subject appeared" to mean anything — low enough to survive
     * a different resource pack, high enough that a moved cloud cannot reach it. Measured: 250k.
     */
    private static final int APPEARED_PIXELS = 2000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "world")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        // ⚠️ Before the editor opens, not after. Single-player stops ticking its server behind a
        // screen, so an inventory written while the editor is up would not reach the client — and
        // the editor section below is precisely about what the CLIENT's player is holding.
        s.server(
                "put something in the player's hand",
                sc -> sc.player().getInventory().setItem(sc.player().getInventory().selected, new ItemStack(HELD)));

        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200)
                .step(
                        "author a subject carrying one of each",
                        ctx -> ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createItemRendererPrefab())));

        editorSection(s);
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.check("⭐ whatever its size, its normals are of length one, so it is lit as it is unscaled", ctx -> {
            Matrix4f scaled = new Matrix4f().rotateY(0.6f).rotateX(0.3f).scale(16f);
            var block = new NormalLengths();
            VanillaDrawing.drawBlock(
                    block.context(), EsFixtures.FIXTURE_BLOCK.defaultBlockState(), scaled, LightSampling.POINT);
            var item = new NormalLengths();
            VanillaDrawing.drawItem(item.context(), new ItemStack(HELD), ItemDisplayContext.NONE, scaled, null);
            ctx.log("block " + block.lengths + ", item " + item.lengths);
            return block.ofOne() && item.ofOne();
        });

        worldSection(s);
        livingHostSection(s);
        teardown(s);
    }

    /** Takes what is drawn into it for the lengths of its normals alone. */
    private static final class NormalLengths implements VertexConsumer {

        private final DoubleSummaryStatistics lengths = new DoubleSummaryStatistics();

        private PrefabRenderContext context() {
            return new PrefabRenderContext(new PoseStack(), type -> this, LightTexture.FULL_BRIGHT, false);
        }

        private boolean ofOne() {
            return lengths.getCount() > 0 && lengths.getMin() > 0.98 && lengths.getMax() < 1.02;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            lengths.accept(Math.sqrt(x * x + y * y + z * z));
            return this;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }
    }

    /** <b>The editor has no entity, so the local player stands in</b> — {@code VanillaDrawing.hostFor}. */
    private static void editorSection(ScenarioBuilder s) {
        s.settleMs(600)
                .step("hang an inventory renderer off the open document", ctx -> {
                    var editor = EsUiTest.editor(ctx);
                    ESObject root = editor.prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject hand = new ESObject("PreviewHand");
                    hand.transform().localPosition().set(0f, 1f, 0f);
                    var worn = new InventoryRendererComponent();
                    worn.setSlot(EntityItemSlot.MAIN_HAND);
                    hand.addComponent(worn);
                    root.addChild(hand);
                    ctx.put(PREVIEW_OBJECT, hand);
                    EsUiTest.prefab(ctx).select(hand);
                    VanillaDrawing.recordDraws(true);
                })
                .settleMs(900);

        s.group("the preview draws what the person at the keyboard is holding", g -> g
                // ⚠️ The whole record, not a substring: a drawer that ignored the author's display
                // context would draw the right item at the wrong size, silently.
                .check("the player's item was submitted, with the author's display context", ctx -> {
                    Set<String> drawn = VanillaDrawing.recordedDraws();
                    ctx.log("submitted in the editor: " + drawn);
                    return drawn.contains("item " + key(HELD) + " x1 @none");
                })
                // ⚠️⚠️ The gate asked directly, because nothing in the world can ask it: a mounted
                // tree always has a host, so "no host AND not a preview" never arises from a spawned
                // subject — removing the gate changed no picture here at all, which a mutation sweep
                // found. What it protects is the next GUI that renders a prefab.
                .check("a world tree with no host does not borrow the viewer's hand", ctx -> {
                    ESObject detached = new ESObject("Detached");
                    var worn = new InventoryRendererComponent();
                    detached.addComponent(worn);
                    var tree = PrefabInstance.in(ESAssets.NONE).adopt(detached);
                    try {
                        ctx.log("host of a detached world tree: " + VanillaDrawing.hostFor(worn));
                        return VanillaDrawing.hostFor(worn) == null
                                && worn.stackFor(VanillaDrawing.hostFor(worn)).isEmpty();
                    } finally {
                        tree.destroy();
                    }
                })
                // ⚠️ The one row this component builds by hand. A row that stopped appearing — or
                // appeared for all eight slots — is invisible to every other assertion here.
                .check("the container index row exists for 'container' and for nothing else", ctx -> {
                    var component = new InventoryRendererComponent();
                    int named = configuratorRows(component);
                    component.setSlot(EntityItemSlot.CONTAINER);
                    int container = configuratorRows(component);
                    ctx.log("rows: " + named + " named, " + container + " for container");
                    return container == named + 1;
                })
                .check("an Item Renderer's item is searched on its row's own line, not inside the fold", ctx -> {
                    var group = new ConfiguratorGroup("probe");
                    new ItemRendererComponent().buildConfigurator(group);
                    for (var row : group.getConfigurators()) {
                        if (row instanceof ConfiguratorGroup stack
                                && row.getSourceField() != null
                                && row.getSourceField().getName().equals("stack")) {
                            boolean onLine = stack.inlineContainer.getChildren().stream()
                                    .anyMatch(child -> child instanceof RegistrySearchComponent);
                            boolean inFold = stack.getConfigurators().stream()
                                    .anyMatch(child -> child instanceof RegistrySearchComponent);
                            ctx.log("on the line " + onLine + ", in the fold " + inFold + ", fold rows "
                                    + stack.getConfigurators().size());
                            return onLine && !inFold && stack.getConfigurators().size() == 2;
                        }
                    }
                    return false;
                })
                .screenshot("60_item_render_editor"));

        s.step("take it back out of the project", ctx -> {
            ESObject hand = ctx.get(PREVIEW_OBJECT);
            if (hand != null) {
                hand.setParent(null, false);
            }
            VanillaDrawing.recordDraws(false);
        });
    }

    /**
     * <b>The world, on a host that holds nothing</b> — a studio entity is not a living one.
     *
     * <p>Both halves are the point: the author's item and block draw, and the inventory renderer's
     * slot resolves to nothing, which is what keeps the editor's stand-in out of the game.
     */
    private static void worldSection(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 30, player.getZ(), 0f, 0f);
                })
                .settleMs(600);

        s.server("spawn the subject and hold it in the air", sc -> {
                    ResourceLocation prefab = sc.get(PREFAB);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);
        // further back than the default 2.2 blocks: four unit-sized models plus a living host beside
        // them do not fit in it, and these screenshots are looked at
        EsUiTest.frameSubject(s, 4.0, 2.6, 4.0, 135f, 12f);
        s.settleMs(900)
                .step("start recording what is submitted", ctx -> VanillaDrawing.recordDraws(true))
                .settleMs(600);

        // ⚠️⚠️ A/B from ONE camera, by switching the renderers off. The obvious version — photograph
        // the empty sky, then spawn — measured the camera moving to frame the subject: 2.5M pixels
        // of 8M differed, and it would have passed with nothing drawn at all.
        s.step("photograph the subject, then switch its renderers off", ctx -> {
                    ctx.put(SUBJECT_ON, EsUiTest.screenSnapshot());
                    setRenderersEnabled(ctx, false);
                })
                .settleMs(600);

        s.group("the item and the block are on screen, and the empty hand is not", g -> g.check(
                        "switching them off changes the picture", ctx -> {
                            int[] on = ctx.get(SUBJECT_ON);
                            int differing = EsUiTest.pixelsDiffering(on, EsUiTest.screenSnapshot(), 8);
                            ctx.log("pixels differing with the renderers off: " + differing);
                            return differing >= APPEARED_PIXELS;
                        })
                // ⚠️ Both contexts: the prefab carries the same item twice, and the pair is the only
                // thing that tells "the author's choice was applied" from "some choice was".
                .check("the author's item was submitted, in both of its display contexts", ctx -> {
                    Set<String> drawn = VanillaDrawing.recordedDraws();
                    ctx.log("submitted in the world: " + drawn);
                    return drawn.contains("item " + key(EsFixtures.FIXTURE_ITEM) + " x1 @none")
                            && drawn.contains("item " + key(EsFixtures.FIXTURE_ITEM) + " x1 @thirdperson_righthand");
                })
                .check("and the block state with it", ctx -> {
                    String block = BuiltInRegistries.BLOCK
                            .getKey(EsFixtures.FIXTURE_BLOCK)
                            .toString();
                    return VanillaDrawing.recordedDraws().stream()
                            .anyMatch(entry -> entry.startsWith("block ") && entry.contains(block));
                })
                // ⚠️ The gate, not an incidental absence: a studio entity wears nothing, and the
                // editor's stand-in must not have followed the prefab into the world.
                .check("nothing was borrowed from the player's hand", ctx -> VanillaDrawing.recordedDraws().stream()
                        .noneMatch(entry -> entry.contains(key(HELD))))
                // ⚠️ Named for what it shows: this is the OFF half of the A/B. It used to be called
                // "61_item_render_world" and was a photograph of an empty field.
                .screenshot("61_item_render_world_renderers_off"));

        s.step("switch them back on", ctx -> setRenderersEnabled(ctx, true))
                .settleMs(600)
                .screenshot("62_item_render_world");
    }

    /**
     * Switches every one of the three kinds on the spawned subject's client tree.
     *
     * <p>⚠️ The client's copy, not the server's: the draw reads the tree the client built, and
     * toggling the server's would arrive a tick later and make the photograph depend on when.
     */
    private static void setRenderersEnabled(TestContext ctx, boolean enabled) {
        var tree = EsUiTest.studioHandle(ctx);
        if (tree == null) {
            return;
        }
        tree.root().forEachInSubtree(object -> {
            for (var component : object.components()) {
                if (component instanceof ItemRendererBase || component instanceof BlockRendererComponent) {
                    component.setEnabled(enabled);
                }
            }
        });
    }

    /**
     * <b>A living host</b>, which is the only kind an inventory renderer has anything to read.
     *
     * <p>Not the player: the local player is not drawn in first person and neither are its mounts,
     * so a prefab worn by the person holding the mouse proves nothing about a hand without also
     * moving the camera.
     *
     * <p>⚠️ An <b>armour stand</b> rather than a mob, which this was first written with: the zombie
     * was created, mounted, logged — and gone from the server two seconds later, because a test
     * world runs on peaceful. An armour stand is a {@code LivingEntity} with the same seven
     * equipment slots and no difficulty to survive.
     */
    private static void livingHostSection(ScenarioBuilder s) {
        s.server("an armour stand holding an axe, beside the subject, wearing the same prefab", sc -> {
                    ResourceLocation prefab = sc.get(PREFAB);
                    // ⚠️ Beside the studio entity the camera already frames, not at an offset from the
                    // player: an entity that is not drawn submits nothing, so being in shot is a
                    // precondition of the assertion rather than a detail of it.
                    Entity subject = null;
                    for (var entity : sc.level().getEntities().getAll()) {
                        if (entity instanceof StudioEntity) {
                            subject = entity;
                        }
                    }
                    if (subject == null) {
                        throw new IllegalStateException("the subject is not on the server");
                    }
                    var stand = EntityType.ARMOR_STAND.create(sc.level());
                    if (stand == null) {
                        throw new IllegalStateException("could not create an armour stand");
                    }
                    stand.moveTo(subject.getX() + 2.0, subject.getY(), subject.getZ(), 0f, 0f);
                    stand.setNoGravity(true);
                    stand.setInvulnerable(true);
                    stand.setSilent(true);
                    stand.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(HOST_HELD));
                    sc.level().addFreshEntity(stand);
                    // the API rather than the command: a selector that matches nothing reports success
                    IESEntity.of(stand).addESMount(ESMount.body(prefab));
                    sc.log("host #" + stand.getId() + " at " + stand.blockPosition() + " wearing " + prefab);
                })
                .timeoutMs(20_000)
                .waitUntil("its tree reaches the client", ctx -> hostTree(ctx) != null)
                .step("what the client made of it", ctx -> ctx.log(hostState(ctx)));

        s.settleMs(900)
                .step("record again, from nothing", ctx -> {
                    VanillaDrawing.recordDraws(false);
                    VanillaDrawing.recordDraws(true);
                })
                .settleMs(900);

        s.group("the inventory renderer reads the wearer's hand, not the viewer's", g -> g.check(
                        "the host's axe was submitted", ctx -> {
                            Set<String> drawn = VanillaDrawing.recordedDraws();
                            ctx.log("submitted with a living host: " + drawn);
                            return drawn.stream().anyMatch(entry -> entry.contains(key(HOST_HELD)));
                        })
                .check("and the player's apple still was not", ctx -> VanillaDrawing.recordedDraws().stream()
                        .noneMatch(entry -> entry.contains(key(HELD))))
                .screenshot("63_item_render_living_host"));
    }

    /** The client's copy of the living host's mounted tree, or null while it has not arrived. */
    @Nullable
    private static PrefabInstance hostTree(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof ArmorStand) {
                var tree = ESEntityRuntime.instance(entity, ESMount.BODY);
                if (tree != null) {
                    return tree;
                }
            }
        }
        return null;
    }

    /** What the client knows about that host — for the log, so a failure says where it stopped. */
    private static String hostState(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return "no client level";
        }
        StringBuilder out = new StringBuilder();
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand stand)) {
                continue;
            }
            var studio = IESEntity.of(stand);
            out.append("host #")
                    .append(stand.getId())
                    .append(" content=")
                    .append(studio.hasESContent())
                    .append(" mounts=")
                    .append(studio.esMounts().size())
                    .append(" mainhand=")
                    .append(stand.getItemBySlot(EquipmentSlot.MAINHAND))
                    .append("; ");
        }
        return out.isEmpty() ? "the client sees no armour stand" : out.toString();
    }

    /** How many rows a component's inspector would have right now. */
    private static int configuratorRows(ESComponent component) {
        var group = new ConfiguratorGroup("probe");
        component.buildConfigurator(group);
        return group.getConfigurators().size();
    }

    /** An item's registry name, which is what {@code VanillaDrawing} records it under. */
    private static String key(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /** Everything this put in the world, taken back out — scenarios share one client. */
    private static void teardown(ScenarioBuilder s) {
        s.step("stop recording", ctx -> VanillaDrawing.recordDraws(false)).server("remove the living host", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof ArmorStand stand) {
                    stand.discard();
                }
            }
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE).server("give gravity back", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es gravity true"));
    }
}
