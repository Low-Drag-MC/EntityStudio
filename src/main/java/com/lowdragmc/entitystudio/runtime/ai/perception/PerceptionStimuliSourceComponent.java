package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Makes its body something perception perceives</b> — Unreal's {@code UAIPerceptionStimuliSourceComponent}
 * ({@code AIPerceptionStimuliSourceComponent.h:14-53}): a source of the senses it lists. Every living body is a source
 * of sight already, as Unreal's pawns are; this is for a body that is not one — a placed prefab, a dropped lure — and
 * for senses that look for their sources.
 *
 * <p>Off by default, as Unreal's: {@link #autoRegisterAsSource} registers it when it starts; otherwise a script does.
 * Switched off, its body is a source of none of them any more.
 */
@ScriptClass(category = "es_ai/es_perception")
public class PerceptionStimuliSourceComponent extends ESComponent {

    public static final String TYPE = "perception_stimuli_source";

    /** Whether it registers its body for its senses when it starts — Unreal's {@code bAutoRegisterAsSource}, off. */
    @Configurable(name = "es.perception_source.auto_register", tips = "es.perception_source.auto_register.tips")
    private boolean autoRegisterAsSource;

    /** The senses its body is a source of — Unreal's {@code RegisterAsSourceForSenses}. */
    @Configurable(name = "es.perception_source.senses", tips = "es.perception_source.senses.tips")
    private final List<SenseName> registerAsSourceForSenses = new ArrayList<>();

    private transient boolean registered;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        if (autoRegisterAsSource) {
            registerWithPerceptionSystem();
        }
    }

    @Override
    public void onDisable() {
        unregisterFromPerceptionSystem();
    }

    public boolean autoRegisterAsSource() {
        return autoRegisterAsSource;
    }

    public void setAutoRegisterAsSource(boolean autoRegisterAsSource) {
        this.autoRegisterAsSource = autoRegisterAsSource;
    }

    public List<SenseName> senses() {
        return registerAsSourceForSenses;
    }

    /** <b>Registers its body for its senses</b> — Unreal's {@code RegisterWithPerceptionSystem}; once. */
    @ScriptCallable(name = "registerWithPerceptionSystem", side = ScriptSide.AUTHORITY_ONLY)
    public void registerWithPerceptionSystem() {
        PerceptionSystem system = system();
        Entity body = hostEntity();
        if (registered || system == null || body == null) {
            return;
        }
        for (SenseName sense : registerAsSourceForSenses) {
            if (!sense.isBlank()) {
                system.registerSource(body, sense.id());
            }
        }
        registered = true;
    }

    /**
     * <b>Makes its body a source of {@code sense}</b>, registered or not, and adds it to its senses — Unreal's
     * {@code RegisterForSense} ({@code AIPerceptionStimuliSourceComponent.cpp:75-103}): not yet registered, it is then a
     * source of this sense alone, and registered from now on.
     *
     * @param sense the sense its body is to be perceived by
     */
    @ScriptCallable(name = "registerForSense", side = ScriptSide.AUTHORITY_ONLY)
    public void registerForSense(@ScriptPin(kind = "ai_sense") String sense) {
        PerceptionSystem system = system();
        Entity body = hostEntity();
        if (sense == null || sense.isBlank() || system == null || body == null) {
            return;
        }
        system.registerSource(body, sense);
        SenseName name = SenseName.of(sense);
        if (!registerAsSourceForSenses.contains(name)) {
            registerAsSourceForSenses.add(name);
        }
        registered = true;
    }

    /** <b>Its body a source of none of its senses</b> — Unreal's {@code UnregisterFromPerceptionSystem}. */
    @ScriptCallable(name = "unregisterFromPerceptionSystem", side = ScriptSide.AUTHORITY_ONLY)
    public void unregisterFromPerceptionSystem() {
        PerceptionSystem system = system();
        Entity body = hostEntity();
        if (registered && system != null && body != null) {
            for (SenseName sense : registerAsSourceForSenses) {
                if (!sense.isBlank()) {
                    system.unregisterSource(body, sense.id());
                }
            }
        }
        registered = false;
    }

    /**
     * <b>Takes {@code sense} out of its senses</b>, its body a source of it no more — Unreal's
     * {@code UnregisterFromSense}: registered only while some sense is left.
     *
     * @param sense the sense its body is no longer to be perceived by
     */
    @ScriptCallable(name = "unregisterFromSense", side = ScriptSide.AUTHORITY_ONLY)
    public void unregisterFromSense(@ScriptPin(kind = "ai_sense") String sense) {
        PerceptionSystem system = system();
        Entity body = hostEntity();
        if (sense == null || sense.isBlank() || system == null || body == null) {
            return;
        }
        system.unregisterSource(body, sense);
        registerAsSourceForSenses.remove(SenseName.of(sense));
        registered = !registerAsSourceForSenses.isEmpty();
    }

    @Nullable
    private PerceptionSystem system() {
        Entity body = hostEntity();
        return body != null && body.level() instanceof ServerLevel server ? PerceptionSystem.of(server) : null;
    }
}
