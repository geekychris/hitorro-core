/*
 * Copyright (c) 2006-2025 Chris Collins
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.hitorro.util.json.keys.propaccess;

/**
 * One grammar element of a compiled path (a field name, a numeric array index, or a
 * string/empty-valued index), as used by the HITORRO-2 {@link PathEngine}.
 * <p>
 * {@code Segment} is a single final class with a {@link Kind} tag instead of the
 * {@link Part}/{@link IndexedPart} class hierarchy: every {@code Segment} in a
 * {@link CompiledPath} is the exact same concrete type, so a hot loop over {@code Segment[]}
 * is a monomorphic call site (no vtable lookup, readily inlined) where the old engine's
 * {@code Part[]} mixing {@code Part} and {@code IndexedPart} is megamorphic. This is where the
 * engine's per-step evaluation cost comes down, not from re-parsing (both engines parse once).
 * <p>
 * {@code Segment} only carries what {@link PathEngine} needs to make its own branching
 * decisions. It is deliberately <em>not</em> a {@code Part} replacement for policy hooks:
 * {@link PAContext} and its subclasses (including {@code PAContextTyped} in
 * hitorro-jsontypesystem) keep taking the original {@link Propaccess}/{@link Part} and are never
 * touched by this class — see {@link PAContextCreationPolicy}.
 */
public final class Segment {

    public enum Kind {
        FIELD, INDEX
    }

    private final Kind kind;
    private final String name;
    private final boolean numeric;
    private final int indexPosition;
    private final boolean nullIndex;

    private Segment(Kind kind, String name, boolean numeric, int indexPosition, boolean nullIndex) {
        this.kind = kind;
        this.name = name;
        this.numeric = numeric;
        this.indexPosition = indexPosition;
        this.nullIndex = nullIndex;
    }

    /** Builds a {@code Segment} mirroring one {@link Part}/{@link IndexedPart} exactly. */
    public static Segment of(Part part) {
        if (!part.isIndexed()) {
            return new Segment(Kind.FIELD, part.name(), false, -1, false);
        }
        return new Segment(Kind.INDEX, part.name(), part.isNumeric(), part.getIndexPosition(), part.isNull());
    }

    /**
     * True when this segment still says what {@code part} says now. A {@link Part} is mutable
     * in place ({@link Part#setIndex}, {@link Part#setValue}) without its owning
     * {@link Propaccess} knowing -- the projector iterates a multi-valued field exactly that way
     * -- so {@link Propaccess#compiled()} checks this before reusing a cached
     * {@link CompiledPath} (HITORRO-5).
     */
    boolean matches(Part part) {
        if (part.isIndexed() != (kind == Kind.INDEX) || !name.equals(part.name())) {
            return false;
        }
        if (kind == Kind.FIELD) {
            return true;
        }
        if (numeric != part.isNumeric() || nullIndex != part.isNull()) {
            return false;
        }
        return !numeric || indexPosition == part.getIndexPosition();
    }

    public static Segment field(String name) {
        return new Segment(Kind.FIELD, name, false, -1, false);
    }

    public static Segment numericIndex(String name, int indexPosition) {
        return new Segment(Kind.INDEX, name, true, indexPosition, false);
    }

    public static Segment stringIndex(String name) {
        return new Segment(Kind.INDEX, name, false, -1, false);
    }

    public boolean isIndexed() {
        return kind == Kind.INDEX;
    }

    public boolean isNumeric() {
        return numeric;
    }

    /** Mirrors {@link IndexedPart#isNull()}: true for an empty/absent bracket value (e.g. {@code key[]}). */
    public boolean isNull() {
        return nullIndex;
    }

    public String name() {
        return name;
    }

    public int indexPosition() {
        return indexPosition;
    }

    @Override
    public String toString() {
        return kind == Kind.FIELD ? name : name + "[" + (numeric ? indexPosition : "") + "]";
    }
}
