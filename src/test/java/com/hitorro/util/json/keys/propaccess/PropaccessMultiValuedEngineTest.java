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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-5: old engine vs NEW engine on multi-valued (array) paths, driven the way the
 * projector drives them.
 * <p>
 * {@code PropaccessEngineDifferentialTest} builds a fresh {@code Propaccess} for every call. The
 * projector does not: {@code ExecutionNode.projectRow} (hitorro-jsontypesystem) appends one
 * {@link IndexedPart} with an empty index, calls {@code getSize}, then loops
 * {@code part.setIndex(i)} on that same {@code Part} and reads through the same
 * {@code Propaccess}, recursing into nested arrays the same way. {@code setIndex}/{@code setValue}
 * change a {@code Part} in place without going through {@code Propaccess}, so a
 * {@link CompiledPath} cached by the first call ({@code getSize}, with the empty index) must not
 * be reused for the later calls. Before the fix it was, every element read went to index -1, and
 * every multi-valued field (keywords, segmented text, NER, normhash, spans...) came back empty.
 */
@DisplayName("Propaccess engines agree on multi-valued paths with in-place index changes (HITORRO-5)")
class PropaccessMultiValuedEngineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Shaped like an enriched demo document: scalar fields, string arrays, arrays of objects, nested arrays, an array of arrays, an empty array. */
    private static final String DOC = """
            {"type":"demo_document",
             "id":{"domain":"legal","did":"x1"},
             "title":{"mls":[{"lang":"en","text":"Contract","clean":"contract",
                              "segmented":["Contract"],"normhash":[11,12]}]},
             "body":{"mls":[{"lang":"en","text":"Alice met Bob in Paris.",
                             "segmented":["Alice met Bob in Paris."],
                             "ner":[{"type":"person","spans":[{"s":0,"e":5},{"s":10,"e":13}]},
                                    {"type":"location","spans":[{"s":17,"e":22}]}],
                             "normhash":[1,2,3]},
                            {"lang":"fr","text":"Bonjour","segmented":["Bonjour"],"ner":[],"normhash":[4]}]},
             "keywords":["alpha","beta","gamma"],
             "matrix":[[1,2],[3],[]],
             "empty":[],
             "author":"A"}
            """;

    /** Runs one engine's {@code getSet} on a {@code Propaccess} as it stands right now. */
    interface Engine {
        JsonNode getSet(Propaccess pa, Propaccess.SetMode mode, JsonNode root, PAContext ctx, JsonNode elem,
                        int depth, boolean retLeaf) throws PropaccessError;
    }

    private static final Engine OLD = (pa, mode, root, ctx, elem, depth, retLeaf) ->
            pa.getSetOld(null, mode, root, ctx, elem, depth, retLeaf);
    private static final Engine NEW = (pa, mode, root, ctx, elem, depth, retLeaf) ->
            pa.getSetNew(null, mode, root, ctx, elem, depth, retLeaf);

    private static JsonNode doc() throws Exception {
        return MAPPER.readTree(DOC);
    }

    private static JsonNode get(Engine e, Propaccess pa, JsonNode root) throws PropaccessError {
        return e.getSet(pa, Propaccess.SetMode.No, root, PAContext.NeverCreate, null, pa.length(), false);
    }

    /** {@code Propaccess.getSize}, but on the chosen engine. */
    private static int size(Engine e, Propaccess pa, JsonNode root) throws PropaccessError {
        JsonNode n = e.getSet(pa, Propaccess.SetMode.No, root, PAContext.NeverCreate, null, pa.length(), true);
        return n == null ? 0 : n.size();
    }

    /**
     * Visits every leaf the way {@code ExecutionNode.project/projectRow} does: one shared
     * {@code Propaccess}, {@code append(part)} / {@code pop()} per level, and for an array one
     * {@code IndexedPart} whose index is changed in place with {@code setIndex(i)}.
     */
    private static void walk(Engine e, Propaccess pa, JsonNode root, List<String> out) throws PropaccessError {
        JsonNode here = get(e, pa, root);
        if (here == null) {
            out.add(pa + " -> <missing>");
            return;
        }
        if (here.isObject()) {
            List<String> names = new ArrayList<>();
            for (Iterator<Map.Entry<String, JsonNode>> it = here.properties().iterator(); it.hasNext(); ) {
                names.add(it.next().getKey());
            }
            for (String name : names) {
                JsonNode child = here.get(name);
                Part part = child.isArray() ? new IndexedPart(name) : new Part(name);
                pa.append(part);
                walkPart(e, pa, part, root, out);
                pa.pop();
            }
        } else if (here.isArray()) {
            // An array directly inside an array (matrix[i][j]): nameless indexed segment.
            // The old engine reads these as empty; the test only requires NEW to agree.
            IndexedPart part = new IndexedPart("");
            pa.append(part);
            walkPart(e, pa, part, root, out);
            pa.pop();
        } else {
            out.add(pa + " = " + here);
        }
    }

    private static void walkPart(Engine e, Propaccess pa, Part part, JsonNode root, List<String> out) throws PropaccessError {
        if (!part.isIndexed()) {
            walk(e, pa, root, out);
            return;
        }
        int n = size(e, pa, root);
        out.add(pa.getPathSansIndex() + " size " + n);
        for (int i = 0; i < n; i++) {
            part.setIndex(i);
            walk(e, pa, root, out);
        }
    }

    private static List<String> walkAll(Engine e) throws Exception {
        List<String> out = new ArrayList<>();
        walk(e, new Propaccess(""), doc(), out);
        return out;
    }

    @Test
    @DisplayName("a projector-style walk over every field gives the same leaves on both engines")
    void projectorStyleWalkMatches() throws Exception {
        List<String> old = walkAll(OLD);
        List<String> nu = walkAll(NEW);
        // Sanity: the old engine reaches the multi-valued leaves at all.
        assertThat(old).contains("keywords[2] = \"gamma\"", "body.mls[0].ner[1].spans[0].s = 17",
                "title.mls[0].normhash[1] = 12");
        // The old engine never reached into an array directly inside an array through a
        // nameless segment (matrix[i][j] reads as size 0); NEW must do the same, not "better".
        assertThat(old).contains("matrix size 3", "matrix. size 0");
        assertThat(nu).containsExactlyElementsOf(old);
    }

    @Test
    @DisplayName("multi-valued leaf: getSize then setIndex(i) on the same Part")
    void multiValuedLeaf() throws Exception {
        for (Engine e : new Engine[]{OLD, NEW}) {
            JsonNode root = doc();
            Propaccess pa = new Propaccess("");
            IndexedPart part = new IndexedPart("keywords");
            pa.append(part);
            assertThat(size(e, pa, root)).isEqualTo(3);
            List<String> values = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                part.setIndex(i);
                values.add(get(e, pa, root).asString());
            }
            assertThat(values).as(e == OLD ? "old" : "new").containsExactly("alpha", "beta", "gamma");
        }
    }

    @Test
    @DisplayName("nested arrays: an index changed under a deeper path already compiled")
    void nestedArrays() throws Exception {
        for (Engine e : new Engine[]{OLD, NEW}) {
            JsonNode root = doc();
            Propaccess pa = new Propaccess("body.mls[0].ner[0].spans[0].s");
            assertThat(get(e, pa, root).asInt()).isEqualTo(0);
            pa.get(2).setIndex(1);          // ner[1]
            assertThat(get(e, pa, root).asInt()).as(e == OLD ? "old" : "new").isEqualTo(17);
            pa.get(2).setIndex(0);
            pa.get(3).setIndex(1);          // ner[0].spans[1]
            assertThat(get(e, pa, root).asInt()).as(e == OLD ? "old" : "new").isEqualTo(10);
            pa.get(1).setIndex(1);          // mls[1] has no ner entries
            assertThat(get(e, pa, root)).as(e == OLD ? "old" : "new").isNull();
        }
    }

    @Test
    @DisplayName("an empty index (key[]) turned into a numeric one with setValue")
    void emptyIndexThenSetValue() throws Exception {
        for (Engine e : new Engine[]{OLD, NEW}) {
            JsonNode root = doc();
            Propaccess pa = new Propaccess("keywords[]");
            // key[] reads the whole array as a leaf (getSize's view).
            assertThat(size(e, pa, root)).isEqualTo(3);
            pa.get(0).setValue("1");
            assertThat(get(e, pa, root).asString()).as(e == OLD ? "old" : "new").isEqualTo("beta");
            pa.get(0).setValue("");
            assertThat(size(e, pa, root)).as(e == OLD ? "old" : "new").isEqualTo(3);
        }
    }

    @Test
    @DisplayName("set through a reused Propaccess writes each element where the old engine does")
    void setThroughReusedPropaccess() throws Exception {
        JsonNode oldRoot = MAPPER.readTree("{}");
        JsonNode newRoot = MAPPER.readTree("{}");
        for (Object[] pair : new Object[][]{{OLD, oldRoot}, {NEW, newRoot}}) {
            Engine e = (Engine) pair[0];
            JsonNode root = (JsonNode) pair[1];
            Propaccess pa = new Propaccess("tags[0].v");
            for (int i = 0; i < 3; i++) {
                pa.get(0).setIndex(i);
                e.getSet(pa, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate,
                        EngineComparisonSupport.F.stringNode("t" + i), pa.length(), false);
            }
        }
        assertThat(oldRoot.toString()).isEqualTo("{\"tags\":[{\"v\":\"t0\"},{\"v\":\"t1\"},{\"v\":\"t2\"}]}");
        assertThat(newRoot.toString()).isEqualTo(oldRoot.toString());
    }
}
