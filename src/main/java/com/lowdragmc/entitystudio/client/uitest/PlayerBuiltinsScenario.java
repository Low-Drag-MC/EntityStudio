package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlendSpaces;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The built-in player's assets as an author meets them (doc 71 §12): listed as built-ins of their kinds, its blueprint
 * a graph the editor opens, and New › Prefab › Player starting a prefab as a copy of it.
 */
@LDLRegisterClient(
        name = "es_player_builtins",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerBuiltinsScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "player")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        s.group("the player's assets are built-ins of their kinds", g -> g.check(
                        "its skeleton",
                        ctx -> AssetLookup.findByRef(SkeletonResource.INSTANCE, PlayerModelAssets.SKELETON) != null)
                .check(
                        "its meshes",
                        ctx -> AssetLookup.findByRef(MeshResource.INSTANCE, PlayerModelAssets.meshRef("body")) != null)
                .check(
                        "its clips, under the name a reference uses",
                        ctx -> AssetLookup.findByRef(ClipResource.INSTANCE, PlayerModelAssets.clipRef("idle"))
                                == PlayerModelAssets.INSTANCE.clips().get("idle"))
                .check(
                        "its blend spaces",
                        ctx -> AssetLookup.findByRef(
                                        BlendSpaceResource.INSTANCE,
                                        PlayerBlendSpaces.ref(PlayerBlendSpaces.LOCOMOTION))
                                != null)
                .check(
                        "its skin-layer material",
                        ctx -> AssetLookup.findByRef(MaterialResource.INSTANCE, PlayerModelAssets.LAYER_MATERIAL)
                                != null)
                .check("and its blueprint, a document with graphs that runs the vanilla player update", ctx -> {
                    CompoundTag tag =
                            AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, PlayerModelAssets.BLUEPRINT);
                    if (tag == null || !tag.contains(AnimationBlueprint.MAIN_TAG) || !tag.contains("ir")) {
                        ctx.log("blueprint tag: " + (tag == null ? "missing" : tag.getAllKeys()));
                        return false;
                    }
                    AnimationBlueprint document = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag);
                    ctx.log("java update " + document.javaUpdate() + ", "
                            + document.variables().size() + " variables");
                    return VanillaPlayerAnimUpdate.ID_STRING.equals(document.javaUpdate())
                            && document.variables().size() == VanillaPlayerAnimUpdate.VARIABLES.size();
                }));

        s.step("open the File menu", ctx -> {
            String file = Component.translatable("editor.file").getString();
            List<UIElement> hit = new ArrayList<>();
            for (var ref : ctx.query().type(TextElement.class).withText(file).list()) {
                hit.add(ref.element());
            }
            ctx.require("one File tab", hit.size() == 1);
            UIElement tab = hit.get(0);
            float x = tab.getPositionX() + tab.getSizeWidth() / 2f;
            float y = tab.getPositionY() + tab.getSizeHeight() / 2f;
            ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
            ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
        });
        s.settleMs(200);
        EsUiTest.hoverMenuBranch(
                s,
                "open New",
                Component.translatable("ldlib.gui.editor.menu.new").getString());
        s.settleMs(200);
        EsUiTest.hoverMenuBranch(
                s,
                "open Prefab",
                Component.translatable(ESPrefabProject.TYPE.name).getString());
        s.settleMs(200).screenshot("01_new_prefab_menu");
        EsUiTest.clickMenuLeaf(
                s,
                "start from the player",
                Component.translatable("es.prefab.new.player").getString());

        s.settleMs(400)
                .waitUntil(
                        "a prefab is open",
                        ctx -> ESEditor.current() != null && ESEditor.current().prefabRoot() != null)
                .check(
                        "unsaved, a copy rather than the built-in",
                        ctx -> ESEditor.current().prefabId() == null)
                .check("with the player's tree: its blueprint and skin settings on the root", ctx -> {
                    ESObject root = ESEditor.current().prefabRoot();
                    AnimationBlueprintComponent animator = root.getComponent(AnimationBlueprintComponent.class);
                    ctx.log("root " + root.name() + ", blueprint "
                            + (animator == null ? "none" : animator.blueprintRef()));
                    return animator != null
                            && PlayerModelAssets.BLUEPRINT.equals(animator.blueprintRef())
                            && root.getComponent(PlayerSkinComponent.class) != null;
                })
                .settleMs(800)
                .screenshot("02_player_template");
    }
}
