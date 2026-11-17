package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

/**
 * A scene's settings (doc 65 §5.4): its background and its bounds, and whether the bounds are drawn.
 */
public final class SceneView extends View {

    public static final String ID = "es_scene_view";
    private static final int WORLD_LIMIT = 30_000_000;

    private final SceneSession session;
    private final Label status = new Label();
    private final Button enter = new Button();
    private final Inspector inspector = new Inspector();

    @Nullable
    private String statusKey;

    /** How often, away from its level, whether blocks are kept for it is looked for: it reads a folder. */
    private static final int KEPT_LOOK_TICKS = 20;

    private int sinceKeptLooked = KEPT_LOOK_TICKS;
    private boolean keptWaiting;

    /** Only a dimension's terrain has one to pick. */
    @Nullable
    private Configurator dimensionRow;

    SceneView(SceneSession session) {
        super("es.view.scene", Icons.MODEL);
        this.session = session;
        setId(ID);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));
        status.setId(ID + "_status");
        status.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true).adaptiveWidth(false));
        status.layout(l -> {
            l.widthPercent(100);
            l.paddingAll(4);
        });
        enter.setText(Component.translatable("es.scene.enter"));
        enter.setId(ID + "_enter");
        enter.setOnClick(e -> session.enter());
        enter.layout(l -> l.marginHorizontal(4));
        enter.setDisplay(false);
        inspector.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChildren(status, enter, inspector);
        inspector.inspect(rows());
        addEventListener(UIEvents.TICK, e -> showStatus());
    }

    private SceneSettings settings() {
        return session.project.settings();
    }

    private void showStatus() {
        boolean away = !session.inLevel() && ClientSceneEditing.canRequest() && !session.busy();
        if (!away) {
            sinceKeptLooked = KEPT_LOOK_TICKS;
        } else if (++sinceKeptLooked >= KEPT_LOOK_TICKS) {
            sinceKeptLooked = 0;
            keptWaiting = session.keptKey() != null;
        }
        String key = session.inLevel()
                ? "es.scene.status.editing"
                : !ClientSceneEditing.canRequest()
                        ? "es.scene.status.singleplayer"
                        : session.busy()
                                ? "es.scene.status.busy"
                                : keptWaiting ? "es.scene.status.kept" : "es.scene.status.away";
        if (!key.equals(statusKey)) {
            statusKey = key;
            status.setText(Component.translatable(key));
        }
        // not while on its way in
        enter.setDisplay(away && ClientSceneEditing.holder() != session);
        if (dimensionRow != null) {
            dimensionRow.setDisplay(settings().background().kind() == SceneBackground.Kind.TERRAIN);
        }
    }

    private IConfigurable rows() {
        return new IConfigurable() {
            @Override
            public void buildConfigurator(ConfiguratorGroup father) {
                var background = new ConfiguratorGroup("es.scene.background").setCollapse(false);
                father.addConfigurators(background);
                background.addConfigurators(
                        id(
                                new SelectorConfigurator<>(
                                        "es.scene.background.kind",
                                        () -> settings().background().kind(),
                                        kind -> session.changeBackground(new SceneBackground(
                                                kind, settings().background().dimension())),
                                        SceneBackground.Kind.FLAT,
                                        true,
                                        List.of(SceneBackground.Kind.values()),
                                        kind -> "es.scene.background." + kind.getSerializedName()),
                                "background"),
                        dimensionRow = id(
                                new SelectorConfigurator<>(
                                        "es.scene.background.dimension",
                                        () -> settings().background().dimension(),
                                        dimension -> session.changeBackground(
                                                new SceneBackground(SceneBackground.Kind.TERRAIN, dimension)),
                                        Level.OVERWORLD,
                                        true,
                                        dimensions(),
                                        dimension -> dimension.location().toString()),
                                "background_dimension"));
                var bounds = new ConfiguratorGroup("es.scene.bounds").setCollapse(false);
                father.addConfigurators(bounds);
                bounds.addConfigurators(
                        coordinate("min_x", BoundingBox::minX, (box, v) -> corners(v, box.minY(), box.minZ(), box)),
                        coordinate("min_y", BoundingBox::minY, (box, v) -> corners(box.minX(), v, box.minZ(), box)),
                        coordinate("min_z", BoundingBox::minZ, (box, v) -> corners(box.minX(), box.minY(), v, box)),
                        coordinate("max_x", BoundingBox::maxX, (box, v) -> farCorner(box, v, box.maxY(), box.maxZ())),
                        coordinate("max_y", BoundingBox::maxY, (box, v) -> farCorner(box, box.maxX(), v, box.maxZ())),
                        coordinate("max_z", BoundingBox::maxZ, (box, v) -> farCorner(box, box.maxX(), box.maxY(), v)),
                        id(
                                new BooleanConfigurator(
                                        "es.scene.bounds.shown",
                                        session::showsBounds,
                                        session::setShowsBounds,
                                        true,
                                        true),
                                "bounds_shown"),
                        frameButton());
            }

            @Nullable
            @Override
            public IConfigurableHistory createHistoryRecorder() {
                // the session puts each change on the editor's History itself
                return null;
            }
        };
    }

    private Configurator coordinate(
            String field, ToIntFunction<BoundingBox> read, BiFunction<BoundingBox, Integer, BoundingBox> write) {
        return id(
                new NumberConfigurator(
                                "es.scene.bounds." + field,
                                () -> read.applyAsInt(settings().bounds()),
                                value -> session.changeBounds(
                                        write.apply(settings().bounds(), value.intValue()), field),
                                0,
                                true)
                        .setRange(-WORLD_LIMIT, WORLD_LIMIT),
                "bounds_" + field);
    }

    /** The near corner moved; the far one stays — swapped round if the near one passed it, as a box has them. */
    private static BoundingBox corners(int x, int y, int z, BoundingBox box) {
        return BoundingBox.fromCorners(new BlockPos(x, y, z), new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
    }

    private static BoundingBox farCorner(BoundingBox box, int x, int y, int z) {
        return BoundingBox.fromCorners(new BlockPos(box.minX(), box.minY(), box.minZ()), new BlockPos(x, y, z));
    }

    private Configurator frameButton() {
        var row = new Configurator();
        var button = new Button();
        button.setText(Component.translatable("es.scene.bounds.frame"));
        button.setId(ID + "_frame");
        button.setOnClick(e -> session.frameBounds());
        button.layout(l -> l.flexGrow(1));
        row.inlineContainer.addChild(button);
        return row;
    }

    /** The world's dimensions a background can be the terrain of: not the sandboxes. */
    private static List<ResourceKey<Level>> dimensions() {
        var connection = Minecraft.getInstance().getConnection();
        List<ResourceKey<Level>> out = new ArrayList<>();
        if (connection != null) {
            for (ResourceKey<Level> key : connection.levels()) {
                if (!Sandboxes.isSandbox(key)) {
                    out.add(key);
                }
            }
        }
        if (out.isEmpty()) {
            out.add(Level.OVERWORLD);
        }
        out.sort(Comparator.comparing(key -> key.location().toString()));
        return out;
    }

    private static <T extends Configurator> T id(T row, String name) {
        row.setId(ID + "_" + name);
        return row;
    }
}
