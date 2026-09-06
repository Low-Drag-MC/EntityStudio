package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A window whose behaviour is a script</b> — Unreal's Blueprint {@code UAnimNotifyState}
 * subclass; {@link ScriptNotify} with three moments. The script is entered from its
 * {@code Anim Notify State Begin / Tick / End} entries.
 */
public final class ScriptNotifyState extends ConfiguredStateNotify<Void> {

    public static final String ID = "es:script_state";
    public static final NotifyType<ScriptNotifyState> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, ScriptNotifyState::new).build());

    @Configurable(name = "es.notify.script", tips = "es.notify.script.tips")
    @ESAssetRef(ESAssetKinds.SCRIPT_ID)
    private AssetRef script = AssetRef.EMPTY;

    @Configurable(name = "es.notify.name", tips = "es.notify.script_name.tips")
    private String name = "";

    private final ScriptNotifyRunner runner = new ScriptNotifyRunner();

    public ScriptNotifyState() {
    }

    public ScriptNotifyState(String scriptRef) {
        this.script = AssetRef.of(scriptRef);
    }

    public String scriptRef() {
        return script.ref();
    }

    public void setScriptRef(String ref) {
        this.script = AssetRef.of(ref);
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    @Nullable
    public EsScriptRunner runner(boolean clientSide) {
        return runner.runner(clientSide);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return name.isEmpty() ? ScriptNotify.lastSegment(script.ref()) : name;
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        String next = label == null ? "" : label;
        if (next.equals(name)) {
            return false;
        }
        name = next;
        return true;
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        runner.run(ctx, script);
        return null;
    }

    @Override
    public void tick(NotifyContext ctx, @Nullable Void state) {
        runner.run(ctx, script);
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {
        runner.run(ctx, script);
    }
}
