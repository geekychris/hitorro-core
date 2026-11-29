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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Propaccess")
class PropaccessTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    @Nested
    @DisplayName("Construction")
    class Construction {

        @Test
        @DisplayName("Should parse a simple dotted path")
        void shouldParseSimpleDottedPath() {
            Propaccess pa = new Propaccess("a.b.c");
            assertThat(pa.length()).isEqualTo(3);
            assertThat(pa.getPath()).isEqualTo("a.b.c");
        }

        @Test
        @DisplayName("Should parse a bracketed numeric index")
        void shouldParseBracketedNumericIndex() {
            Propaccess pa = new Propaccess("a[2].b");
            Part p0 = pa.get(0);
            assertThat(p0.isIndexed()).isTrue();
            assertThat(p0.getIndexPosition()).isEqualTo(2);
            assertThat(p0.isNumeric()).isTrue();
        }

        @Test
        @DisplayName("Should parse a bracketed non-numeric index")
        void shouldParseBracketedNonNumericIndex() {
            Propaccess pa = new Propaccess("mls[en].text");
            Part p0 = pa.get(0);
            assertThat(p0.isIndexed()).isTrue();
            assertThat(p0.isNumeric()).isFalse();
            assertThat(p0.getIndexAsValue()).isEqualTo("en");
        }

        @Test
        @DisplayName("Should not split on dots inside brackets")
        void shouldNotSplitOnDotsInsideBrackets() {
            Propaccess pa = new Propaccess("mls[en.US].text");
            assertThat(pa.length()).isEqualTo(2);
            Part p0 = pa.get(0);
            assertThat(p0.isIndexed()).isTrue();
            assertThat(p0.getIndexAsValue()).isEqualTo("en.US");
            Part p1 = pa.get(1);
            assertThat(p1.name()).isEqualTo("text");
        }

        @Test
        @DisplayName("Should set relative flag on leading dot")
        void shouldSetRelativeFlagOnLeadingDot() {
            Propaccess pa = new Propaccess(".a.b");
            assertThat(pa.isRelative()).isTrue();
            assertThat(pa.length()).isEqualTo(2);
            assertThat(pa.get(0).name()).isEqualTo("a");
            assertThat(pa.get(1).name()).isEqualTo("b");
        }

        @Test
        @DisplayName("Should reject unbalanced brackets")
        void shouldRejectUnbalancedBrackets() {
            assertThatThrownBy(() -> new Propaccess("a[1.b")).isInstanceOf(PropertyException.class);
        }
    }

    @Nested
    @DisplayName("Get/Set")
    class GetSet {

        @Test
        @DisplayName("Should get a nested value from an ObjectNode tree")
        void shouldGetNestedValueFromObjectNode() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.putObject("a").putObject("b").put("c", "value");

            Propaccess pa = new Propaccess("a.b.c");
            JsonNode result = pa.get(null, root, PAContext.AlwaysCreate);
            assertThat(result.stringValue()).isEqualTo("value");
        }

        @Test
        @DisplayName("Should return null for a missing path under NeverCreate and leave the tree unmutated")
        void shouldReturnNullForMissingPathUnderNeverCreate() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.putObject("a");
            String before = root.toString();

            Propaccess pa = new Propaccess("a.b.c");
            JsonNode result = pa.get(null, root, PAContext.NeverCreate);
            assertThat(result).isNull();
            assertThat(root.toString()).isEqualTo(before);
        }

        @Test
        @DisplayName("Should create missing intermediate objects under AlwaysCreate")
        void shouldCreateMissingIntermediateObjectsUnderAlwaysCreate() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("a.b.c");
            pa.set(null, root, PAContext.AlwaysCreate, F.stringNode("value"));

            JsonNode result = pa.get(null, root, PAContext.AlwaysCreate);
            assertThat(result.stringValue()).isEqualTo("value");
        }

        @Test
        @DisplayName("Should append to an array and grow it")
        void shouldAppendToArrayAndGrowIt() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.putArray("items").add("x");

            Propaccess pa = new Propaccess("items");
            int before = pa.getSize(null, root, PAContext.AlwaysCreate);
            pa.appendObject(null, root, PAContext.AlwaysCreate, F.stringNode("y"));
            int after = pa.getSize(null, root, PAContext.AlwaysCreate);

            assertThat(after).isEqualTo(before + 1);
            ArrayNode items = (ArrayNode) root.get("items");
            assertThat(items.get(after - 1).stringValue()).isEqualTo("y");
        }

        @Test
        @DisplayName("Should set at a given depth only, stopping short of the full path")
        void shouldSetAtGivenDepthOnly() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("a.b.c");
            pa.set(null, root, PAContext.AlwaysCreate, F.stringNode("value"), 2);

            // depth=2 truncates the path to "a.b" and sets the value there directly;
            // "c" is never traversed to or created.
            Propaccess ab = new Propaccess("a.b");
            JsonNode result = ab.get(null, root, PAContext.NeverCreate);
            assertThat(result).isNotNull();
            assertThat(result.stringValue()).isEqualTo("value");
        }
    }

    @Nested
    @DisplayName("Clone and Copy")
    class CloneAndCopy {

        @Test
        @DisplayName("clone() should be independent of the original")
        void cloneIsIndependentOfOriginal() {
            Propaccess original = new Propaccess("a.b.c");
            Propaccess clone = original.clone();

            clone.pop();
            clone.append("d");

            assertThat(clone.length()).isEqualTo(3);
            assertThat(original.length()).isEqualTo(3);
            assertThat(original.getPath()).isEqualTo("a.b.c");
        }

        @Test
        @DisplayName("copy(depth) should truncate parts")
        void copyToDepthTruncatesParts() {
            Propaccess pa = new Propaccess("a.b.c");
            Propaccess copy = pa.copy(1);

            assertThat(copy.length()).isEqualTo(1);
            assertThat(copy.getPath()).isEqualTo("a");
            assertThat(pa.length()).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("PropaccessComp")
    class Comparator {

        @Test
        @DisplayName("Should order by parts then length")
        void propaccessCompOrdersByPartsThenLength() {
            Propaccess a = new Propaccess("a");
            Propaccess aDotB = new Propaccess("a.b");
            Propaccess b = new Propaccess("b");

            assertThat(PropaccessComp.comp.compare(a, aDotB)).isLessThan(0);
            assertThat(PropaccessComp.comp.compare(aDotB, b)).isLessThan(0);
            assertThat(PropaccessComp.comp.compare(a, b)).isLessThan(0);
        }

        @Test
        @DisplayName("Should order indexed parts of the same name by index position")
        void propaccessCompOrdersIndexedPartsByIndexPosition() {
            Propaccess first = new Propaccess("a[0]");
            Propaccess second = new Propaccess("a[1]");

            assertThat(PropaccessComp.comp.compare(first, second)).isLessThan(0);
            assertThat(PropaccessComp.comp.compare(second, first)).isGreaterThan(0);
        }
    }
}
