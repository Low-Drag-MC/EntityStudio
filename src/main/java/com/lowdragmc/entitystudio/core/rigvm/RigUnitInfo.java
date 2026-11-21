package com.lowdragmc.entitystudio.core.rigvm;

import java.util.List;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * One kind of node: what a graph's compiler and an editor need to know of a {@link RigUnit} method. Its pins in the
 * order the call takes their registers, and the call.
 */
public final class RigUnitInfo {

    /** Which way a pin goes. */
    public enum Direction {
        INPUT,
        OUTPUT,
        /** An object the node changes in place. */
        IN_OUT,
        /** What the node remembers; never drawn, never wired. */
        STATE
    }

    /**
     * One pin.
     *
     * @param defaultValue what an input holds with nothing wired or typed; null for the type's own nothing
     * @param constant     whether an input is typed and never wired
     * @param stateFactory for a {@link Direction#STATE} pin, what makes the state
     * @param choices      for an input that is text naming one of a set of things, the name of that set
     *                     ({@link RigUnit.Pin#choices}); empty for any other pin
     */
    public record Pin(
            String name,
            RigType<?> type,
            Direction direction,
            @Nullable Object defaultValue,
            boolean constant,
            String doc,
            @Nullable Supplier<?> stateFactory,
            String choices) {

        public Pin(
                String name,
                RigType<?> type,
                Direction direction,
                @Nullable Object defaultValue,
                boolean constant,
                String doc,
                @Nullable Supplier<?> stateFactory) {
            this(name, type, direction, defaultValue, constant, doc, stateFactory, "");
        }

        public boolean isInput() {
            return direction == Direction.INPUT || direction == Direction.IN_OUT;
        }

        public boolean isOutput() {
            return direction == Direction.OUTPUT || direction == Direction.IN_OUT;
        }
    }

    private final String id;
    private final String name;
    private final String category;
    private final String keywords;
    private final String doc;
    private final boolean pure;
    private final boolean varying;
    private final boolean deprecated;

    @Nullable
    private final Class<?> contextClass;

    private final List<Pin> pins;
    private final RigOp op;
    private final boolean foldable;

    RigUnitInfo(
            String id,
            String name,
            String category,
            String keywords,
            String doc,
            boolean pure,
            boolean varying,
            boolean deprecated,
            @Nullable Class<?> contextClass,
            List<Pin> pins,
            RigOp op) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.keywords = keywords;
        this.doc = doc;
        this.pure = pure;
        this.varying = varying;
        this.deprecated = deprecated;
        this.contextClass = contextClass;
        this.pins = List.copyOf(pins);
        this.op = op;
        boolean stateless = true;
        for (Pin pin : pins) {
            stateless &= pin.direction() != Direction.STATE;
        }
        this.foldable = pure && !varying && contextClass == null && stateless;
    }

    public String id() {
        return id;
    }

    /** The node's title. */
    public String name() {
        return name;
    }

    /** Where the node is listed, groups separated by {@code |}. */
    public String category() {
        return category;
    }

    public String keywords() {
        return keywords;
    }

    public String doc() {
        return doc;
    }

    /** Whether the node has no execution pin and runs when what it gives is needed. */
    public boolean isPure() {
        return pure;
    }

    public boolean isDeprecated() {
        return deprecated;
    }

    /**
     * Whether a pure node would give another answer if it were worked out again with nothing changed: it draws a
     * random number, or moves on what it remembers. Such a node is worked out once a run: see
     * {@link RigUnit#varying}.
     */
    public boolean isVarying() {
        return pure && varying;
    }

    /** What the node needs the program to be running in, or null for a node that asks for nothing. */
    @Nullable
    public Class<?> contextClass() {
        return contextClass;
    }

    /**
     * Whether the node's answer depends on its inputs and nothing else, so that given constants it can be worked
     * out when a graph is compiled.
     */
    public boolean isFoldable() {
        return foldable;
    }

    /** The pins, in the order a call's registers are given. */
    public List<Pin> pins() {
        return pins;
    }

    /** The place of the pin of that name in {@link #pins}, or -1. */
    public int pinIndex(String pinName) {
        for (int i = 0; i < pins.size(); i++) {
            if (pins.get(i).name().equals(pinName)) {
                return i;
            }
        }
        return -1;
    }

    public RigOp op() {
        return op;
    }

    @Override
    public String toString() {
        return id;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    /**
     * Describes a node pin by pin. What the build's tables use to declare each {@link RigUnit} method, and what a
     * node made without one (a family of nodes over any type, {@link RigUnitFactory}) is described with by hand.
     */
    public static final class Builder {
        private final String id;
        private String name = "";
        private String category = "";
        private String keywords = "";
        private String doc = "";
        private boolean pure;
        private boolean varying;
        private boolean deprecated;

        @Nullable
        private Class<?> contextClass;

        private final List<Pin> pins = new java.util.ArrayList<>();

        @Nullable
        private RigOp op;

        private Builder(String id) {
            this.id = id;
        }

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder category(String category) {
            this.category = category;
            return this;
        }

        public Builder keywords(String keywords) {
            this.keywords = keywords;
            return this;
        }

        public Builder doc(String doc) {
            this.doc = doc;
            return this;
        }

        public Builder pure() {
            this.pure = true;
            return this;
        }

        public Builder varying() {
            this.varying = true;
            return this;
        }

        public Builder deprecated() {
            this.deprecated = true;
            return this;
        }

        public Builder context(Class<?> contextClass) {
            this.contextClass = contextClass;
            return this;
        }

        public Builder in(String pin, RigType<?> type) {
            return in(pin, type, "", false, "");
        }

        /**
         * @param defaultText the input's value with nothing wired or typed, as text; empty for the type's nothing
         */
        public Builder in(String pin, RigType<?> type, String defaultText, boolean constant, String pinDoc) {
            Object value = defaultText.isEmpty() ? null : type.parse(defaultText);
            pins.add(new Pin(pin, type, Direction.INPUT, value, constant, pinDoc, null));
            return this;
        }

        /**
         * Says of the input just declared that its text names one of a set of things, and which set
         * ({@link RigUnit.Pin#choices}).
         */
        public Builder choices(String set) {
            if (pins.isEmpty()) {
                throw new IllegalStateException(id + ": choices are said of a pin, after it");
            }
            Pin last = pins.get(pins.size() - 1);
            if (last.direction() != Direction.INPUT || last.type() != RigType.STRING) {
                throw new IllegalStateException(
                        id + ": the pin " + last.name() + " is not a text input, and names nothing to choose from");
            }
            pins.set(
                    pins.size() - 1,
                    new Pin(
                            last.name(),
                            last.type(),
                            last.direction(),
                            last.defaultValue(),
                            last.constant(),
                            last.doc(),
                            last.stateFactory(),
                            set));
            return this;
        }

        public Builder out(String pin, RigType<?> type) {
            return out(pin, type, "");
        }

        public Builder out(String pin, RigType<?> type, String pinDoc) {
            pins.add(new Pin(pin, type, Direction.OUTPUT, null, false, pinDoc, null));
            return this;
        }

        public Builder inOut(String pin, RigType<?> type, String pinDoc) {
            pins.add(new Pin(pin, type, Direction.IN_OUT, null, false, pinDoc, null));
            return this;
        }

        public Builder state(String pin, Supplier<?> factory) {
            pins.add(new Pin(pin, null, Direction.STATE, null, false, "", factory));
            return this;
        }

        public Builder op(RigOp op) {
            this.op = op;
            return this;
        }

        public RigUnitInfo build() {
            if (op == null) {
                throw new IllegalStateException(id + " has nothing to run");
            }
            java.util.Set<String> names = new java.util.HashSet<>();
            boolean anyOutput = false;
            for (Pin pin : pins) {
                if (!names.add(pin.name())) {
                    throw new IllegalStateException(id + " has two pins called " + pin.name());
                }
                anyOutput |= pin.isOutput();
                if (pin.direction() != Direction.STATE && pin.type() == null) {
                    throw new IllegalStateException(id + "'s pin " + pin.name() + " has no type");
                }
            }
            if (pure && !anyOutput) {
                throw new IllegalStateException(
                        id + " is pure and gives nothing: it would never run. A node that acts is not pure");
            }
            return new RigUnitInfo(
                    id,
                    name.isEmpty() ? id : name,
                    category,
                    keywords,
                    doc,
                    pure,
                    varying,
                    deprecated,
                    contextClass,
                    pins,
                    op);
        }
    }
}
