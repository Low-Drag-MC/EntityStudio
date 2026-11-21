package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.gui.editor.configurator.PrefabRefRow;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

/**
 * A scene's panel: its status and the way into its edit level, import and export (or the paste under way), and its
 * settings (doc 65 §5.4): background, the player who simulates it, bounds and whether they are drawn.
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

    /** Ticks between looks for kept blocks while away from its level: each look reads a folder. */
    private static final int KEPT_LOOK_TICKS = 20;

    private int sinceKeptLooked = KEPT_LOOK_TICKS;
    private boolean keptWaiting;
    /** Import and export: what needs the scene in its level. */
    private final List<Button> levelButtons = new ArrayList<>();

    @Nullable
    private ConfiguratorGroup boundsGroup;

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
                ? SimulationState.active()
                        ? "es.scene.status.simulating"
                        : session.inWorldCopy() ? "es.scene.status.world_copy" : "es.scene.status.editing"
                : !ClientSceneEditing.canRequest()
                        ? "es.scene.status.singleplayer"
                        : ClientSceneEditing.waitsForHome(session)
                                ? "es.scene.status.from_world_waits"
                                : session.busy()
                                        ? "es.scene.status.busy"
                                        : keptWaiting ? "es.scene.status.kept" : "es.scene.status.away";
        if (!key.equals(statusKey)) {
            statusKey = key;
            status.setText(Component.translatable(key));
        }
        // not while on its way in, nor while it waits to be home to go in
        enter.setDisplay(away && ClientSceneEditing.holder() != session && !ClientSceneEditing.waitsForHome(session));
        boolean touch = canTouchLevel();
        // from the view's tick: LDLib2 does not tick an element that is not active
        levelButtons.forEach(button -> button.setActive(touch));
        if (!touch) {
            session.cancelPaste();
        }
    }

    /** Its rows again: a paste begun or done changes what they are. */
    void rebuild() {
        inspector.inspect(rows());
    }

    boolean boundsUnfolded() {
        return boundsGroup != null && !boundsGroup.isCollapse();
    }

    /** What reads the scene or writes into it: only in its edit level, and not while it is simulated. */
    private boolean canTouchLevel() {
        return session.inLevel() && !SimulationState.active();
    }

    private IConfigurable rows() {
        return new IConfigurable() {
            @Override
            public void buildConfigurator(ConfiguratorGroup father) {
                ScenePaste paste = session.paste();
                if (paste != null) {
                    father.addConfigurators(pasteRows(paste));
                } else {
                    father.addConfigurators(importRows());
                }
                var background = new ConfiguratorGroup("es.scene.background").setCollapse(false);
                father.addConfigurators(background);
                background.addConfigurators(id(
                        new SelectorConfigurator<>(
                                "es.scene.background.kind",
                                () -> settings().background().kind(),
                                kind -> session.changeBackground(new SceneBackground(kind)),
                                SceneBackground.Kind.FLAT,
                                true,
                                List.of(SceneBackground.Kind.values()),
                                kind -> "es.scene.background." + kind.getSerializedName()),
                        "background"));
                father.addConfigurators(playerRows());
                var bounds = new ConfiguratorGroup("es.scene.bounds").setCollapse(false);
                bounds.setTips("es.scene.bounds.tips");
                // clicked (unfolded, typed into): the Game view's gizmo goes onto them
                bounds.addEventListener(UIEvents.MOUSE_DOWN, e -> session.focusBounds(), true);
                boundsGroup = bounds;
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

    /** Import from a file, a structure of the game's or another scene; export the scene. */
    private ConfiguratorGroup importRows() {
        levelButtons.clear();
        Button file = button("es.scene.import.file", "import_file", () -> SceneImport.file(session));
        Button structure =
                button("es.scene.import.structure", "import_structure", () -> SceneImport.structure(session));
        Button scene = button("es.scene.import.scene", "import_scene", () -> SceneImport.scene(session));
        Button export = button("es.scene.export", "export", () -> SceneImport.export(session, exportName()));
        levelButtons.addAll(List.of(file, structure, scene, export));
        var group = new ConfiguratorGroup("es.scene.import").setCollapse(false);
        // one a row: a narrow view does not run their words into each other
        group.addConfigurators(
                buttons("import_file_row", file),
                buttons("import_structure_row", structure),
                buttons("import_scene_row", scene),
                buttons("export_row", export));
        return group;
    }

    /** One of the spawn row's choices: an anchor of the scene by its object id, or none. */
    public record SpawnChoice(Optional<UUID> id, Component name) {}

    /**
     * A player simulating the scene (doc 65 §10.20, §10.22, §10.24): the anchor they start at, picked here or from an
     * anchor's Inspector, and the prefab they play as. Either can be cleared here.
     */
    private ConfiguratorGroup playerRows() {
        var group = new ConfiguratorGroup("es.scene.player").setCollapse(false);
        group.setTips("es.scene.player.tips");
        var row = new Configurator("es.scene.spawn");
        row.setTips("es.scene.spawn.tips");
        Selector<SpawnChoice> spawn = new Selector<SpawnChoice>()
                .setCandidates(spawnChoices())
                .setOnValueChanged(picked -> {
                    if (picked != null) {
                        session.setSpawn(picked.id());
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(candidate == null ? Component.literal("---") : candidate.name()));
        spawn.setId(ID + "_spawn");
        spawn.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
        spawn.setValue(currentSpawn(spawn.getCandidates()), false);
        // anchors come, go and are renamed, and the spawn is also set from an anchor's Inspector: keep the list and
        // the choice current
        row.addEventListener(UIEvents.TICK, e -> {
            List<SpawnChoice> now = spawnChoices();
            if (!now.equals(spawn.getCandidates())) {
                spawn.setCandidates(now);
            }
            SpawnChoice current = currentSpawn(now);
            if (!current.equals(spawn.getValue())) {
                spawn.setValue(current, false);
            }
        });
        row.inlineContainer.addChild(spawn);

        var prefab = PrefabRefRow.row(
                "es.scene.player.prefab",
                () -> session.player().map(ResourceLocation::toString).orElse(""),
                id -> session.setPlayer(
                        id.isEmpty() ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(id))));
        prefab.setTips("es.scene.player.prefab.tips");
        prefab.setId(ID + "_player_prefab");
        prefab.searchComponent.setId(ID + "_player_prefab_field");
        Button none = button("es.scene.player.clear", "player_clear", () -> session.setPlayer(Optional.empty()));
        none.layout(l -> l.flexShrink(0));
        // on the row: an inactive element is not ticked, so the button would never turn itself back on
        prefab.addEventListener(
                UIEvents.TICK, e -> none.setActive(session.player().isPresent()));
        prefab.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        prefab.searchComponent.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
        prefab.inlineContainer.addChild(none);
        group.addConfigurators(row, prefab);
        return group;
    }

    private static final SpawnChoice NO_SPAWN =
            new SpawnChoice(Optional.empty(), Component.translatable("es.scene.spawn.none"));

    /**
     * None, then the anchors the editor's level has, by name (an unnamed one by where it stands), then the set spawn
     * when it is not among them: out of the level's reach, or removed.
     */
    private List<SpawnChoice> spawnChoices() {
        List<SpawnChoice> anchors = new ArrayList<>();
        var level = Minecraft.getInstance().level;
        if (level != null) {
            for (Entity entity : level.entitiesForRendering()) {
                if (entity instanceof SceneAnchor anchor && !anchor.isRemoved()) {
                    BlockPos at = anchor.blockPosition();
                    anchors.add(new SpawnChoice(
                            Optional.of(anchor.getUUID()),
                            anchor.hasCustomName()
                                    ? Component.translatable("es.scene.spawn.at", anchor.getCustomName())
                                    : Component.translatable(
                                            "es.scene.spawn.at_unnamed", at.getX(), at.getY(), at.getZ())));
                }
            }
        }
        // the level's order is not the same twice: by name, then id
        anchors.sort(Comparator.comparing((SpawnChoice choice) -> choice.name().getString())
                .thenComparing(choice -> choice.id().orElseThrow()));
        List<SpawnChoice> choices = new ArrayList<>();
        choices.add(NO_SPAWN);
        choices.addAll(anchors);
        session.spawn()
                .filter(id -> anchors.stream().noneMatch(choice -> choice.id().equals(Optional.of(id))))
                .ifPresent(id ->
                        choices.add(new SpawnChoice(Optional.of(id), Component.translatable("es.scene.spawn.away"))));
        return choices;
    }

    private SpawnChoice currentSpawn(List<SpawnChoice> choices) {
        Optional<UUID> set = session.spawn();
        return choices.stream()
                .filter(choice -> choice.id().equals(set))
                .findFirst()
                .orElse(NO_SPAWN);
    }

    /** What an export is called at first: the scene's name, or one for a scene never saved. */
    private String exportName() {
        var file = session.editor.getCurrentProjectFile();
        String name = file == null ? "scene" : file.getName();
        return name.endsWith(SceneFile.EXTENSION)
                ? name.substring(0, name.length() - SceneFile.EXTENSION.length())
                : name;
    }

    /** The clip on its way in: what it is, where its box starts, turned and mirrored how, with what; paste or not. */
    private ConfiguratorGroup pasteRows(ScenePaste paste) {
        var group = new ConfiguratorGroup("es.scene.paste").setCollapse(false);
        // wrapped: a structure of the game's is named by its whole path
        var what = new Configurator();
        var text = new Label();
        text.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true).adaptiveWidth(false));
        text.layout(l -> l.widthPercent(100));
        text.setText(Component.translatable(
                "es.scene.paste.what",
                paste.clip().name(),
                paste.clip().size().getX() + "×" + paste.clip().size().getY() + "×"
                        + paste.clip().size().getZ(),
                paste.clip().entityCount()));
        what.inlineContainer.addChild(text);
        what.setId(ID + "_paste_what");
        group.addConfigurators(what);
        String[] axes = {"x", "y", "z"};
        String[] keys = {"es.scene.paste.x", "es.scene.paste.y", "es.scene.paste.z"};
        for (int i = 0; i < 3; i++) {
            String axis = axes[i];
            group.addConfigurators(id(
                    new NumberConfigurator(
                                    keys[i],
                                    () -> switch (axis) {
                                        case "x" -> paste.anchor.getX();
                                        case "y" -> paste.anchor.getY();
                                        default -> paste.anchor.getZ();
                                    },
                                    value -> {
                                        int v = value.intValue();
                                        BlockPos at = paste.anchor;
                                        paste.anchor = switch (axis) {
                                            case "x" -> new BlockPos(v, at.getY(), at.getZ());
                                            case "y" -> new BlockPos(at.getX(), v, at.getZ());
                                            default -> new BlockPos(at.getX(), at.getY(), v);
                                        };
                                    },
                                    0,
                                    true)
                            .setRange(-WORLD_LIMIT, WORLD_LIMIT),
                    "paste_" + axis));
        }
        group.addConfigurators(
                id(
                        new SelectorConfigurator<>(
                                "es.scene.paste.rotation",
                                () -> paste.rotation,
                                value -> {
                                    if (value != null) {
                                        paste.turn(value);
                                    }
                                },
                                Rotation.NONE,
                                true,
                                List.of(
                                        Rotation.NONE,
                                        Rotation.CLOCKWISE_90,
                                        Rotation.CLOCKWISE_180,
                                        Rotation.COUNTERCLOCKWISE_90),
                                value -> "es.scene.paste.rotation." + value.getSerializedName()),
                        "paste_rotation"),
                id(
                        new SelectorConfigurator<>(
                                "es.scene.paste.mirror",
                                () -> paste.mirror,
                                value -> {
                                    if (value != null) {
                                        paste.mirror(value);
                                    }
                                },
                                Mirror.NONE,
                                true,
                                List.of(Mirror.values()),
                                value -> "es.scene.paste.mirror." + value.getSerializedName()),
                        "paste_mirror"),
                id(
                        new BooleanConfigurator(
                                "es.scene.paste.entities", () -> paste.entities, v -> paste.entities = v, true, true),
                        "paste_entities"),
                id(
                        tips(
                                new BooleanConfigurator(
                                        "es.scene.paste.air", () -> paste.air, v -> paste.air = v, true, true),
                                "es.scene.paste.air.tips"),
                        "paste_air"),
                buttons("paste_here_row", button("es.scene.paste.here", "paste_here", session::pasteHere)),
                buttons(
                        "paste",
                        button("es.scene.paste.confirm", "paste_confirm", session::confirmPaste),
                        button("es.scene.paste.cancel", "paste_cancel", session::cancelPaste)));
        return group;
    }

    private static <T extends Configurator> T tips(T row, String tips) {
        row.setTips(tips);
        return row;
    }

    /** A row of buttons, as wide as the view, each its share. */
    private Configurator buttons(String name, Button... buttons) {
        var row = new Configurator();
        row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        for (Button button : buttons) {
            button.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
            row.inlineContainer.addChild(button);
        }
        row.setId(ID + "_" + name);
        return row;
    }

    private Button button(String text, String name, Runnable click) {
        var button = new Button();
        button.setText(Component.translatable(text));
        button.setId(ID + "_" + name);
        button.setOnClick(e -> click.run());
        return button;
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

    /** The near corner moved, the far one kept; the two are swapped round if the near one passed it. */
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

    private static <T extends Configurator> T id(T row, String name) {
        row.setId(ID + "_" + name);
        return row;
    }
}
