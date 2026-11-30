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
 * The HITORRO-2 engine: walks a {@link CompiledPath}'s {@link Segment}s against a backend
 * through {@link NodeAccess} and {@link CreationPolicy}, instead of {@code Propaccess}'s own
 * {@code Part[]}-based {@code getSet}. Semantically it is the same traversal as the old engine
 * (same creation points, same array-growth/padding, same object-vs-array dispatch, same
 * remove-on-null-set), reproduced here deliberately rather than inherited, so the two engines
 * can be run side by side and diffed. Two differences from the old engine's code, both
 * behavior-preserving (see the defect catalogue in path-engine-report.md, rows 3 and 4):
 * <ul>
 *   <li>the old engine's {@code if (true/*!previousIsArray(i)*&#47;)} always took its own
 *       if-branch (the condition was hardcoded {@code true}); this engine has no such branch
 *       at all — it always does what that if-branch did, which is the only code path that could
 *       ever run.</li>
 *   <li>the old engine's "XXX is this really an alternative..." comment flagged a structuring
 *       doubt about the object-branch's non-final-segment step, not an actual second code path;
 *       this engine keeps the one order it already ran.</li>
 * </ul>
 * Both are confirmed behavior-identical by {@code PropaccessEngineDifferentialTest}.
 */
public final class PathEngine {

    private PathEngine() {
    }

    public static <N> N getSet(VS jvs, Propaccess.SetMode set, N nodeIn, CompiledPath path, Propaccess pa,
                                CreationPolicy<N> policy, NodeAccess<N> access, N setElem, int depth,
                                boolean retLeaf) throws PropaccessError {
        int length = path.length();
        if (length == 0) {
            return nodeIn;
        }

        N node = nodeIn;
        int effectiveLength = Math.min(length, depth);
        for (int i = 0; i < effectiveLength; i++) {
            if (node == null) {
                return null;
            }
            Segment seg = path.get(i);
            if (seg.isIndexed() || (set == Propaccess.SetMode.Append && i == depth - 1)) {
                int indexPos = indexPosFor(jvs, access, policy, pa, node, i, seg);

                N v = access.isArray(node) ? access.getIndex(node, indexPos) : access.getField(node, seg.name());
                node = (v == null) ? policy.getObjectOrArrayIfMissing(jvs, node, v, pa, i, false, set) : v;
                if (node == null) {
                    return null;
                }

                if (access.isArray(node)) {
                    if (doSet(set, i, retLeaf, effectiveLength)) {
                        if (retLeaf) {
                            return node;
                        }
                        if (set == Propaccess.SetMode.Set) {
                            return access.setIndexPadded(node, indexPos, setElem);
                        }
                        return access.appendToArray(node, setElem);
                    } else {
                        node = policy.getObjectOrArrayIfMissing(jvs, node, access.getIndex(node, indexPos), pa, i, true, set);
                    }
                    if (node == null) {
                        return null;
                    }
                }
            } else {
                if (!access.isObject(node)) {
                    throw new PropaccessError("object node expected %s %s", pa, i);
                }

                if (doSet(set, i, retLeaf, effectiveLength)) {
                    if (retLeaf) {
                        return access.getField(node, seg.name());
                    }
                    if (setElem == null) {
                        return access.removeField(node, seg.name());
                    }
                    return access.setField(node, seg.name(), setElem);
                } else {
                    node = policy.getObjectOrArrayIfMissing(jvs, node, access.getField(node, seg.name()), pa, i, false, set);
                }
                if (node == null) {
                    return null;
                }
            }
        }
        return node;
    }

    /** Mirrors {@code Propaccess.getArrayNodeIndexPosConsideringVariables}. */
    private static <N> int indexPosFor(VS jvs, NodeAccess<N> access, CreationPolicy<N> policy, Propaccess pa,
                                        N node, int i, Segment seg) {
        if (seg.isNull()) {
            return -1;
        }
        if (seg.isNumeric()) {
            return seg.indexPosition();
        }
        N arrayNode = access.getField(node, seg.name());
        return policy.translateIndexPos(jvs, arrayNode, pa, i);
    }

    /** Mirrors {@code Propaccess.doSet}. */
    private static boolean doSet(Propaccess.SetMode set, int i, boolean retLeaf, int effectiveLength) {
        return (set == Propaccess.SetMode.Set || set == Propaccess.SetMode.Append || retLeaf) && i == effectiveLength - 1;
    }
}
