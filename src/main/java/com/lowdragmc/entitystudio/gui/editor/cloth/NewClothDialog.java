package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.browser.FileOps;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventListener;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A new cloth, asked for in one place (doc 72 §5): the mesh it is part of, picked from the library, never typed; which
 * part of it is cloth, by the names the model gave its parts; optionally another part to simulate instead, and the
 * physics asset it hits. While it cannot be made, why — under the rows, not in a greyed button's hover. Made from the
 * cloth panel's menu, and from a renderer's Cloth row with the renderer's mesh filled in.
 */
public final class NewClothDialog {

    /** Wide enough for a part's material name and number in its selector at the default size */
    private static final float WIDTH = 360, HEIGHT = 240;
    /** The simulated part's choice for "the part drawn as cloth" */
    private static final int SAME = -1;

    @Nullable
    private static Dialog open;

    private NewClothDialog() {}

    /** The dialog open now, or null — what a test drives. */
    @Nullable
    public static Dialog open() {
        return open != null && open.getModularUI() != null ? open : null;
    }

    /**
     * @param into    where the cloth is written
     * @param meshRef the mesh to start on, {@code ""} for none
     * @param created told where the new cloth went, after it is written
     */
    public static void show(UIElement from, ClothContainer into, String meshRef, Consumer<IResourcePath> created) {
        ModularUI ui = from.getModularUI();
        if (ui == null || open() != null) {
            return;
        }
        String[] mesh = {meshRef == null ? "" : meshRef};
        int[] part = {defaultPart(mesh[0])};
        int[] sim = {SAME};
        String[] physics = {""};
        String[] name = {defaultName(mesh[0])};
        // the name the library last refused to write, while it is still the one typed
        String[] notWritten = {null};

        Dialog dialog = new Dialog();
        dialog.setId("es_cloth_new_dialog");
        dialog.setTitle("es.cloth.new.title");
        UIElement root = ui.ui.rootElement;
        // as tall as what it holds, which changes once a mesh is picked: centred upright each time its height does
        float[] centredFor = {-1};
        dialog.addEventListener(UIEvents.TICK, e -> {
            float height = dialog.overlay.getSizeHeight();
            if (height > 0 && height != centredFor[0]) {
                centredFor[0] = height;
                dialog.overlay.getLayout().top(Math.max(0, (root.getSizeHeight() - height) / 2));
            }
        });
        dialog.windowMode(
                root.getPositionX() + (root.getSizeWidth() - WIDTH) / 2,
                root.getPositionY() + (root.getSizeHeight() - HEIGHT) / 2,
                WIDTH,
                HEIGHT);
        dialog.overlay.getLayout().heightAuto();
        // unset, not 0: any flex shorthand makes the basis 0, and the window then shrinks its own parts away
        dialog.contentContainer.getLayout().flex(Float.NaN);
        // the editor still usable under it: a mesh is dragged in from the Mesh panel
        dialog.allowInteraction();
        // allowInteraction centres the dialog's own box while windowMode places the window from the parent's origin
        // (NewChainDialog's note): back to the origin, and the box, no longer the window's, takes no clicks
        dialog.getLayout().alignSelf(AlignItems.FLEX_START);
        dialog.setAllowHitTest(false);
        dialog.setClickOutsideClose(false);
        // a press in the Mesh panel to drag a mesh in takes the focus: that must not close it. Escape still does
        dialog.setAutoClose(false);
        dialog.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                dialog.close();
                e.stopPropagation();
            }
        });

        UIElement body = new UIElement();
        body.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        Label why = new Label();
        why.setId("es_cloth_new_why");
        why.textStyle(style -> style.textColor(ColorPattern.RED.color));
        Label hint = new Label();
        hint.setText("es.cloth.new.hint");
        for (Label text : new Label[] {why, hint}) {
            // a wrapping line is as tall as its lines, or the next one is drawn over it
            text.textStyle(
                    style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
            text.layout(l -> l.widthPercent(100).minWidth(0));
        }
        Runnable[] build = new Runnable[1];
        build[0] = () -> {
            body.clearAllChildren();
            StringConfigurator nameRow =
                    new StringConfigurator("es.cloth.new.name", () -> name[0], v -> name[0] = v, "", true);
            nameRow.setTips("es.cloth.new.name.tips");
            nameRow.setId("es_cloth_new_name");
            body.addChild(ConfiguratorLayouts.shrinkLabel(nameRow));
            AssetRefConfigurator<Mesh> meshRow = new AssetRefConfigurator<>(
                    "es.cloth.new.mesh",
                    () -> mesh[0],
                    ref -> {
                        String picked = ref == null ? "" : ref;
                        if (!picked.equals(mesh[0])) {
                            mesh[0] = picked;
                            part[0] = defaultPart(picked);
                            sim[0] = SAME;
                            if (name[0].isEmpty() || name[0].equals(defaultName(""))) {
                                name[0] = defaultName(picked);
                            }
                            build[0].run();
                        }
                    },
                    MeshResource.INSTANCE,
                    Mesh.class,
                    ref -> MeshResource.INSTANCE.getIcon());
            meshRow.setTips("es.cloth.new.mesh.tips");
            meshRow.setId("es_cloth_new_mesh");
            body.addChild(ConfiguratorLayouts.shrinkLabel(meshRow));
            Mesh picked = ClothParts.mesh(mesh[0]);
            if (picked != null) {
                List<Integer> parts = new ArrayList<>();
                for (int s = 0; s < picked.submeshCount(); s++) {
                    parts.add(s);
                }
                SelectorConfigurator<Integer> partRow = new SelectorConfigurator<>(
                        "es.cloth.new.part",
                        () -> part[0],
                        v -> part[0] = v,
                        part[0],
                        true,
                        parts,
                        s -> ClothParts.label(mesh[0], picked, s).getString());
                partRow.setTips("es.cloth.new.part.tips");
                partRow.setId("es_cloth_new_part");
                body.addChild(ConfiguratorLayouts.shrinkLabel(partRow));
                List<Integer> sims = new ArrayList<>();
                sims.add(SAME);
                sims.addAll(parts);
                SelectorConfigurator<Integer> simRow = new SelectorConfigurator<>(
                        "es.cloth.new.sim",
                        () -> sim[0],
                        v -> sim[0] = v,
                        SAME,
                        true,
                        sims,
                        s -> s == SAME
                                ? Component.translatable("es.cloth.parts.sim.same")
                                        .getString()
                                : ClothParts.label(mesh[0], picked, s).getString());
                simRow.setTips("es.cloth.new.sim.tips");
                simRow.setId("es_cloth_new_sim");
                body.addChild(ConfiguratorLayouts.shrinkLabel(simRow));
            }
            AssetRefConfigurator<PhysicsAsset> physicsRow = new AssetRefConfigurator<>(
                    "es.cloth.new.physics",
                    () -> physics[0],
                    ref -> physics[0] = ref == null ? "" : ref,
                    PhysicsAssetResource.INSTANCE,
                    PhysicsAsset.class,
                    ref -> PhysicsAssetResource.INSTANCE.getIcon());
            physicsRow.setTips("es.cloth.new.physics.tips");
            physicsRow.setId("es_cloth_new_physics");
            body.addChild(ConfiguratorLayouts.shrinkLabel(physicsRow));
            body.addChild(hint);
            body.addChild(why);
        };
        build[0].run();
        dialog.addContent(body);

        Button create = new Button();
        create.setId("es_cloth_new_create");
        create.setText("es.cloth.new.create").setOnClick(e -> {
            Mesh picked = ClothParts.mesh(mesh[0]);
            if (picked == null || whyNot(mesh[0], part[0], sim[0]) != null || nameProblem(name[0]) != null) {
                return;
            }
            ClothAsset asset = ClothAsset.create(mesh[0], picked, part[0], sim[0] == SAME ? -1 : sim[0]);
            asset.physicsAsset = physics[0];
            IResourcePath path = into.create(asset, name[0].isBlank() ? defaultName(mesh[0]) : name[0].trim());
            if (path == null) {
                // refused by the library all the same: said here, the dialog left open, nothing pointed at it
                notWritten[0] = name[0];
                return;
            }
            dialog.close();
            created.accept(path);
        });
        Button cancel = new Button();
        cancel.setText("es.cloth.new.cancel").setOnClick(e -> dialog.close()).setId("es_cloth_new_cancel");
        Runnable refresh = () -> {
            String badName = nameProblem(name[0]);
            Component reason = badName != null
                    ? Component.translatable(badName)
                    : name[0].equals(notWritten[0])
                            ? Component.translatable("es.cloth.new.why.not_written")
                            : whyNot(mesh[0], part[0], sim[0]);
            create.setActive(reason == null);
            why.setText(reason == null ? Component.empty() : reason);
            why.setDisplay(reason != null);
        };
        refresh.run();
        body.addEventListener(UIEvents.TICK, e -> refresh.run());
        dialog.addButton(create);
        dialog.addButton(cancel);
        UIEventListener closeWithOwner = e -> dialog.close();
        from.addEventListener(UIEvents.REMOVED, closeWithOwner);
        dialog.addEventListener(UIEvents.REMOVED, e -> {
            from.removeEventListener(UIEvents.REMOVED, closeWithOwner);
            if (open == dialog) {
                open = null;
            }
        });
        open = dialog;
        dialog.show(ui);
    }

    /**
     * Why a typed name cannot name a cloth file, as a translation key, or null when it can — empty is fine, the default
     * name is used. The file is written in the library's one folder, under the name: a {@code /} would put it in another
     * and a character a file name cannot hold would write nothing, which the library only says in its log.
     */
    @Nullable
    static String nameProblem(String name) {
        String trimmed = name.trim();
        return trimmed.isEmpty() || FileOps.isValidName(trimmed) ? null : "es.cloth.new.why.bad_name";
    }

    /** Why a cloth cannot be made of this, or null when it can. */
    @Nullable
    static Component whyNot(String meshRef, int part, int sim) {
        Mesh mesh = ClothParts.mesh(meshRef);
        if (mesh == null) {
            return Component.translatable(meshRef.isEmpty() ? "es.cloth.new.why.no_mesh" : "es.cloth.new.why.missing");
        }
        if (!mesh.isSkinned()) {
            return Component.translatable("es.cloth.new.why.no_bones");
        }
        // the same test as the Parts pane offers parts by: what passes here builds
        Component why = ClothParts.whyNotCloth(mesh, part);
        return why != null || sim == SAME ? why : ClothParts.whyNotCloth(mesh, sim);
    }

    /** The last part that can be cloth: on a body with a cape or a skirt added to it, usually the one wanted. */
    private static int defaultPart(String meshRef) {
        Mesh mesh = ClothParts.mesh(meshRef);
        List<Integer> parts = mesh == null ? List.of() : ClothParts.clothParts(mesh);
        return parts.isEmpty() ? 0 : parts.getLast();
    }

    private static String defaultName(String meshRef) {
        String mesh = meshRef.isEmpty() ? "" : AssetLookup.displayName(meshRef);
        return mesh.isEmpty() ? "cloth" : mesh + "_cloth";
    }
}
