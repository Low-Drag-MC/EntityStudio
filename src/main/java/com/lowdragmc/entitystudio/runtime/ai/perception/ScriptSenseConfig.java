package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>A listener's sense written as a graph</b> — Unreal's {@code UAISenseConfig_Blueprint} ({@code
 * AISenseConfig_Blueprint.h:13-24}): which {@code es_sense} asset — its {@code Implementation} — and nothing of its own
 * beyond max age. The sense it configures is the asset ({@link #senseId}); its kind in the list is {@link #TYPE}.
 */
public class ScriptSenseConfig extends AISenseConfig {

    /** What it is filed under in the list and on disk — every asset sense shares it; each is its own sense. */
    public static final String TYPE = "es:script";

    /**
     * The sense asset — Unreal's {@code Implementation}. ⚠️ Not called {@code sense}: that is the key a config's kind is
     * saved under ({@link AISenseConfigs}), and the two would be one.
     */
    @Configurable(name = "es.perception.script_sense", tips = "es.perception.script_sense.tips")
    @ESAssetRef(ESAssetKinds.SENSE_ID)
    public AssetRef implementation = AssetRef.EMPTY;

    /** The asset's reference — blank for none, which senses nothing. */
    @Override
    public String senseId() {
        return implementation == null ? "" : implementation.ref();
    }

    @Override
    public String configType() {
        return TYPE;
    }

    @Override
    public int debugColor() {
        return 0xFFC0C0C0;
    }
}
