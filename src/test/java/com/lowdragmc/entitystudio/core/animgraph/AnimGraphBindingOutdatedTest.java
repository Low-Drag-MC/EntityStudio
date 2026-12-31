package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.clipBody;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.constX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link AnimGraphBinding#isOutdated}: which saves of what a binding plays it is out of date after. */
class AnimGraphBindingOutdatedTest {

    /** A library whose assets are saved again by putting another object under their name. */
    private static final class Library {
        private final Map<String, Clip> clips = new HashMap<>();
        private final Map<String, BlendSpace> spaces = new HashMap<>();

        Clip save(String name) {
            return save(constX(name, "spine", 1f, 1f, true));
        }

        Clip save(Clip clip) {
            clips.put(clip.name(), clip);
            return clip;
        }

        AnimGraphBinding bind(IRGraph graph) {
            return AnimGraphBinding.bind(
                    compileOk(graph),
                    skeleton3(),
                    new ClipResolver() {
                        @Override
                        public Clip resolve(String name) {
                            return clips.get(name);
                        }

                        @Override
                        public boolean savedAgain(String name, Clip held) {
                            return clips.containsKey(name) && clips.get(name) != held;
                        }
                    },
                    new BlendSpaceResolver() {
                        @Override
                        public BlendSpace resolve(String name) {
                            return spaces.get(name);
                        }

                        @Override
                        public boolean savedAgain(String name, BlendSpace held) {
                            return spaces.containsKey(name) && spaces.get(name) != held;
                        }
                    });
        }
    }

    private final Library library = new Library();

    @Test
    void aClipSavedAgainOutdatesIt() {
        library.save("walk");
        library.save("run");
        AnimGraphBinding binding = library.bind(clipBody("walk"));
        assertFalse(binding.isOutdated());

        library.save("run");
        assertFalse(binding.isOutdated(), "another clip's save is none of its business");
        library.save("walk");
        assertTrue(binding.isOutdated());
        assertFalse(library.bind(clipBody("walk")).isOutdated(), "a new one is of the new clip");
    }

    @Test
    void aClipFoundAtLastOutdatesItAndOneGoneDoesNot() {
        AnimGraphBinding without = library.bind(clipBody("walk"));
        assertFalse(without.isOutdated(), "still missing");
        library.save("walk");
        assertTrue(without.isOutdated(), "it is there now");

        AnimGraphBinding with = library.bind(clipBody("walk"));
        library.clips.clear();
        assertFalse(with.isOutdated(), "deleted: what plays plays on");
    }

    @Test
    void anAdditivesBaseSavedAgainOutdatesIt() {
        library.save("idle");
        library.save(constX("lean", "spine", 2f, 1f, true)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_SCALED, "idle", 0)));
        AnimGraphBinding binding = library.bind(clipBody("lean"));
        assertFalse(binding.isOutdated());
        library.save("idle");
        assertTrue(binding.isOutdated());
    }

    private void saveSpace(String name, String sample) {
        library.spaces.put(
                name,
                new BlendSpace(
                        name,
                        new BlendSpace.Axis("Speed", 0f, 1f),
                        null,
                        List.of(new BlendSpace.Sample(sample, 0f, 0f))));
    }

    @Test
    void aBlendSpaceAndEachOfItsSamplesOutdateIt() {
        library.save("walk");
        saveSpace("locomotion", "walk");
        TestGraphs.GB graph = new TestGraphs.GB(IRGraph.ANIMGRAPH);
        IRNode out = graph.add(NodeTypeIds.OUTPUT_POSE);
        IRNode space = graph.add(NodeTypeIds.BLEND_SPACE, opts("blendSpace", "locomotion"));
        graph.wire(space, "pose", out, "result");
        IRGraph built = graph.build();

        AnimGraphBinding binding = library.bind(built);
        assertFalse(binding.isOutdated());
        library.save("walk");
        assertTrue(binding.isOutdated(), "a sample");

        binding = library.bind(built);
        saveSpace("locomotion", "walk");
        assertTrue(binding.isOutdated(), "the space itself");
    }

    @Test
    void whatIsNamedAtRunTimeOutdatesItToo() {
        library.save("walk");
        AnimGraphBinding binding = library.bind(clipBody("walk"));
        library.save("wave");
        assertNotNull(binding.dynamicClip("wave"));
        assertNull(binding.dynamicClip("missing"));
        assertFalse(binding.isOutdated());
        library.save("wave");
        assertTrue(binding.isOutdated(), "a clip a variable named");

        binding = library.bind(clipBody("walk"));
        assertNull(binding.dynamicClip("missing"));
        library.save("missing");
        assertTrue(binding.isOutdated(), "one it named in vain");

        binding = library.bind(clipBody("walk"));
        saveSpace("strafe", "wave");
        assertNotNull(binding.dynamicBlendSpace("strafe"));
        assertFalse(binding.isOutdated());
        library.save("wave");
        assertTrue(binding.isOutdated(), "a sample of a blend space a variable named");
    }

    @Test
    void aResolverThatCannotTellOutdatesNothing() {
        Clip[] walk = {constX("walk", "spine", 1f, 1f, true)};
        AnimGraphBinding binding = AnimGraphBinding.bind(compileOk(clipBody("walk")), skeleton3(), name -> walk[0]);
        walk[0] = constX("walk", "spine", 2f, 1f, true);
        assertFalse(binding.isOutdated());
    }
}
