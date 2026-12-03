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

import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import com.hitorro.util.core.ArrayUtilCore;
import com.hitorro.util.core.ConsoleCore;
import com.hitorro.util.core.string.StringUtilCore;
import com.hitorro.util.json.keys.PropertyException;

public class Propaccess {
    /**
     * Selects the get/set evaluation engine. LEGACY and OPTIMIZED both select today's
     * engine (kept as two accepted property values only so no deployed
     * {@code -Dhitorro.propaccess.strategy=...} setting breaks) and both now parse with the
     * single proven-fast tokenizer internally (the old two-pass {@code parseLegacy} was removed
     * once {@code PropaccessStrategyEquivalenceTest} proved it byte-identical to the single-pass
     * parser — see HITORRO-2's path-engine-report.md). NEW selects the HITORRO-2 engine: the
     * same parser, but evaluated over a precomputed, immutable {@code CompiledPath} of typed
     * {@code Segment}s instead of re-dispatching on {@code Part}/{@code IndexedPart} at every
     * step. The old engine (LEGACY/OPTIMIZED) remains the default.
     */
    public enum Strategy {
        LEGACY, OPTIMIZED, NEW
    }

    /**
     * The engine in use. Starts from {@code hitorro.propaccess.strategy} (read once, at class
     * init, as before) and can be changed while the JVM runs with {@link #setStrategy}. Read on
     * every get/set (one volatile read), so a change applies to the next call on any thread.
     */
    private static final AtomicReference<Strategy> STRATEGY = new AtomicReference<>(resolveStrategy());

    static Strategy resolveStrategy() {
        String prop = System.getProperty("hitorro.propaccess.strategy");
        if (prop != null && prop.equalsIgnoreCase("NEW")) {
            return Strategy.NEW;
        }
        if (prop != null && prop.equalsIgnoreCase("OPTIMIZED")) {
            return Strategy.OPTIMIZED;
        }
        return Strategy.LEGACY;
    }

    /**
     * The strategy in use: the one resolved at class-init time from
     * {@code hitorro.propaccess.strategy}, unless {@link #setStrategy} changed it since.
     * Exposed so callers elsewhere (e.g. JVS's Propaccess cache) can make the same engine choice
     * consistently without re-reading the system property themselves.
     */
    public static Strategy getStrategy() {
        return STRATEGY.get();
    }

    /**
     * Switches the get/set engine for the whole JVM while it runs (for example from an admin
     * endpoint comparing the two engines). Calls already inside an evaluation finish on the engine
     * they started with; the next call uses the new one. Both engines share the parser and the
     * {@code Propaccess} instances, so nothing needs rebuilding. Does not change the system
     * property.
     *
     * @return the strategy that was in use before
     */
    public static Strategy setStrategy(Strategy strategy) {
        if (strategy == null) {
            throw new IllegalArgumentException("strategy must not be null");
        }
        return STRATEGY.getAndSet(strategy);
    }

    private Part[] parts;
    private int length = 0;
    private boolean relative = false;

    /**
     * Lazily-built, immutable compiled form of {@code parts[0..length)}, used only by the NEW
     * engine's evaluator ({@link PathEngine}). Invalidated (set to {@code null}) by every method
     * that changes {@code parts}/{@code length} and rebuilt on next use — see {@link #compiled()}.
     * Never mutated in place: a rebuild always produces a fresh {@link CompiledPath}, which is
     * what makes sharing one {@code Propaccess} across threads (e.g. {@code JVS.cachedPropaccess})
     * safe by construction under the NEW engine, not merely by caller convention.
     */
    private volatile CompiledPath compiled;

    public Propaccess(Propaccess path) {
        this(path, path.length);
    }

    public Propaccess(Propaccess path, int length) {
        copyToDepth(path, length);
    }

    public Propaccess(String path) {
        computeParts(path);
    }

    public static JsonNode appendObject(VS jvs, JsonNode node, String path, PAContext context, JsonNode elem) throws PropaccessError {
        Propaccess pa = new Propaccess(path);
        JsonNode prev = pa.set(jvs, node, context, elem);
        return prev;
    }

    public static JsonNode get(VS jvs, JsonNode node, String path, PAContext context) throws PropaccessError {
        Propaccess pa = new Propaccess(path);
        return pa.get(jvs, node, context);
    }

    public static JsonNode set(VS jvs, JsonNode node, String path, PAContext context, JsonNode elem) throws PropaccessError {
        Propaccess pa = new Propaccess(path);
        JsonNode prev = pa.set(jvs, node, context, elem);
        return prev;
    }

    public Propaccess clone() {
        return new Propaccess(this);
    }

    public Propaccess replaceLeaf(String leaf) {
        pop();
        append(leaf);
        return this;
    }

    public Part getLast() {
        if (length > 0) {
            return parts[length - 1];
        }
        return null;
    }

    public synchronized Part pop() {
        if (length > 0) {
            compiled = null;
            return parts[--length];
        }
        return null;
    }

    public Part get(int index) {
        return parts[index];
    }

    public JsonNode set(VS jvs, JsonNode node, PAContext context, JsonNode elem) throws PropaccessError {
        return getSet(jvs, SetMode.Set, node, context, elem);
    }

    public boolean isRelative() {
        return relative;
    }

    public void setRelative() {
        relative = true;
    }

    public boolean getLastElementArray() {
        return parts[length - 1].isIndexed();
    }

    public JsonNode appendObject(VS jvs, JsonNode node, PAContext context, JsonNode elem) throws PropaccessError {
        return getSet(jvs, SetMode.Append, node, context, elem);
    }

    public JsonNode set(VS jvs, JsonNode node, PAContext context, JsonNode elem, int depth) throws PropaccessError {
        return getSet(jvs, SetMode.Set, node, context, elem, depth, false);
    }

    public JsonNode get(VS jvs, JsonNode node, PAContext context) throws PropaccessError {
        return getSet(jvs, SetMode.No, node, context, null);
    }

    public int getSize(VS jvs, JsonNode node, PAContext context) throws PropaccessError {
        return getSize(jvs, node, context, length);
    }

    protected JsonNode getSet(VS jvs, SetMode set, JsonNode nodeIn, PAContext context, JsonNode elem) throws PropaccessError {
        return getSet(jvs, set, nodeIn, context, elem, length, false);
    }

    protected boolean previousIsArray(int pos) {
        if (pos == 0) {
            return false;
        }
        return parts[pos - 1].isIndexed();
    }

    protected int getSize(VS jvs, JsonNode nodeIn, PAContext context, int depth) throws PropaccessError {
        // hack the getter to return the parent array.
        JsonNode node = getSet(jvs, SetMode.No, nodeIn, context, null, depth, true);
        if (node == null) {
            return 0;
        }
        return node.size();
    }

    /**
     * key[] maybe of the form key[int] or key[string].  In the case of a string we have to attempt to
     * resolve that to an index position assuming the compContext has a way to resolve it (such as through helpers in the type system)
     *
     * @param jvs
     * @param context
     * @param node
     * @param i
     * @param p
     * @return
     */
    private int getArrayNodeIndexPosConsideringVariables(final VS jvs, final PAContext context, final JsonNode node, final int i, final Part p) {
        if (p.isNull()) {
            return -1;
        }
        int indexPos;
        if (p.isNumeric()) {
            indexPos = p.getIndexPosition();
        } else {
            indexPos = context.translateIndexPos(jvs, (ArrayNode) node.get(p.name()), this, i);
            // have to compute it!
        }
        return indexPos;
    }

    private boolean doSet(final SetMode set, final int i, boolean retLeaf, int effectiveLength) {
        return (set == SetMode.Set || set == SetMode.Append || retLeaf) && i == effectiveLength - 1;
    }

    public void computeParts(String path) throws PropertyException {
        if (path.length() == 0) {
            parts = new Part[0];
            length = 0;
            return;
        }
        if (!StringUtilCore.ensureBalance(path, '[', ']')) {
            throw new PropertyException("Unbalanced ");
        }
        if (path.charAt(0) == '.') {
            relative = true;
            path = path.substring(1, path.length());
        }
        if (path.length() == 0) {
            parts = new Part[0];
            length = 0;
            return;
        }
        parse(path);
        compiled = null;
    }

    /**
     * Single-pass tokenizer: walks the path once and builds Part/IndexedPart objects directly
     * off the original string (no intermediate String[] of dot-segments, exact-size allocation),
     * tracking bracket depth so a '.' inside a {@code [...]} index (e.g. "mls[en.US].text") is
     * kept as part of the index value instead of being treated as a path separator.
     * <p>
     * Until HITORRO-2, {@code Strategy.LEGACY} ran an equivalent but slower two-pass
     * {@code parseLegacy()} (split into a {@code String[]} of dot-segments, then build parts from
     * each). {@code PropaccessStrategyEquivalenceTest} proved the two parsers byte-identical for
     * every input in their corpus; with that proven, both {@code Strategy.LEGACY} and
     * {@code Strategy.OPTIMIZED} now construct through this one method — there is no longer a
     * second parser implementation to keep in sync. The two strategy names are kept only so no
     * deployed {@code -Dhitorro.propaccess.strategy=...} setting breaks; {@code Strategy.NEW}
     * parses the same way and layers a compiled evaluation engine on top (see {@link PathEngine}).
     */
    void parse(String path) throws PropertyException {
        int len = path.length();
        int segmentCount = 1;
        int depth = 0;
        for (int i = 0; i < len; i++) {
            char c = path.charAt(i);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == '.' && depth == 0) {
                segmentCount++;
            }
        }
        if (depth != 0) {
            throw new PropertyException("Unbalanced ");
        }

        parts = new Part[segmentCount];
        length = 0;
        depth = 0;
        int start = 0;
        int bracketAt = -1;
        for (int i = 0; i < len; i++) {
            char c = path.charAt(i);
            if (c == '[') {
                if (depth == 0) {
                    bracketAt = i;
                }
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == '.' && depth == 0) {
                parts[length++] = buildPart(path, start, i, bracketAt);
                start = i + 1;
                bracketAt = -1;
            }
        }
        parts[length++] = buildPart(path, start, len, bracketAt);
    }

    private static Part buildPart(String path, int start, int end, int bracketAt) {
        if (bracketAt == -1) {
            return new Part(path.substring(start, end));
        }
        IndexedPart ip = new IndexedPart(path.substring(start, bracketAt));
        ip.setValue(path.substring(bracketAt + 1, end - 1));
        return ip;
    }

    public synchronized void setLength(int l) {
        length = l;
        compiled = null;
    }

    public Propaccess copy(int depth) {
        Propaccess path = new Propaccess(this, depth);
        return path;
    }

    protected JsonNode getSet(VS jvs, SetMode set, JsonNode nodeIn, PAContext context, JsonNode setElem, int depth, boolean retLeaf) throws PropaccessError {
        if (setElem != null && setElem.isNull()) {
            ConsoleCore.println();
        }
        if (STRATEGY.get() == Strategy.NEW) {
            return getSetNew(jvs, set, nodeIn, context, setElem, depth, retLeaf);
        }
        return getSetOld(jvs, set, nodeIn, context, setElem, depth, retLeaf);
    }

    /**
     * The HITORRO-2 engine's entry point, kept as its own package-visible method (same pattern
     * as the old {@code parseLegacy}/{@code parseOptimized} test seam) so differential tests can
     * run both engines against the same {@code Propaccess} instance in one JVM without depending
     * on the {@code hitorro.propaccess.strategy} system property (read once at class init) or on
     * {@link #setStrategy}. Not public API.
     */
    JsonNode getSetNew(VS jvs, SetMode set, JsonNode nodeIn, PAContext context, JsonNode setElem, int depth, boolean retLeaf) throws PropaccessError {
        if (length == 0) {
            return nodeIn;
        }
        return PathEngine.getSet(jvs, set, nodeIn, compiled(), this,
                context.asCreationPolicy(), JacksonNodeAccess.INSTANCE, setElem, depth, retLeaf);
    }

    /** The old engine, verbatim. See {@link #getSetNew} for why this is a separate method. */
    JsonNode getSetOld(VS jvs, SetMode set, JsonNode nodeIn, PAContext context, JsonNode setElem, int depth, boolean retLeaf) throws PropaccessError {
        if (length == 0) {
            return nodeIn;
        }

        JsonNode node = nodeIn;
        int effectiveLength = Math.min(length, depth);
        for (int i = 0; i < effectiveLength; i++) {
            if (node == null) {
                return null;
            }
            Part p = parts[i];
            if (p.isIndexed() || set == SetMode.Append && i == depth - 1) {
                int indexPos = getArrayNodeIndexPosConsideringVariables(jvs, context, node, i, p);

                /**
                 * current depth is key[] or [] format.
                 * parent is array:
                 *  de-ref the parents index position, if null put to that position an empty array.
                 *
                 */
                boolean isNewElem = false;
                if (true/*!previousIsArray(i)*/) {
                    /**
                     * Can only do this step if we are not a nested set of arrays.
                     */
                    JsonNode v;
                    if (node.isArray()) {
                        // array could exist but element maybe missing
                        v = node.get(indexPos);
                    } else {
                        v = node.get(p.name());
                    }
                    if (v == null) {
                        isNewElem = true;
                        node = context.getObjectOrArrayIfMissing(jvs, node, v,
                                this, i, false, set);
                    } else {
                        node = v;
                    }

                    if (node == null) {
                        return null;
                    }
                } else {
                    // XXX Nested set of arrays ...what do we do?
                }

                if (node.isArray()) {
                    if (doSet(set, i, retLeaf, effectiveLength)) {
                        if (retLeaf) {
                            return node;
                        }
                        if (set == SetMode.Set) {
                            // return array not its element for setter processing
                            if (node.size() - 1 < indexPos) {
                                int s = node.size();
                                for (int j = s - 1; j < indexPos; j++) {
                                    ((ArrayNode) node).add(JsonNodeFactory.instance.nullNode());
                                }
                            }
                            return ((ArrayNode) node).set(indexPos, setElem);
                        }
                        return ((ArrayNode) node).add(setElem);
                    } else {
                        node = context.getObjectOrArrayIfMissing(jvs, node, node.get(indexPos),
                                this, i, true, set);
                    }
                    if (node == null) {
                        return null;
                    }
                }
            } else {
                if (!node.isObject()) {
                    throw new PropaccessError("object node expected %s %s", this, i);
                }

                if (doSet(set, i, retLeaf, effectiveLength)) {
                    if (retLeaf) {
                        return node.get(p.name());
                    }
                    if (setElem == null) {
                        // remove the element
                        return ((ObjectNode) node).remove(p.name());
                    }
                    return ((ObjectNode) node).set(p.name(), setElem);
                } else {
                    // XXX is this really an alternative at the last node doing a set?  Is it possible that
                    // we need todo this step before the step
                    node = context.getObjectOrArrayIfMissing(jvs, node, node.get(p.name()), this, i, false, set);
                }
                if (node == null) {
                    return null;
                }
            }
        }
        return node;
    }

    private void copyToDepth(final Propaccess path, int length) {
        parts = new Part[length];
        for (int i = 0; i < length; i++) {
            parts[i] = path.parts[i].clone();
        }
        this.length = length;
        compiled = null;
    }

    public void append(String path) {
        append(new Propaccess(path));
    }

    public void append(Propaccess propa) {
        append(propa.parts, propa.length);
    }

    public synchronized void append(Part part) {
        parts = ArrayUtilCore.ensureCapacity(Part.class, length + 1, length, parts);
        parts[length] = part;
        length++;
        compiled = null;
    }

    public synchronized void append(Part partsIn[], int lengthIn) {
        parts = ArrayUtilCore.ensureCapacity(Part.class, length + lengthIn, length, parts);
        for (int i = 0; i < lengthIn; i++) {
            parts[length + i] = partsIn[i];
            length++;
        }
        compiled = null;
    }

    /**
     * Builds (or returns the already-built) immutable {@link CompiledPath} for the NEW engine.
     * Never mutated after construction: every method that changes {@code parts}/{@code length}
     * sets {@code compiled} back to {@code null} instead, so a {@code Propaccess} shared across
     * threads (e.g. from {@code JVS.cachedPropaccess}) can hand out the same {@code CompiledPath}
     * to every reader with no copying and no risk of a concurrent mutator corrupting an
     * in-progress read — the structural guarantee the old engine only had by convention
     * (see the path-engine-report.md defect catalogue, row 5). Also rebuilt when a
     * {@link Part} was changed in place since it was built ({@link CompiledPath#matches}).
     */
    synchronized CompiledPath compiled() {
        // Thread-safety (HITORRO-8): parts/length are plain fields, so a reader racing append/pop
        // could pair a new length with a stale or not-yet-filled parts array and compile a null
        // Part/name (NPE in Segment.matches). Every mutator and this method hold the Propaccess
        // monitor, so compiled() always sees a consistent (parts, length) pair. The CompiledPath
        // returned is immutable (final fields, fully built before being published through the
        // volatile field and the monitor), so callers may read it concurrently without locking.
        CompiledPath c = compiled;
        // Invalidation by the Propaccess methods is not enough on its own: a Part can be
        // changed in place (Part.setIndex / setValue) behind this Propaccess's back -- the
        // projector's multi-valued loop does exactly that, getSize() with an empty index and
        // then setIndex(i) on the same Part -- so a cached path is reused only while it still
        // matches the Parts as they stand now (HITORRO-5).
        if (c == null || !c.matches(parts, length, relative)) {
            c = CompiledPath.compile(parts, length, relative);
            compiled = c;
        }
        return c;
    }

    public int length() {
        return length;
    }

    public String toString() {
        return getPath();
    }

    public String getPath() {
        return getPath(new StringBuilder());
    }

    public String getPath(StringBuilder sb) {
        for (int i = 0; i < length; i++) {
            parts[i].append(sb);
        }
        return sb.toString();
    }

    public String getPathSansIndex() {
        StringBuilder sb = new StringBuilder();
        return getPathSansIndex(sb);
    }

    public String getPathSansIndex(StringBuilder sb) {
        for (int i = 0; i < length; i++) {
            if (i != 0) {
                sb.append('.');
            }
            sb.append(parts[i].name);
        }
        return sb.toString();
    }

    public enum SetMode {
        No, Set, Append
    }
}
