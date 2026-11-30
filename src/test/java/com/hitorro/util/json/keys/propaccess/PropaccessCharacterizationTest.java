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

import com.hitorro.util.json.keys.PropertyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.exc.JsonNodeException;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins today's (HITORRO-2 plan §1/§3) behavior for every catalogue row that
 * {@link PropaccessTest} does not already cover, written against the unmodified old engine
 * before any new-engine code exists. These are the executable spec the new engine (behind
 * {@link Propaccess.Strategy#NEW}) is differential-tested against in
 * {@link PropaccessEngineDifferentialTest}. Row numbers refer to the catalogue in
 * {@code hitorro-core/docs/path-engine-report.md} / the plan.
 */
@DisplayName("Propaccess characterization (old engine, pinned pre-rewrite)")
class PropaccessCharacterizationTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    @Nested
    @DisplayName("Row 2: empty segment and empty bracket index")
    class EmptySegmentsAndIndexes {

        @Test
        @DisplayName("'a..b' parses to 3 parts, the middle one an empty-name Part")
        void emptySegmentParses() {
            Propaccess pa = new Propaccess("a..b");
            assertThat(pa.length()).isEqualTo(3);
            assertThat(pa.get(0).name()).isEqualTo("a");
            assertThat(pa.get(1).name()).isEqualTo("");
            assertThat(pa.get(1).hasName()).isFalse();
            assertThat(pa.get(2).name()).isEqualTo("b");
        }

        @Test
        @DisplayName("'a..b' get() under NeverCreate resolves to null without mutating the tree, empty or populated root")
        void emptySegmentGetResolvesToNull() throws PropaccessError {
            Propaccess pa = new Propaccess("a..b");

            ObjectNode emptyRoot = F.objectNode();
            assertThat(pa.get(null, emptyRoot, PAContext.NeverCreate)).isNull();

            ObjectNode populatedRoot = F.objectNode();
            populatedRoot.putObject("a");
            String before = populatedRoot.toString();
            assertThat(pa.get(null, populatedRoot, PAContext.NeverCreate)).isNull();
            assertThat(populatedRoot.toString()).isEqualTo(before);
        }

        @Test
        @DisplayName("'a..b' set() under AlwaysCreate throws PropaccessError (empty-name part on an ObjectNode parent)")
        void emptySegmentSetThrows() {
            Propaccess pa = new Propaccess("a..b");
            ObjectNode root = F.objectNode();
            assertThatThrownBy(() -> pa.set(null, root, PAContext.AlwaysCreate, F.stringNode("v")))
                    .isInstanceOf(PropaccessError.class)
                    .hasMessageContaining("current key has no name");
        }

        @Test
        @DisplayName("'key[]' parses to an indexed part that is null-valued, non-numeric")
        void emptyBracketIndexParses() {
            Propaccess pa = new Propaccess("key[]");
            Part p = pa.get(0);
            assertThat(p.isIndexed()).isTrue();
            assertThat(p.isNumeric()).isFalse();
            assertThat(p.isNull()).isTrue();
        }

        @Test
        @DisplayName("'key[]' get() under NeverCreate resolves to null, empty or populated root")
        void emptyBracketIndexGetResolvesToNull() throws PropaccessError {
            Propaccess pa = new Propaccess("key[]");

            assertThat(pa.get(null, F.objectNode(), PAContext.NeverCreate)).isNull();

            ObjectNode populated = F.objectNode();
            populated.putArray("key").add("x").add("y");
            assertThat(pa.get(null, populated, PAContext.NeverCreate)).isNull();
        }

        @Test
        @DisplayName("'key[]' set() under AlwaysCreate against an existing array throws a Jackson exception, not PropaccessError")
        void emptyBracketIndexSetThrowsJacksonException() {
            Propaccess pa = new Propaccess("key[]");
            ObjectNode root = F.objectNode();
            root.putArray("key").add("x").add("y");
            // indexPos resolves to -1 (Part.isNull() short-circuits getArrayNodeIndexPosConsideringVariables),
            // which Jackson's ArrayNode.set(-1, ...) rejects with its own unchecked exception type.
            // The new engine must reproduce this exact exception type for 100% compatibility.
            assertThatThrownBy(() -> pa.set(null, root, PAContext.AlwaysCreate, F.stringNode("v")))
                    .isInstanceOf(JsonNodeException.class);
        }
    }

    @Nested
    @DisplayName("Row 3: consecutive indexed segments (dead previousIsArray branch is inert)")
    class ConsecutiveIndexedSegments {

        @Test
        @DisplayName("'a[0].b[1]' discards the second segment's name entirely once the parent resolved to an array")
        void secondSegmentNameIgnoredWhenParentIsArray() throws PropaccessError {
            Propaccess pa = new Propaccess("a[0].b[1]");
            ObjectNode root = F.objectNode();
            pa.set(null, root, PAContext.AlwaysCreate, F.stringNode("val"));

            // "b" never appears anywhere in the tree: once a[0] resolves to an array, the
            // "b[1]" segment's name is ignored and 1 is used as a positional array index into
            // that array, not an object key -- this is live, exercised behavior today (the
            // `if (true/*!previousIsArray(i)*/)` condition at Propaccess.java:387 always takes
            // the if-branch regardless of previousIsArray's real value, so there is only one
            // code path, not two).
            assertThat(root.toString()).isEqualTo("{\"a\":[[null,[null,\"val\"]]]}");

            JsonNode leaf = new Propaccess("a[0].b[1]").get(null, root, PAContext.NeverCreate);
            assertThat(leaf.stringValue()).isEqualTo("val");
        }
    }

    @Nested
    @DisplayName("Row 4: object-branch set ordering (doSet-false 'XXX' comment is pure code smell, not a behavior fork)")
    class ObjectBranchSetOrdering {

        @Test
        @DisplayName("Setting null at the final segment removes the key instead of writing a null node")
        void settingNullRemovesKey() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.put("a", "value");

            Propaccess pa = new Propaccess("a");
            JsonNode removed = pa.set(null, root, PAContext.AlwaysCreate, null);

            assertThat(removed.stringValue()).isEqualTo("value");
            assertThat(root.has("a")).isFalse();
        }

        @Test
        @DisplayName("Intermediate (non-final) object segments are created once, in traversal order, before the leaf is set")
        void intermediateSegmentsCreatedInOrder() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("a.b.c");
            pa.set(null, root, PAContext.AlwaysCreate, F.stringNode("v"));

            assertThat(root.get("a").isObject()).isTrue();
            assertThat(root.get("a").get("b").isObject()).isTrue();
            assertThat(root.get("a").get("b").get("c").stringValue()).isEqualTo("v");
        }
    }

    @Nested
    @DisplayName("Row 7: malformed input")
    class MalformedInput {

        @Test
        @DisplayName("Every unterminated/mismatched bracket form throws PropertyException with the same message")
        void unbalancedBracketsThrow() {
            assertThatThrownBy(() -> new Propaccess("a[1.b"))
                    .isInstanceOf(PropertyException.class)
                    .hasMessageContaining("Unbalanced");
            assertThatThrownBy(() -> new Propaccess("a]1[.b"))
                    .isInstanceOf(PropertyException.class)
                    .hasMessageContaining("Unbalanced");
            assertThatThrownBy(() -> new Propaccess("a[1]]"))
                    .isInstanceOf(PropertyException.class)
                    .hasMessageContaining("Unbalanced");
        }
    }

    @Nested
    @DisplayName("Whitespace is never trimmed")
    class Whitespace {

        @Test
        @DisplayName("Spaces around dots survive literally into segment names")
        void whitespacePreservedLiterally() {
            Propaccess pa = new Propaccess(" a . b ");
            assertThat(pa.length()).isEqualTo(2);
            assertThat(pa.get(0).name()).isEqualTo(" a ");
            assertThat(pa.get(1).name()).isEqualTo(" b ");
        }
    }

    @Nested
    @DisplayName("Size semantics")
    class SizeSemantics {

        @Test
        @DisplayName("getSize() on a missing path returns 0, not an exception, under NeverCreate")
        void sizeOfMissingPathIsZero() throws PropaccessError {
            Propaccess pa = new Propaccess("a.items");
            ObjectNode root = F.objectNode();
            assertThat(pa.getSize(null, root, PAContext.NeverCreate)).isEqualTo(0);
        }

        @Test
        @DisplayName("getSize() on an existing array returns its element count")
        void sizeOfExistingArray() throws PropaccessError {
            Propaccess pa = new Propaccess("items");
            ObjectNode root = F.objectNode();
            root.putArray("items").add("x").add("y").add("z");
            assertThat(pa.getSize(null, root, PAContext.AlwaysCreate)).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("PropaccessComp is not a well-formed total order (pinned, not fixed)")
    class ComparatorAsymmetry {

        @Test
        @DisplayName("Mixed indexed/non-indexed first-part comparisons report both directions as 'less than', by construction")
        void comparatorIsAsymmetricAcrossIndexedness() {
            Propaccess indexed = new Propaccess("a[0]");
            Propaccess plain = new Propaccess("x");

            // Part.compare() returns -1 whenever isIndexed() differs, regardless of which side
            // is indexed -- so compare(indexed, plain) < 0 AND compare(plain, indexed) < 0. This
            // breaks Comparator's antisymmetry contract. It is carried forward unchanged (the
            // plan keeps PropaccessComp as-is; this test exists only so a future change to it is
            // a deliberate decision, not an accidental behavior change).
            assertThat(PropaccessComp.comp.compare(indexed, plain)).isLessThan(0);
            assertThat(PropaccessComp.comp.compare(plain, indexed)).isLessThan(0);
        }
    }
}
