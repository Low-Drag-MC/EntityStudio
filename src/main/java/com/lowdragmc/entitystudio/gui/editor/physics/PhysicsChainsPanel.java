package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveEditorPanel;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveFieldConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.HeldCurve;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourcePages;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorHost;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.lang.reflect.Field;
import java.util.List;

/**
 * <b>Chains</b> (doc 56 §17.14, beyond UE — PhysBones, Magica Cloth): a page beside Tools and Profiles listing the asset's
 * chains — each one's settings, a change made into its bodies and joints at once; the curves that shape them along it; where
 * it starts and what it leaves out — and the button that makes one from the selected bones.
 */
public class PhysicsChainsPanel extends UIElement {

    /**
     * The settings' rows, in the page's order, the group's after them; the second swing only on a chain whose limits are
     * ellipses
     */
    private static final String[] ROWS = {"shapeType", "thickness", "mass", "limitShape", "swing", "swing2", "twist",
            "stiffness", "stiffnessDamping", "linearDamping", "angularDamping", "collidesWithOthers"};
    private static final String[] CURVES = {"thicknessAlong", "massAlong", "swingAlong", "twistAlong", "stiffnessAlong"};
    private static final String SAVE_TITLE = "es.physics.chain.save_preset.title";

    private final PhysicsAssetEditorState state;
    private final PhysicsAssetCommands commands;
    private final Inspector inspector = new Inspector();
    private String builtSignature = "";

    public PhysicsChainsPanel(PhysicsAssetEditorState state, PhysicsAssetCommands commands) {
        this.state = state;
        this.commands = commands;
        addClass("es-physics-chains");
        layout(l -> l.widthPercent(100).heightPercent(100));
        inspector.layout(l -> l.widthPercent(100).heightPercent(100));
        addChild(inspector);
        addEventListener(UIEvents.TICK, e -> refresh());
    }

    public void refresh() {
        String signature = signature();
        if (signature.equals(builtSignature) || isChildFocused()) {
            return;
        }
        rebuild(signature);
    }

    /** After an undo: every value moved behind the rows' backs. */
    public void reload() {
        rebuild(signature());
    }

    /**
     * What the rows are built of: the chains, the rows each shows, which are open (those of the selection), and which
     * buttons can be pressed now.
     */
    private String signature() {
        StringBuilder out = new StringBuilder().append(state.writable).append('|').append(commands.canMakeChain())
                .append(commands.chainRoots().isEmpty()).append(commands.opposites() != null)
                .append(commands.selectedChains());
        for (PhysicsChain chain : state.asset().chains) {
            out.append('|').append(chain.id).append(chain.roots).append(chain.excluded).append(chain.limitShape)
                    .append(chain.preset);
        }
        return out.toString();
    }

    private void rebuild(String signature) {
        builtSignature = signature;
        inspector.inspect(IConfigurable.create(father -> {
            if (state.writable) {
                Button make = new Button();
                make.setText("es.physics.chain.new").setOnClick(e -> commands.newChain()).setId("es_physics_chain_new");
                boolean can = commands.canMakeChain();
                // greyed, it says why
                make.style(style -> style.tooltips(Component.translatable(can ? "es.physics.chain.new.tips"
                        : "es.physics.chain.new.why_not")));
                make.layout(l -> l.widthPercent(100));
                make.setActive(can);
                father.addConfigurator(new PanelConfigurator(make));
            }
            List<PhysicsChain> chains = state.asset().chains;
            if (chains.isEmpty()) {
                father.addConfigurator(PhysicsDetailsPanel.note(() -> Component.translatable("es.physics.chain.none_yet"),
                        PhysicsDetailsPanel.TEXT_DIM));
            }
            // one chain open; of several, those of the selection
            var selected = commands.selectedChains();
            for (int i = 0; i < chains.size(); i++) {
                String id = chains.get(i).id;
                father.addConfigurator(chainGroup(id, i, chains.size() > 1 && !selected.contains(id)));
            }
        }));
    }

    /** The chain as it is now — looked up by id, every read: an undo puts a new asset in. */
    private PhysicsChain chain(String id) {
        PhysicsChain chain = state.asset().chain(id);
        return chain != null ? chain : new PhysicsChain();
    }

    private int bodies(String id) {
        String source = Provenance.chain(id);
        int count = 0;
        for (PhysicsBody body : state.asset().bodies) {
            if (source.equals(body.provenance.source)) {
                count++;
            }
        }
        return count;
    }

    private ConfiguratorGroup chainGroup(String id, int index, boolean folded) {
        String suffix = Integer.toString(index);
        return PhysicsDetailsPanel.group(() -> PhysicsText.counted("es.physics.chain.title", bodies(id), chain(id).name),
                "es.physics.chain.title", folded, g -> {
                    g.addConfigurator(nameRow(id, index));
                    Button mirror = state.writable ? button("es.physics.chain.mirror", "es_physics_chain_mirror_" + index,
                            () -> commands.mirrorChain(id)) : null;
                    if (mirror != null) {
                        mirror.setActive(commands.opposites() != null);
                    }
                    g.addConfigurator(buttons(
                            button("es.physics.chain.select", "es_physics_chain_select_" + index, () -> commands.selectChain(id)),
                            mirror,
                            state.writable ? button("es.physics.chain.delete", "es_physics_chain_delete_" + index,
                                    () -> commands.deleteChain(id)) : null));
                    g.addConfigurator(PhysicsDetailsPanel.note(() -> Component.translatable("es.physics.chain.starts_at",
                            String.join(", ", chain(id).roots)), PhysicsDetailsPanel.TEXT_DIM));
                    if (!chain(id).excluded.isEmpty()) {
                        g.addConfigurator(PhysicsDetailsPanel.note(() -> Component.translatable("es.physics.chain.leaves_out",
                                String.join(", ", chain(id).excluded)), PhysicsDetailsPanel.TEXT_DIM));
                    }
                    // one line; what a built-in preset is for on hover
                    Configurator preset = PhysicsDetailsPanel.note(() -> presetNote(chain(id)), PhysicsDetailsPanel.TEXT_DIM);
                    ChainPresets.Preset loaded = builtin(chain(id).preset);
                    if (loaded != null) {
                        preset.setTips(loaded.whyKey());
                    }
                    g.addConfigurator(preset);
                    if (state.writable) {
                        Button[] load = new Button[1];
                        load[0] = button("es.physics.chain.load_preset", "es_physics_chain_load_" + index,
                                () -> openPresets(load[0], id));
                        g.addConfigurator(buttons(load[0], button("es.physics.chain.save_preset", "es_physics_chain_save_" + index,
                                () -> savePreset(id))));
                        boolean bonesPicked = !commands.chainRoots().isEmpty();
                        Button start = button("es.physics.chain.start_here", "es_physics_chain_roots_" + index,
                                () -> commands.setChainRoots(id));
                        Button leave = button("es.physics.chain.leave_out", "es_physics_chain_exclude_" + index,
                                () -> commands.leaveOutOfChain(id));
                        Button back = button("es.physics.chain.take_back", "es_physics_chain_include_" + index,
                                () -> commands.takeAllBackIntoChain(id));
                        start.setActive(bonesPicked);
                        leave.setActive(bonesPicked);
                        back.setActive(!chain(id).excluded.isEmpty());
                        g.addConfigurator(buttons(start, leave, back));
                    }
                    for (String row : ROWS) {
                        if (row.equals("swing2") && chain(id).limitShape != PhysicsChain.LimitShape.ELLIPSE) {
                            continue;
                        }
                        g.addConfigurator(FieldRows.row(PhysicsChain.class, row, () -> List.of(chain(id)),
                                commands.chainEdits(id), suffix));
                    }
                    g.addConfigurator(groupRow(id, index));
                    g.addConfigurator(PhysicsDetailsPanel.group(null, "es.physics.chain.along", true, along -> {
                        for (String curve : CURVES) {
                            along.addConfigurator(curveRow(id, curve, index));
                        }
                    }));
                });
    }

    // ------------------------------------------------------------------ presets (the curve library's way, doc 53)

    /**
     * Which preset the settings were loaded from, and for a built-in one whether they were changed since — what its hover
     * says of its numbers holds no longer.
     */
    private static Component presetNote(PhysicsChain chain) {
        if (chain.preset.isEmpty()) {
            return Component.translatable("es.physics.chain.no_preset");
        }
        ChainPresets.Preset builtin = builtin(chain.preset);
        if (builtin == null) {
            return Component.translatable("es.physics.chain.from_preset", chain.preset);
        }
        return Component.translatable(chain.settingsEqual(builtin.settings().get()) ? "es.physics.chain.from_builtin"
                : "es.physics.chain.from_builtin_changed", Component.translatable(builtin.nameKey()));
    }

    /** The library's presets under the button: the built-in ones, then the saved ones; one picked is copied in. */
    private void openPresets(UIElement anchor, String id) {
        List<ResourceInstance.ResourceEntry<PhysicsChain>> entries = AssetLookup.listResourceEntries(ChainPresetResource.INSTANCE);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (ResourceInstance.ResourceEntry<PhysicsChain> entry : entries) {
            if (entry.path() instanceof BuiltinPath) {
                ChainPresets.Preset builtin = builtin(entry.getResourceName());
                PhysicsChain settings = entry.getResource();
                if (settings != null) {
                    menu.leaf(builtin != null ? Component.translatable(builtin.nameKey())
                            : Component.literal(entry.getResourceName()), () -> load(id, entry.getResourceName(), settings));
                }
            }
        }
        menu.crossLine();
        boolean any = false;
        for (ResourceInstance.ResourceEntry<PhysicsChain> entry : entries) {
            PhysicsChain settings = entry.getResource();
            if (!(entry.path() instanceof BuiltinPath) && settings != null) {
                menu.leaf(Component.literal(entry.getResourceName()), () -> load(id, entry.getResourceName(), settings));
                any = true;
            }
        }
        if (!any) {
            menu.disabledLeaf(Component.translatable("es.physics.chain.no_saved_presets"));
        }
        CurveEditorPanel.openMenuUnder(anchor, menu, "es_physics_chain_preset_menu");
    }

    @Nullable
    private static ChainPresets.Preset builtin(String name) {
        for (ChainPresets.Preset preset : ChainPresets.ALL) {
            if (preset.name().equals(name)) {
                return preset;
            }
        }
        return null;
    }

    /** A preset's settings copied into the chain — made into its bodies at once — as one undo step. */
    private void load(String id, String name, PhysicsChain settings) {
        commands.chainEdits(id).edit(Component.translatable("es.physics.edit.load_preset"), new Object(), () -> {
            PhysicsChain chain = chain(id);
            chain.setSettings(settings);
            chain.preset = name;
        });
    }

    /**
     * The chain's settings saved into the library as a new preset, as the curve library saves a curve: where asked (the
     * library's folder and the chain's name to begin with), a name already taken refused, a folder no page lists listed first
     * or nothing written. The chain keeps its own settings.
     */
    private void savePreset(String id) {
        Editor editor = editor();
        if (editor == null) {
            return;
        }
        String suffix = ChainPresetResource.INSTANCE.getFileExtension();
        FileResourceProvider<PhysicsChain> library = ResourceFolders.library(ChainPresetResource.INSTANCE);
        File first = new File(library != null ? library.resourceLocation : ResourceFolders.root(), chain(id).name.replace(' ', '_'));
        Dialog.showFileDialog(SAVE_TITLE, LDLib2.getAssetsDir(), false, first, Dialog.suffixFilter(suffix), picked -> {
            if (picked == null || picked.isDirectory()) {
                return;
            }
            File file = picked.getName().endsWith(suffix) ? picked : new File(picked.getParentFile(), picked.getName() + suffix);
            if (file.exists()) {
                Dialog.showNotification(SAVE_TITLE, "es.curve.save.taken", null).show(editor);
                return;
            }
            var listed = ResourceFolders.find(ChainPresetResource.INSTANCE, file.getParentFile());
            if (listed != null) {
                writePreset(editor, listed, file, id);
                return;
            }
            Dialog.showCheckBox(SAVE_TITLE, "es.physics.chain.save_preset.list_folder", list -> {
                if (list) {
                    writePreset(editor, ResourceFolders.at(ChainPresetResource.INSTANCE, file.getParentFile()), file, id);
                }
            }).show(editor);
        }).show(editor);
    }

    private void writePreset(Editor editor, FileResourceProvider<PhysicsChain> provider, File file, String id) {
        if (!provider.addResource(new FilePath(file), new PhysicsChain().setSettings(chain(id)))) {
            Dialog.showNotification(SAVE_TITLE, "es.physics.chain.save_preset.write_error", null).show(editor);
            return;
        }
        ResourcePages.refresh(editor, ChainPresetResource.INSTANCE, provider);
        AssetLookup.invalidate();
    }

    @Nullable
    private Editor editor() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof EditorHost host) {
                return host.getHostedEditor();
            }
        }
        return null;
    }

    /** The chain's name, once typed. */
    private Configurator nameRow(String id, int index) {
        Component name = Component.translatable("es.physics.edit.set", Component.translatable("es.physics.chain.name"));
        Configurator row = CommitTextRow.row("es.physics.chain.name", () -> chain(id).name, wanted -> {
            if (wanted.isEmpty() || wanted.equals(chain(id).name)) {
                return;
            }
            commands.chainEdits(id).edit(name, new Object(), () -> chain(id).name = wanted);
        });
        row.setTips("es.physics.chain.name.tips");
        row.setId("es_physics_chain_name_" + index);
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** Its collision group, once typed: committed a letter at a time, every prefix typed would be made a group. */
    private Configurator groupRow(String id, int index) {
        Component name = Component.translatable("es.physics.edit.set", Component.translatable("es.physics.chain.group"));
        TextField field = CommitTextRow.field(() -> chain(id).group, wanted -> {
            if (wanted.isBlank() || wanted.equals(chain(id).group)) {
                return;
            }
            commands.chainEdits(id).edit(name, new Object(), () -> chain(id).group = wanted);
        });
        field.setId("es_physics_chain_group_" + index);
        Configurator row = new Configurator("es.physics.chain.group");
        row.addInlineChild(field);
        row.setTips("es.physics.chain.group.tips");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /**
     * A setting's curve along the chain, the one every curve has (doc 53): edited in place on a working copy, each gesture
     * kept into the chain — and made into its bodies — as one undo step.
     */
    private Configurator curveRow(String id, String fieldName, int index) {
        Field field = FieldRows.field(PhysicsChain.class, fieldName);
        Configurable configurable = field.getAnnotation(Configurable.class);
        Component name = Component.translatable("es.physics.edit.set", Component.translatable(configurable.name()));
        // one a row: a working copy kept past a rebuild would write its steps under a row no longer shown, all one step
        CurveFieldConfigurator[] row = new CurveFieldConfigurator[1];
        HeldCurve held = HeldCurve.ofCopy(() -> read(field, chain(id)), curve -> commands.chainEdits(id).edit(name,
                row[0].editStep(), () -> write(field, chain(id), curve)));
        row[0] = new CurveFieldConfigurator(configurable.name(), held::get, held::set);
        row[0].setTips(configurable.tips());
        row[0].setId("es_physics_chain_" + fieldName + "_" + index);
        return row[0];
    }

    private static RichCurve read(Field field, PhysicsChain chain) {
        try {
            return (RichCurve) field.get(chain);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }

    private static void write(Field field, PhysicsChain chain, RichCurve curve) {
        try {
            field.set(chain, curve);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }

    private static Button button(String textKey, String id, Runnable onClick) {
        Button button = new Button();
        button.setText(textKey).setOnClick(e -> onClick.run()).setId(id);
        button.style(style -> style.tooltips(Component.translatable(textKey + ".tips")));
        button.layout(l -> l.flex(1));
        return button;
    }

    /** A row of buttons sharing its width; a missing one left out. */
    private static Configurator buttons(Button... buttons) {
        UIElement row = new UIElement();
        row.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.ROW).gapAll(2));
        for (Button button : buttons) {
            if (button != null) {
                row.addChild(button);
            }
        }
        return new PanelConfigurator(row);
    }
}
