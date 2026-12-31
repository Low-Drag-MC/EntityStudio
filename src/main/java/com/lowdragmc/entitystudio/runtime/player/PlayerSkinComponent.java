package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.jetbrains.annotations.Nullable;

/**
 * Shows the parts of a player model the wearer's skin settings ask for, as vanilla's player renderer does: the arms
 * that fit the skin (wide or slim), the second-layer parts switched on in Skin Customisation, and the skin itself only
 * while the wearer is not invisible to whoever is looking (armour and held items stay, as vanilla's do).
 *
 * <p>An object in several lists is shown only when all their conditions hold (a slim left sleeve needs slim arms and
 * the left sleeve); objects in none are left alone. On a host that is not a player every part is on, and the arms are
 * the wide ones unless those are drawn in the skin of whoever is looking and that skin is a slim one.
 *
 * <p>Drawing only ({@link ESObject#setVisible}): the tree's behaviour does not change, and the server never looks.
 */
public class PlayerSkinComponent extends ESComponent {

    public static final String TYPE = "player_skin";

    /** Which skin model the editor's preview shows when there is no real player entity; ignored in the world. */
    public enum PreviewSkin {
        FOLLOW_PLAYER,
        WIDE,
        SLIM
    }

    /** Whether the editor's preview shows the skin's second-layer parts; ignored in the world. */
    public enum PreviewOuterLayer {
        FOLLOW_PLAYER,
        SHOW,
        HIDE
    }

    /** What only the client knows about a player: the skin's arm width, and who is looking. */
    public interface Viewer {
        /** Whether the skin drawn on {@code wearer} has slim arms: its own, or for no player that of who is looking. */
        boolean slimArms(Entity wearer);

        /** Whether the wearer's own body is hidden from the person looking (invisible, and not a teammate's). */
        boolean bodyHidden(Entity wearer);

        /** The local player standing in for a preview with no host entity, or null headless / outside a level. */
        @Nullable
        default Entity previewWearer() {
            return null;
        }

        /** Whether the preview wearer's skin has slim arms (for {@link PreviewSkin#FOLLOW_PLAYER}). */
        default boolean previewSlimArms() {
            Entity local = previewWearer();
            return local != null && slimArms(local);
        }

        /** Whether the preview wearer has {@code part} enabled in Skin Customisation. */
        default boolean previewPartShown(PlayerModelPart part) {
            Entity local = previewWearer();
            return !(local instanceof Player player) || player.isModelPartShown(part);
        }
    }

    private static final Viewer HEADLESS = new Viewer() {
        @Override
        public boolean slimArms(Entity wearer) {
            return false;
        }

        @Override
        public boolean bodyHidden(Entity wearer) {
            return wearer.isInvisible();
        }
    };

    private static volatile Viewer viewer = HEADLESS;

    /** Installed by the client. */
    public static void setViewer(Viewer installed) {
        viewer = installed;
    }

    @Configurable(name = "es.player_skin.skin", tips = "es.player_skin.skin.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> skin = new ArrayList<>();

    @Configurable(name = "es.player_skin.wide_arms", tips = "es.player_skin.wide_arms.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> wideArms = new ArrayList<>();

    @Configurable(name = "es.player_skin.slim_arms", tips = "es.player_skin.slim_arms.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> slimArms = new ArrayList<>();

    @Configurable(name = "es.player_skin.hat", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> hat = new ArrayList<>();

    @Configurable(name = "es.player_skin.jacket", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> jacket = new ArrayList<>();

    @Configurable(name = "es.player_skin.left_sleeve", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> leftSleeve = new ArrayList<>();

    @Configurable(name = "es.player_skin.right_sleeve", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> rightSleeve = new ArrayList<>();

    @Configurable(name = "es.player_skin.left_pants", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> leftPants = new ArrayList<>();

    @Configurable(name = "es.player_skin.right_pants", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> rightPants = new ArrayList<>();

    @Configurable(name = "es.player_skin.preview_skin", tips = "es.player_skin.preview_skin.tips")
    private PreviewSkin previewSkin = PreviewSkin.FOLLOW_PLAYER;

    @Configurable(name = "es.player_skin.preview_outer_layer", tips = "es.player_skin.preview_outer_layer.tips")
    private PreviewOuterLayer previewOuterLayer = PreviewOuterLayer.FOLLOW_PLAYER;

    /** Bit i of an object's mask = it is in list i, in {@link #lists()} order. */
    @Nullable
    private Map<ESObject, Integer> needs;

    /** Moves when the lists were filled by {@link #autoDetect}, so the Inspector shows what they hold now. */
    private int detailsEpoch;

    private int lastShown = -1;

    @Override
    public String type() {
        return TYPE;
    }

    public List<ESObjectRef> skin() {
        return skin;
    }

    public List<ESObjectRef> wideArms() {
        return wideArms;
    }

    public List<ESObjectRef> slimArms() {
        return slimArms;
    }

    public PreviewSkin previewSkin() {
        return previewSkin == null ? PreviewSkin.FOLLOW_PLAYER : previewSkin;
    }

    public void setPreviewSkin(@Nullable PreviewSkin previewSkin) {
        this.previewSkin = previewSkin == null ? PreviewSkin.FOLLOW_PLAYER : previewSkin;
        lastShown = -1;
    }

    public PreviewOuterLayer previewOuterLayer() {
        return previewOuterLayer == null ? PreviewOuterLayer.FOLLOW_PLAYER : previewOuterLayer;
    }

    public void setPreviewOuterLayer(@Nullable PreviewOuterLayer previewOuterLayer) {
        this.previewOuterLayer = previewOuterLayer == null ? PreviewOuterLayer.FOLLOW_PLAYER : previewOuterLayer;
        lastShown = -1;
    }

    public List<ESObjectRef> part(PlayerModelPart part) {
        return switch (part) {
            case HAT -> hat;
            case JACKET -> jacket;
            case LEFT_SLEEVE -> leftSleeve;
            case RIGHT_SLEEVE -> rightSleeve;
            case LEFT_PANTS_LEG -> leftPants;
            case RIGHT_PANTS_LEG -> rightPants;
            case CAPE -> List.of();
        };
    }

    private List<List<ESObjectRef>> lists() {
        return List.of(skin, wideArms, slimArms, hat, jacket, leftSleeve, rightSleeve, leftPants, rightPants);
    }

    @Override
    public void onEnable() {
        needs = null;
        lastShown = -1;
    }

    /**
     * Fills every list from the meshes of this component's prefab, by the built-in player's bone names
     * ({@link PlayerSkinDetection}), replacing what they held. Returns how many objects it found; finding none, it
     * leaves the lists as they were.
     */
    public int autoDetect() {
        ESObject owner = owner();
        if (owner == null) {
            return 0;
        }
        ESObject root = owner.root();
        PlayerSkinDetection.Lists found = PlayerSkinDetection.lists(PlayerSkinDetection.scan(root));
        if (found.skin().isEmpty()) {
            return 0;
        }
        fill(skin, found.skin());
        fill(wideArms, found.wideArms());
        fill(slimArms, found.slimArms());
        for (PlayerModelPart part : PlayerModelPart.values()) {
            if (part != PlayerModelPart.CAPE) {
                fill(part(part), found.parts().get(part));
            }
        }
        needs = null;
        lastShown = -1;
        detailsEpoch++;
        return found.skin().size();
    }

    private static void fill(List<ESObjectRef> list, List<ESObject> objects) {
        list.clear();
        for (ESObject object : objects) {
            list.add(new ESObjectRef(object));
        }
    }

    @Override
    public int detailsEpoch() {
        return detailsEpoch;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorParser.createConfigurators(father, this);
        Configurator detect = new Configurator("es.player_skin.detect");
        detect.setTips(Component.translatable("es.player_skin.detect.tips"));
        Button button = new Button();
        button.setText("es.player_skin.detect.button").setOnClick(event -> {
            int[] found = {-1};
            // through the row's writer: in a simulation's Inspector this is the server's copy, changed on its thread
            detect.write(() -> found[0] = autoDetect());
            if (found[0] == 0) {
                Dialog.showNotification("es.player_skin.detect", "es.player_skin.detect.none", null)
                        .show(button.getModularUI());
            } else if (found[0] > 0) {
                // an edit like any row's: the Inspector records the lists before and after for undo
                detect.notifyChanges();
            }
        });
        // addressable, so a UI test presses the actual button
        button.setId("es_player_skin_detect");
        detect.addInlineChild(button);
        father.addConfigurator(detect);
    }

    @Override
    public void updateFrame(float deltaSeconds) {
        if (owner() == null) {
            return;
        }
        if (needs == null) {
            needs = resolve();
        }
        Entity wearer = hostEntity();
        int shown;
        if (wearer != null) {
            shown = conditions(wearer);
        } else if (isEditorTree()) {
            shown = previewConditions();
        } else {
            return;
        }
        if (shown == lastShown) {
            return;
        }
        lastShown = shown;
        needs.forEach((object, mask) -> object.setVisible((mask & ~shown) == 0));
    }

    /** Outer-layer parts controlled by Skin Customisation, in {@link #lists()} bit order (starting at bit 3). */
    private static final PlayerModelPart[] OUTER_PARTS = {
        PlayerModelPart.HAT,
        PlayerModelPart.JACKET,
        PlayerModelPart.LEFT_SLEEVE,
        PlayerModelPart.RIGHT_SLEEVE,
        PlayerModelPart.LEFT_PANTS_LEG,
        PlayerModelPart.RIGHT_PANTS_LEG
    };

    /** Which lists' conditions hold in an editor preview (no real host entity). */
    private int previewConditions() {
        boolean slim =
                switch (previewSkin()) {
                    case WIDE -> false;
                    case SLIM -> true;
                    case FOLLOW_PLAYER -> viewer.previewSlimArms();
                };
        int bits = 1; // never hide the body in an editor preview even if the local player is invisible
        bits |= slim ? 0 : 1 << 1;
        bits |= slim ? 1 << 2 : 0;
        PreviewOuterLayer outer = previewOuterLayer();
        for (int i = 0; i < OUTER_PARTS.length; i++) {
            boolean on =
                    switch (outer) {
                        case SHOW -> true;
                        case HIDE -> false;
                        case FOLLOW_PLAYER -> viewer.previewPartShown(OUTER_PARTS[i]);
                    };
            bits |= on ? 1 << (3 + i) : 0;
        }
        return bits;
    }

    /** Which lists' conditions hold now, as bits in {@link #lists()} order. */
    private int conditions(Entity wearer) {
        boolean slim = viewer.slimArms(wearer) && (wearer instanceof Player || armsFollowSkin());
        int bits = 0;
        bits |= viewer.bodyHidden(wearer) ? 0 : 1;
        bits |= slim ? 0 : 1 << 1;
        bits |= slim ? 1 << 2 : 0;
        for (int i = 0; i < OUTER_PARTS.length; i++) {
            boolean on = !(wearer instanceof Player player) || player.isModelPartShown(OUTER_PARTS[i]);
            bits |= on ? 1 << (3 + i) : 0;
        }
        return bits;
    }

    /**
     * Whether what is no player has arms of its own to change: wide ones drawn in the looker's skin, and slim ones to
     * show instead. Asked every frame, not kept: a script may dress the arms in another material at any time.
     */
    private boolean armsFollowSkin() {
        boolean wide = false;
        boolean slim = false;
        for (var entry : needs.entrySet()) {
            int lists = entry.getValue();
            wide |= (lists & 1 << 1) != 0 && PlayerSkinDetection.drawsSkin(entry.getKey());
            slim |= (lists & 1 << 2) != 0;
        }
        return wide && slim;
    }

    private Map<ESObject, Integer> resolve() {
        Map<ESObject, Integer> out = new IdentityHashMap<>();
        ESObject root = owner().root();
        List<List<ESObjectRef>> lists = lists();
        for (int i = 0; i < lists.size(); i++) {
            for (ESObjectRef ref : lists.get(i)) {
                ESObject object = ref.resolve(root);
                if (object != null) {
                    out.merge(object, 1 << i, (a, b) -> a | b);
                }
            }
        }
        return out;
    }
}
