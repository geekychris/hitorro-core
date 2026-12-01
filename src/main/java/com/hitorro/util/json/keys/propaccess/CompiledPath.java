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
 * An immutable, once-computed sequence of {@link Segment}s plus the relative flag — the
 * compiled form the HITORRO-2 {@link PathEngine} evaluates. Never mutated after construction:
 * {@link Propaccess#append}/{@code pop}/{@code setLength} invalidate the cached instance on
 * their owning {@code Propaccess} and a fresh {@code CompiledPath} is built on next use (see
 * {@link Propaccess#compiled()}), rather than any {@code CompiledPath} ever changing in place.
 * That is what lets a cached {@code Propaccess} (e.g. from {@code JVS.cachedPropaccess}) hand
 * the same {@code CompiledPath} to every concurrent reader with no copy and no risk of a
 * concurrent mutator corrupting an in-flight read.
 */
public final class CompiledPath {

    private final Segment[] segments;
    private final boolean relative;

    private CompiledPath(Segment[] segments, boolean relative) {
        this.segments = segments;
        this.relative = relative;
    }

    /** Compiles {@code parts[0..length)} (as produced by {@link Propaccess#parse}) once. */
    public static CompiledPath compile(Part[] parts, int length, boolean relative) {
        Segment[] segments = new Segment[length];
        for (int i = 0; i < length; i++) {
            segments[i] = Segment.of(parts[i]);
        }
        return new CompiledPath(segments, relative);
    }

    /**
     * Builds a {@code CompiledPath} directly from {@link Segment}s — the extension point a
     * caller uses to drive {@link PathEngine} without going through {@link Propaccess} parsing
     * at all (see the extensibility proof test, which does exactly this for a custom backend).
     * Defensively copies the array so the result stays immutable regardless of what the caller
     * does with its reference afterward.
     */
    public static CompiledPath of(Segment[] segments, boolean relative) {
        return new CompiledPath(segments.clone(), relative);
    }

    /**
     * True when this compiled path is still an exact image of {@code parts[0..length)}: same
     * length, same relative flag, and every {@link Segment} {@linkplain Segment#matches matching}
     * its {@link Part} as that {@code Part} stands now (HITORRO-5).
     */
    boolean matches(Part[] parts, int length, boolean relative) {
        if (segments.length != length || this.relative != relative) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (!segments[i].matches(parts[i])) {
                return false;
            }
        }
        return true;
    }

    public int length() {
        return segments.length;
    }

    public Segment get(int index) {
        return segments[index];
    }

    public boolean isRelative() {
        return relative;
    }
}
