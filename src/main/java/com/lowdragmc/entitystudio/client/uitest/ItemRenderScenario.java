package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

import java.util.Set;

/**
 * <b>The three renderers that draw the game's own geometry</b> — an item, a block state, and
 * whatever the wearer is holding (doc 38).
 *
 * <p>Two hosts and three questions. The <b>world</b> answers "does it reach the screen", which no
 * unit test can: these go through Minecraft's own item and block renderers into the frame's vanilla
 * buffer, and everything between the submission and a pixel belongs to the game. The <b>editor</b>
 * answers the substitution — a preview has no entity, so the local player stands in, and that branch
 * exists nowhere else. And a <b>living host</b> answers the one thing the two above share a blind
 * spot about: that an inventory renderer reads <i>the wearer's</i> slot rather than the player's.
 *
 * <p>⚠️ Which stack was submitted is read from {@link VanillaDrawing#recordedDraws()} rather than
 * from the picture. A renderer pointed at the wrong slot draws the wrong item perfectly, and the
 * three subjects here are a sword, a gold block and an apple precisely so that a confusion between
 * them cannot pass. The pixels are asserted too — a submission nothing rasterised is the other half
 * — but they are asserted as "something appeared", which is all a photograph can honestly say when
 * the colours belong to whatever resource pack is loaded.
 */
@LDLRegisterClient(name = "es_item_render", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ItemRenderScenario implements UIScenario {

    private static final String PREFAB = "es.item_render.prefab";
    private static final String SUBJECT_ON = "es.item_render.subject_on";
    private static final String PREVIEW_OBJECT = "es.item_render.preview_object";

    /** What the player holds — distinct from the fixture's sword and gold block, on purpose. */
    private static final net.minecraft.world.item.Item HELD = Items.GOLDEN_APPLE;
    /** What the living host holds, distinct again, so "whose hand" is answerable from the record. */
    private static final net.minecraft.world.item.Item HOST_HELD = Items.NETHERITE_AXE;

    /**
     * Pixels that have to differ for "the subject appeared" to mean anything.
     *
     * <p>A unit-sized item and a whole block a couple of metres from the camera cover thousands;
     * this is low enough to survive a different resource pack and high enough that a moved cloud
     * cannot reach it on its own.
     */
    private static final int APPEARED_PIXELS = 2000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "world").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // ⚠️ Before the editor opens, not after. Single-player stops ticking its server behind a
        // screen, so an inventory written while the editor is up would not reach the client — and
        // the editor section below is precisely about what the CLIENT's player is holding.
        s.server("put something in the player's hand", sc ->
                sc.player().getInventory().setItem(sc.player().getInventory().selected,
                        new ItemStack(HELD)));

        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author a subject carrying one of each", ctx ->
                ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createItemRendererPrefab())));

        editorSection(s);
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        worldSection(s);
        livingHostSection(s);
        teardown(s);
    }

    /**
     * <b>The editor has no entity, so the local player stands in.</b>
     *
     * <p>The branch is two lines in {@code VanillaDrawing.hostFor} and it is the difference between
     * a preview worth looking at and a permanently empty one. It is also gated — a tree in the world
     * with no host draws the empty slot it really has — which is why the world section below asserts
     * the absence as carefully as this one asserts the presence.
     */
    private static void editorSection(ScenarioBuilder s) {
        s.settleMs(600).step("hang an inventory renderer off the open document", ctx -> {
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
            editor.onObjectSelected(hand);
            VanillaDrawing.recordDraws(true);
        }).settleMs(900);

        s.group("the preview draws what the person at the keyboard is holding", g -> g
                // ⚠️ The whole record, not a substring of it: the display context is part of what
                // was submitted, and a drawer that ignored the author's choice and always asked for
                // one of Minecraft's own would draw the right item at the wrong size, silently.
                .check("the player's item was submitted, with the author's display context", ctx -> {
                    Set<String> drawn = VanillaDrawing.recordedDraws();
                    ctx.log("submitted in the editor: " + drawn);
                    return drawn.contains("item " + key(HELD) + " x1 @none");
                })
                // ⚠️⚠️ The gate itself, asked directly, because nothing in the world can ask it: a
                // tree that is mounted always has a host, so "host is missing AND this is not a
                // preview" never arises from a spawned subject. Removing the gate therefore changed
                // no picture in this scenario at all — a mutation sweep found exactly that — and the
                // rule it states is the difference between a future GUI that renders a prefab and
                // one that shows the viewer their own inventory.
                .check("a world tree with no host does not borrow the viewer's hand", ctx -> {
                    ESObject detached = new ESObject("Detached");
                    var worn = new InventoryRendererComponent();
                    detached.addComponent(worn);
                    var tree = com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance
                            .in(com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.NONE)
                            .adopt(detached);
                    try {
                        ctx.log("host of a detached world tree: " + VanillaDrawing.hostFor(worn));
                        return VanillaDrawing.hostFor(worn) == null
                                && worn.stackFor(VanillaDrawing.hostFor(worn)).isEmpty();
                    } finally {
                        tree.destroy();
                    }
                })
                // ⚠️ The container index is the one row this component builds by hand, because it
                // means nothing for seven of the eight slots. A row that stopped appearing — or one
                // that appeared for all of them — is invisible to every other assertion here.
                .check("the container index row exists for 'container' and for nothing else", ctx -> {
                    var component = new InventoryRendererComponent();
                    int named = configuratorRows(component);
                    component.setSlot(EntityItemSlot.CONTAINER);
                    int container = configuratorRows(component);
                    ctx.log("rows: " + named + " named, " + container + " for container");
                    return container == named + 1;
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
     * <b>The world, on a host that holds nothing</b> — a studio entity is not a living one, so it
     * has no hand at all.
     *
     * <p>Both halves are the point. The item and the block are the author's, and they draw. The
     * inventory renderer's slot resolves to nothing, and it draws nothing — which is what makes the
     * editor's substitution above a preview affordance rather than a rule that leaked into the game.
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
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).timeoutMs(20_000).waitUntil("the entity reaches the client",
                ctx -> EsUiTest.studioEntity(ctx) != null);
        // ⚠️ Further back than the default framing: this prefab is four unit-sized models spread
        // over two and a half blocks plus a living host beside it, and the default 2.2 blocks puts
        // half of that off the edge — which matters because these screenshots are looked at.
        EsUiTest.frameSubject(s, 4.0, 2.6, 4.0, 135f, 12f);
        s.settleMs(900).step("start recording what is submitted", ctx -> VanillaDrawing.recordDraws(true))
                .settleMs(600);

        // ⚠️⚠️ The photographs are taken with the renderers switched off and on again, from ONE
        // camera. The obvious version — photograph the empty sky, then spawn — measured the camera
        // moving to frame the subject: two and a half million pixels differed, of eight million, and
        // it would have passed with nothing drawn at all.
        s.step("photograph the subject, then switch its three renderers off", ctx -> {
            ctx.put(SUBJECT_ON, EsUiTest.screenSnapshot());
            setRenderersEnabled(ctx, false);
        }).settleMs(600);

        s.group("the item and the block are on screen, and the empty hand is not", g -> g
                .check("switching them off changes the picture", ctx -> {
                    int[] on = ctx.get(SUBJECT_ON);
                    int differing = EsUiTest.pixelsDiffering(on, EsUiTest.screenSnapshot(), 8);
                    ctx.log("pixels differing with the renderers off: " + differing);
                    return differing >= APPEARED_PIXELS;
                })
                // ⚠️ Both display contexts, because the prefab carries the same item twice under
                // different ones: the pair is the only thing here that can tell "the author's choice
                // was applied" from "some choice was applied".
                .check("the author's item was submitted, in both of its display contexts", ctx -> {
                    Set<String> drawn = VanillaDrawing.recordedDraws();
                    ctx.log("submitted in the world: " + drawn);
                    return drawn.contains("item " + key(EsFixtures.FIXTURE_ITEM) + " x1 @none")
                            && drawn.contains("item " + key(EsFixtures.FIXTURE_ITEM)
                                    + " x1 @thirdperson_righthand");
                })
                .check("and the block state with it", ctx -> {
                    String block = BuiltInRegistries.BLOCK.getKey(EsFixtures.FIXTURE_BLOCK).toString();
                    return VanillaDrawing.recordedDraws().stream()
                            .anyMatch(entry -> entry.startsWith("block ") && entry.contains(block));
                })
                // ⚠️ The gate, not an incidental absence: a studio entity wears nothing, and the
                // editor's stand-in must not have followed the prefab into the world.
                .check("nothing was borrowed from the player's hand",
                        ctx -> VanillaDrawing.recordedDraws().stream()
                                .noneMatch(entry -> entry.contains(key(HELD))))
                // ⚠️ Taken here on purpose: this is the half of the A/B with the renderers OFF, and
                // the file is named so. It used to be called "61_item_render_world" and was an empty
                // field — a screenshot whose name says one thing and shows the other.
                .screenshot("61_item_render_world_renderers_off"));

        s.step("switch them back on", ctx -> setRenderersEnabled(ctx, true)).settleMs(600)
                .screenshot("62_item_render_world");
    }

    /**
     * Switches every one of the three kinds on the spawned subject's client tree.
     *
     * <p>⚠️ The client's copy, not the server's. What this is photographing is a draw, and the draw
     * reads the tree the client built; toggling the server's would arrive a tick later through
     * replication and make the photograph depend on when it landed.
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
     * <p>⚠️ And an <b>armour stand</b> rather than a mob, which this was first written with. A
     * zombie was created, mounted, logged — and gone from the server two seconds later, because a
     * test world runs on peaceful and peaceful removes hostile mobs on the next tick. An armour
     * stand is a {@code LivingEntity} with the same seven equipment slots and no difficulty to
     * survive.
     */
    private static void livingHostSection(ScenarioBuilder s) {
        s.server("an armour stand holding an axe, beside the subject, wearing the same prefab", sc -> {
            ResourceLocation prefab = sc.get(PREFAB);
            // ⚠️ Placed against the studio entity the camera is already framing rather than at a
            // relative offset from the player. An entity that is not drawn submits nothing, so "is
            // it in shot" is a precondition of the assertion rather than a detail of it.
            net.minecraft.world.entity.Entity subject = null;
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof com.lowdragmc.entitystudio.runtime.entity.StudioEntity) {
                    subject = entity;
                }
            }
            if (subject == null) {
                throw new IllegalStateException("the subject is not on the server");
            }
            var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(sc.level());
            if (stand == null) {
                throw new IllegalStateException("could not create an armour stand");
            }
            stand.moveTo(subject.getX() + 2.0, subject.getY(), subject.getZ(), 0f, 0f);
            stand.setNoGravity(true);
            stand.setInvulnerable(true);
            stand.setSilent(true);
            stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                    new ItemStack(HOST_HELD));
            sc.level().addFreshEntity(stand);
            // the API rather than the command: a selector that matches nothing reports success
            com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(stand)
                    .addESMount(com.lowdragmc.entitystudio.runtime.entity.ESMount.body(prefab));
            sc.log("host #" + stand.getId() + " at " + stand.blockPosition() + " wearing " + prefab);
        }).timeoutMs(20_000).waitUntil("its tree reaches the client", ctx -> hostTree(ctx) != null)
                .step("what the client made of it", ctx -> ctx.log(hostState(ctx)));

        s.settleMs(900).step("record again, from nothing", ctx -> {
            VanillaDrawing.recordDraws(false);
            VanillaDrawing.recordDraws(true);
        }).settleMs(900);

        s.group("the inventory renderer reads the wearer's hand, not the viewer's", g -> g
                .check("the host's axe was submitted", ctx -> {
                    Set<String> drawn = VanillaDrawing.recordedDraws();
                    ctx.log("submitted with a living host: " + drawn);
                    return drawn.stream().anyMatch(entry -> entry.contains(key(HOST_HELD)));
                })
                .check("and the player's apple still was not",
                        ctx -> VanillaDrawing.recordedDraws().stream()
                                .noneMatch(entry -> entry.contains(key(HELD))))
                .screenshot("63_item_render_living_host"));
    }

    /** The client's copy of the living host's mounted tree, or null while it has not arrived. */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance hostTree(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
                var tree = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(entity,
                        com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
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
            if (!(entity instanceof net.minecraft.world.entity.decoration.ArmorStand)) {
                continue;
            }
            var studio = com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(entity);
            out.append("host #").append(entity.getId())
                    .append(" content=").append(studio.hasESContent())
                    .append(" mounts=").append(studio.esMounts().size())
                    .append(" mainhand=").append(((net.minecraft.world.entity.LivingEntity) entity)
                            .getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND))
                    .append("; ");
        }
        return out.isEmpty() ? "the client sees no armour stand" : out.toString();
    }

    /** How many rows a component's inspector would have right now. */
    private static int configuratorRows(com.lowdragmc.entitystudio.runtime.prefab.ESComponent component) {
        var group = new com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup("probe");
        component.buildConfigurator(group);
        return group.getConfigurators().size();
    }

    /** An item's registry name, which is what {@code VanillaDrawing} records it under. */
    private static String key(net.minecraft.world.item.Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /** Everything this put in the world, taken back out — scenarios share one client. */
    private static void teardown(ScenarioBuilder s) {
        s.step("stop recording", ctx -> VanillaDrawing.recordDraws(false))
                .server("remove the living host", sc -> {
                    for (var entity : sc.level().getEntities().getAll()) {
                        if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
                            entity.discard();
                        }
                    }
                });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("give gravity back", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es gravity true"));
    }
}
