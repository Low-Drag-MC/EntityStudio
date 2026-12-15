package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * A sequence player put in a scene (doc 69 §31): its Inspector has a row for each role of its sequence, each picking an
 * object of the scene being edited, and one for the anchor it is laid out on; what is picked is the scene's, on the
 * server's body as on this client's.
 */
@LDLRegisterClient(
        name = "es_sequence_player_scene",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequencePlayerSceneScenario implements UIScenario {

    private static final String CUTSCENE = "estest:uitest_scene_cutscene";
    private static final String PREFAB = "es.sequence_player_scene.prefab";
    private static final String DIRECTOR = "es.sequence_player_scene.director";
    private static final String PIG = "es.sequence_player_scene.pig";
    private static final String SPOT = "es.sequence_player_scene.spot";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "scene", "sequence")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("a sequence with two roles, and a prefab that plays it", ctx -> {
            Sequences.register(
                    CUTSCENE,
                    Sequence.builder()
                            .duration(1f)
                            .role("hero", tracks -> {})
                            .role("boss", tracks -> {})
                            .build());
            ESObject director = new ESObject("Director");
            SequencePlayerComponent player = director.addComponent(new SequencePlayerComponent());
            player.setSequenceRef(CUTSCENE);
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_sequence_director", director));
        });
        s.teardown("delete the prefab", ctx -> {
            ResourceLocation prefab = ctx.get(PREFAB);
            File file = prefab == null ? null : PrefabLoader.fileFor(prefab);
            if (file != null && file.isFile() && !file.delete()) {
                ctx.log("could not delete " + file);
            }
        });
        s.teardownServer("out of the edit level", sc -> SceneEditing.close(sc.player()));
        EsUiTest.openEditor(s);
        s.step("a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                .timeoutMs(30_000)
                .waitUntil("in its edit level, the editor back", SequencePlayerSceneScenario::inLevel)
                .settleMs(300);
        s.server("put in it: the director, a pig called Hero Pig, an anchor called Cut Spot", sc -> {
            ServerLevel level = sc.level();
            Vec3 at = sc.player().position();
            Entity director = StudioEntities.spawn(
                    level,
                    sc.<ResourceLocation>get(PREFAB),
                    at.add(2, 0, 2),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    null);
            Pig pig = EntityType.PIG.create(level);
            pig.moveTo(at.x + 4, at.y, at.z + 2, 0f, 0f);
            pig.setCustomName(Component.literal("Hero Pig"));
            pig.setNoAi(true);
            level.addFreshEntity(pig);
            SceneAnchor spot = ESEntities.SCENE_ANCHOR.get().create(level);
            spot.moveTo(at.x + 3, at.y, at.z + 5, 90f, 0f);
            spot.setCustomName(Component.literal("Cut Spot"));
            level.addFreshEntity(spot);
            sc.put(DIRECTOR, director == null ? null : director.getUUID());
            sc.put(PIG, pig.getUUID());
            sc.put(SPOT, spot.getUUID());
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "this client has the three, the director's tree built",
                        ctx -> component(ctx) != null && entity(ctx.get(PIG)) != null && entity(ctx.get(SPOT)) != null)
                // as a pick does: the Runtime pane only keeps a selection going while it is shown
                .step("the director selected in Runtime", ctx -> {
                    EsUiTest.editor(ctx)
                            .runtime
                            .select(DebugHierarchyNode.of(
                                    component(ctx).owner(), DebugHierarchyNode.Listing.EVERYTHING));
                    ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView);
                })
                .waitUntil(
                        "the Inspector on it, the sequence player folded",
                        ctx -> running(ctx) != null && running(ctx).groupOf(component(ctx)) != null)
                .step(
                        "unfold the sequence player, as a click on its bar does",
                        ctx -> running(ctx).groupOf(component(ctx)).setCollapse(false))
                .waitUntil(
                        "⭐ its Inspector: a row for each of the sequence's roles, and one for where it is laid out",
                        ctx -> running(ctx) != null
                                && laidOut(ctx, "#es_sequence_player_role_hero")
                                && laidOut(ctx, "#es_sequence_player_role_boss")
                                && laidOut(ctx, "#es_sequence_player_origin"))
                .check(
                        "and no word that it has to be in a scene: it is in one",
                        ctx -> !laidOut(ctx, "#es_sequence_player_not_in_a_scene"))
                .check("⭐ a role is offered the scene's bodies, not its anchors, found by their names", ctx -> {
                    List<String> found = new ArrayList<>();
                    row(ctx, "#es_sequence_player_role_hero").search("hero", found::add);
                    ctx.log("'hero' finds " + found);
                    List<String> all = new ArrayList<>();
                    row(ctx, "#es_sequence_player_role_hero").search("", all::add);
                    return found.equals(List.of(ctx.<UUID>get(PIG).toString()))
                            && all.contains("")
                            && !all.contains(ctx.<UUID>get(SPOT).toString());
                })
                .check("and where it is laid out the anchor too", ctx -> {
                    List<String> found = new ArrayList<>();
                    row(ctx, "#es_sequence_player_origin").search("cut", found::add);
                    return found.equals(List.of(ctx.<UUID>get(SPOT).toString()));
                })
                .step("the pig plays the hero", ctx -> row(ctx, "#es_sequence_player_role_hero")
                        .searchComponent
                        .setSelected(ctx.<UUID>get(PIG).toString(), true))
                .step("laid out on the anchor", ctx -> row(ctx, "#es_sequence_player_origin")
                        .searchComponent
                        .setSelected(ctx.<UUID>get(SPOT).toString(), true))
                .waitUntil(
                        "⭐ this client's director has them",
                        ctx -> ctx.<UUID>get(PIG).equals(component(ctx).roleObject("hero"))
                                && ctx.<UUID>get(SPOT).equals(component(ctx).originObject()))
                .timeoutMs(10_000)
                // the edit level is frozen: the server's body keeps them as the scene's overrides of its prefab, which
                // a world it is put into builds the component from
                .waitUntil("⭐ and so has the server's: the scene's own now, as a placement builds it", ctx -> {
                    SequencePlayerComponent served = asPlaced(ctx);
                    return served != null
                            && ctx.<UUID>get(PIG).equals(served.roleObject("hero"))
                            && ctx.<UUID>get(SPOT).equals(served.originObject())
                            && served.roleObject("boss") == null
                            && CUTSCENE.equals(served.sequenceRef());
                })
                .check(
                        "⭐ the rows name what was picked",
                        ctx -> row(ctx, "#es_sequence_player_role_hero")
                                        .searchComponent
                                        .getValue()
                                        .equals(ctx.<UUID>get(PIG).toString())
                                && EsUiTest.textOf(element(ctx, "#es_sequence_player_role_hero"))
                                        .contains("Hero Pig"))
                .screenshot("sequence_player_in_a_scene");
    }

    private static boolean inLevel(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        SceneSession session = editor == null ? null : editor.sceneSession();
        return SceneEditState.editing() && session != null && session.inLevel();
    }

    @Nullable
    private static Entity entity(@Nullable UUID id) {
        var level = Minecraft.getInstance().level;
        if (level == null || id == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity.getUUID().equals(id)) {
                return entity;
            }
        }
        return null;
    }

    /** This client's director's sequence player; null till its tree is built. */
    @Nullable
    private static SequencePlayerComponent component(TestContext ctx) {
        Entity director = entity(ctx.get(DIRECTOR));
        return director == null ? null : ESEntityRuntime.find(director, SequencePlayerComponent.class);
    }

    /**
     * The sequence player as the server's body would have it built where the scene is put: the prefab's own (as the
     * scenario wrote it) with the scene's overrides of it made; null while the server's body has none.
     */
    @Nullable
    private static SequencePlayerComponent asPlaced(TestContext ctx) {
        Entity director = entity(ctx.get(DIRECTOR));
        var found = director == null ? null : ServerSide.findEntity(director.getId());
        if (found == null
                || found.isEmpty()
                || IESEntity.of(found.get()).esMounts().isEmpty()) {
            return null;
        }
        MountOverrides overrides =
                IESEntity.of(found.get()).esMounts().getFirst().overrides();
        if (overrides.modified().isEmpty()) {
            return null;
        }
        SequencePlayerComponent prefab = new SequencePlayerComponent();
        prefab.setSequenceRef(CUTSCENE);
        List<NbtPatch.Change> changes = new ArrayList<>();
        overrides.modified().forEach(modification -> changes.add(modification.change()));
        NbtPatch.Result made = NbtPatch.apply(prefab.serialize(), changes);
        if (!made.unused().isEmpty()) {
            ctx.log("overrides the prefab's data has nowhere for: " + made.unused());
            return null;
        }
        SequencePlayerComponent placed = new SequencePlayerComponent();
        placed.deserialize(made.tag());
        return placed;
    }

    @Nullable
    private static RuntimeObjectInspector running(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof RuntimeObjectInspector shown
                ? shown
                : null;
    }

    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<String> row(TestContext ctx, String selector) {
        return (SearchComponentConfigurator<String>) element(ctx, selector);
    }

    private static UIElement element(TestContext ctx, String selector) {
        var found = ctx.query().select(selector).list();
        ctx.require(selector + " is there", !found.isEmpty());
        return found.getFirst().element();
    }

    private static boolean laidOut(TestContext ctx, String selector) {
        var found = ctx.query().select(selector).list();
        if (found.isEmpty()) {
            return false;
        }
        UIElement element = found.getFirst().element();
        return element.isDisplayed() && !ElementBounds.of(element).isEmpty();
    }
}
