package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourcePages;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorHost;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Chains (doc 56 §17.14, beyond UE — PhysBones, Magica Cloth): a page beside Tools and Profiles listing the asset's
 * chains — each one's settings, a change made into its bodies and joints at once; the curves that shape them along it; the
 * bones it starts at and those it leaves out, as lists — and the button that asks for a new one ({@link NewChainDialog}).
 */
public class PhysicsChainsPanel extends UIElement {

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
        StringBuilder out = new StringBuilder()
                .append(state.writable)
                .append('|')
                .append(commands.canMakeChain())
                .append(commands.chainRoots().isEmpty())
                .append(commands.opposites() != null)
                .append(commands.selectedChains());
        for (PhysicsChain chain : state.asset().chains) {
            out.append('|')
                    .append(chain.id)
                    .append(chain.roots)
                    .append(chain.excluded)
                    .append(chain.limitShape)
                    .append(chain.preset);
        }
        return out.toString();
    }

    private void rebuild(String signature) {
        builtSignature = signature;
        inspector.inspect(IConfigurable.create(father -> {
            if (state.writable) {
                Button make = new Button();
                make.setText("es.physics.chain.new")
                        .setOnClick(e -> NewChainDialog.show(this, commands))
                        .setId("es_physics_chain_new");
                boolean can = commands.canMakeChain();
                // greyed, it says why
                make.style(style -> style.tooltips(
                        Component.translatable(can ? "es.physics.chain.new.tips" : "es.physics.chain.new.no_model")));
                make.layout(l -> l.widthPercent(100));
                make.setActive(can);
                father.addConfigurator(new PanelConfigurator(make));
            }
            List<PhysicsChain> chains = state.asset().chains;
            if (chains.isEmpty()) {
                father.addConfigurator(PhysicsDetailsPanel.note(
                        () -> Component.translatable("es.physics.chain.none_yet"), PhysicsDetailsPanel.TEXT_DIM));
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
        return PhysicsDetailsPanel.group(
                () -> PhysicsText.counted("es.physics.chain.title", bodies(id), chain(id).name),
                "es.physics.chain.title",
                folded,
                g -> {
                    g.addConfigurator(nameRow(id, index));
                    Button mirror = state.writable
                            ? button(
                                    "es.physics.chain.mirror",
                                    "es_physics_chain_mirror_" + index,
                                    () -> commands.mirrorChain(id))
                            : null;
                    if (mirror != null) {
                        mirror.setActive(commands.opposites() != null);
                    }
                    g.addConfigurator(buttons(
                            button(
                                    "es.physics.chain.select",
                                    "es_physics_chain_select_" + index,
                                    () -> commands.selectChain(id)),
                            mirror,
                            state.writable
                                    ? button(
                                            "es.physics.chain.delete",
                                            "es_physics_chain_delete_" + index,
                                            () -> commands.deleteChain(id))
                                    : null));
                    // without a model nothing can be fitted: the lists would stop matching the bodies
                    boolean bonesEditable = commands.canMakeChain();
                    g.addConfigurator(BoneListRows.group(
                            "es.physics.chain.starts",
                            "es.physics.chain.starts.empty",
                            () -> chain(id).roots,
                            roots -> commands.setChainBones(id, roots, chain(id).excluded),
                            commands::rig,
                            commands::chainRoots,
                            bonesEditable,
                            "es_physics_chain_roots_" + index));
                    g.addConfigurator(BoneListRows.group(
                            "es.physics.chain.excluded",
                            "es.physics.chain.excluded.empty",
                            () -> chain(id).excluded,
                            excluded -> commands.setChainBones(id, chain(id).roots, excluded),
                            commands::rig,
                            commands::chainRoots,
                            bonesEditable,
                            "es_physics_chain_excluded_" + index));
                    // one line; what a built-in preset is for on hover
                    Configurator preset =
                            PhysicsDetailsPanel.note(() -> presetNote(chain(id)), PhysicsDetailsPanel.TEXT_DIM);
                    ChainPresets.Preset loaded = builtin(chain(id).preset);
                    if (loaded != null) {
                        preset.setTips(loaded.whyKey());
                    }
                    g.addConfigurator(preset);
                    if (state.writable) {
                        Button[] load = new Button[1];
                        load[0] = button(
                                "es.physics.chain.load_preset",
                                "es_physics_chain_load_" + index,
                                () -> openPresets(load[0], id));
                        g.addConfigurator(buttons(
                                load[0],
                                button(
                                        "es.physics.chain.save_preset",
                                        "es_physics_chain_save_" + index,
                                        () -> savePreset(id))));
                    }
                    ChainSettingsRows.settings(g, () -> chain(id), commands.chainEdits(id), suffix);
                    g.addConfigurator(groupRow(id, index));
                    g.addConfigurator(ChainSettingsRows.curves(() -> chain(id), commands.chainEdits(id), suffix));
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
        return Component.translatable(
                chain.settingsEqual(builtin.settings().get())
                        ? "es.physics.chain.from_builtin"
                        : "es.physics.chain.from_builtin_changed",
                Component.translatable(builtin.nameKey()));
    }

    /**
     * The library's presets in its picker, the one the chain was loaded from shown first; the one picked is copied in when
     * confirmed — a pick alone loads nothing, as the load is one step to undo, not one a click.
     */
    private void openPresets(UIElement anchor, String id) {
        ModularUI ui = anchor.getModularUI();
        if (ui == null) {
            return;
        }
        ResourceInstance<ChainPreset> library = ChainPresetResource.INSTANCE.getResourceInstance();
        IResourcePath loadedFrom = null;
        for (var entry : AssetLookup.listResourceEntries(ChainPresetResource.INSTANCE)) {
            if (entry.getResourceName().equals(chain(id).preset)) {
                loadedFrom = entry.path();
                break;
            }
        }
        ChainPreset[] picked = {null};
        Dialog dialog = library.createSelectorDialog(
                anchor.getPositionX(),
                anchor.getPositionY() + anchor.getSizeHeight(),
                preset -> picked[0] = preset,
                () -> picked[0] = null,
                loadedFrom);
        dialog.setId("es_physics_chain_preset_picker");
        // its own Confirm only closes it: the picked one is loaded here
        for (UIElement button : dialog.buttonContainer.getChildren()) {
            if (button instanceof Button confirm && button.hasClass("__confirm-button__")) {
                confirm.setOnClick(e -> {
                    var entry = picked[0] == null ? null : library.findResourceEntry(picked[0]);
                    if (entry != null) {
                        load(id, entry.getResourceName(), picked[0].settings);
                    }
                    dialog.close();
                });
            }
        }
        dialog.show(ui);
    }

    @Nullable
    private static ChainPresets.Preset builtin(String name) {
        return ChainPresets.byName(name);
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
        FileResourceProvider<ChainPreset> library = ResourceFolders.library(ChainPresetResource.INSTANCE);
        File first = new File(
                library != null ? library.resourceLocation : ResourceFolders.root(),
                chain(id).name.replace(' ', '_'));
        Dialog.showFileDialog(SAVE_TITLE, LDLib2.getAssetsDir(), false, first, Dialog.suffixFilter(suffix), picked -> {
                    if (picked == null || picked.isDirectory()) {
                        return;
                    }
                    File file = picked.getName().endsWith(suffix)
                            ? picked
                            : new File(picked.getParentFile(), picked.getName() + suffix);
                    if (AssetFiles.exists(file)) {
                        Dialog.showNotification(SAVE_TITLE, "es.curve.save.taken", null)
                                .show(editor);
                        return;
                    }
                    var listed = ResourceFolders.find(ChainPresetResource.INSTANCE, file.getParentFile());
                    if (listed != null) {
                        writePreset(editor, listed, file, id);
                        return;
                    }
                    Dialog.showCheckBox(SAVE_TITLE, "es.physics.chain.save_preset.list_folder", list -> {
                                if (list) {
                                    writePreset(
                                            editor,
                                            ResourceFolders.at(ChainPresetResource.INSTANCE, file.getParentFile()),
                                            file,
                                            id);
                                }
                            })
                            .show(editor);
                })
                .show(editor);
    }

    private void writePreset(Editor editor, FileResourceProvider<ChainPreset> provider, File file, String id) {
        if (!provider.addResource(new FilePath(file), new ChainPreset(chain(id)))) {
            Dialog.showNotification(SAVE_TITLE, "es.physics.chain.save_preset.write_error", null)
                    .show(editor);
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
        Component name =
                Component.translatable("es.physics.edit.set", Component.translatable("es.physics.chain.group"));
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
