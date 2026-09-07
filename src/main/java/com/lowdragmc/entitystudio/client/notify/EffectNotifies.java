package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.AnchoredEffectExecutor;
import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.EffectSource;
import com.lowdragmc.entitystudio.client.fx.FxInstance;
import com.lowdragmc.entitystudio.client.fx.LiveEffects;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What {@link PlayEffectNotify} and {@link TimedEffectNotify} share: the effect picker, and the
 * spawn — where the effect goes depends on where the notify fired.
 *
 * <ul>
 *   <li><b>a client's world</b>: the host entity's level, so the particles join the world's engine;</li>
 *   <li><b>an editor preview</b>: the {@link PreviewEffects} the preview installed in the
 *       environment — its dummy level, whose particle manager the scene draws;</li>
 *   <li><b>the integrated server</b>, in the same JVM: nothing. The registry is process-wide; the
 *       environment says which side is delivering.</li>
 * </ul>
 */
final class EffectNotifies {

    private EffectNotifies() {
    }

    /** The FX picker: a search over every {@code .fx} the client can see, as Photon's own sub-emitter setting draws it. */
    static void addEffectPicker(ConfiguratorGroup father, Supplier<String> current, Consumer<String> chosen) {
        List<String> candidates = new ArrayList<>();
        for (ResourceLocation fx : FXHelper.listAllFX()) {
            candidates.add(fx.toString());
        }
        var picker = new SearchComponentConfigurator<>("es.notify.effect", current,
                value -> chosen.accept(value == null ? "" : value), "", true,
                (word, handler) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (String candidate : candidates) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;   // the search runs off-thread and is cancelled when the query moves on
                        }
                        if (candidate.toLowerCase(Locale.ROOT).contains(search)) {
                            handler.accept(candidate);
                        }
                    }
                },
                value -> value,
                UIElementProvider.text(value -> Component.literal(value == null || value.isEmpty() ? "---" : value)));
        picker.setTips(Component.translatable("es.notify.effect.tips"));
        father.addConfigurator(picker);
    }

    /** {@code effect}'s last path segment — what fits on a bar. */
    static String labelOf(String effect) {
        ResourceLocation id = ResourceLocation.tryParse(effect);
        return id == null ? effect : ScriptPath.lastSegment(id.getPath());
    }

    /**
     * Plays {@code effect} for this delivery, or returns null when there is nowhere to play it: the
     * wrong side, an id no {@code .fx} answers to, a preview that installed no scene.
     *
     * <p>The instance is registered with the body's {@link LiveEffects} under the notify's
     * identity, so a script can find it again by the notify's name and a tree going away stops it.
     */
    @Nullable
    static FxInstance spawn(NotifyContext ctx, String effect, String bone, boolean attached,
                            Vector3f offset, Vector3f rotationDegrees, Vector3f scale) {
        NotifyEnvironment env = ctx.env();
        if (!ClientNotifies.deliversHere(env)) {
            return null;
        }
        ResourceLocation id = effect.isEmpty() ? null : ResourceLocation.tryParse(effect);
        FX fx = id == null ? null : FXHelper.getFX(id);
        if (fx == null) {
            return null;
        }
        Entity host = PlaySoundNotify.hostOf(ctx);
        Level level;
        if (env.editorPreview()) {
            PreviewEffects scene = env.service(PreviewEffects.class);
            if (scene == null) {
                return null;
            }
            level = scene.level();
        } else {
            if (host == null) {
                return null;
            }
            level = host.level();
        }
        ESObject body = ctx.host() instanceof ESObject object ? object : null;
        AnchoredEffectExecutor executor = new AnchoredEffectExecutor(fx, level,
                new BoneAnchor(ctx.bones(), bone, host, body), attached);
        executor.setOffset(new Vector3f(offset));
        executor.setRotation(new Quaternionf().rotationXYZ(
                (float) Math.toRadians(rotationDegrees.x), (float) Math.toRadians(rotationDegrees.y),
                (float) Math.toRadians(rotationDegrees.z)));
        executor.setScale(new Vector3f(scale));
        FxInstance instance = new FxInstance(executor, EffectSource.notify(ctx));
        executor.start();
        PrefabInstance tree = body == null ? null : body.tree();
        if (tree != null) {
            LiveEffects.of(tree).register(instance);
        }
        return instance;
    }

    /** {@code a/b/c} → {@code c}. */
    static final class ScriptPath {
        private ScriptPath() {
        }

        static String lastSegment(String path) {
            int slash = path.lastIndexOf('/');
            return slash < 0 ? path : path.substring(slash + 1);
        }
    }
}
