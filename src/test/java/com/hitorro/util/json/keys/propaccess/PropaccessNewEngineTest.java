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
 * Direct (non-differential) assertions on the NEW engine itself, run via the package-visible
 * {@code getSetNew} seam so they don't depend on the {@code hitorro.propaccess.strategy} system
 * property. One test per grammar rule / defect-catalogue row from the plan, mirroring
 * {@code PropaccessTest}/{@code PropaccessCharacterizationTest}'s structure so the two engines'
 * test suites are easy to compare side by side. {@link PropaccessEngineDifferentialTest} and
 * {@link PropaccessEnginePropertyTest} additionally prove these match the old engine.
 */
@DisplayName("Propaccess NEW engine (PathEngine)")
class PropaccessNewEngineTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    @Nested
    @DisplayName("Grammar")
    class Grammar {

        @Test
        @DisplayName("Plain dotted path")
        void plainDottedPath() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("a.b.c");
            pa.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, F.stringNode("v"), pa.length(), false);
            assertThat(pa.getSetNew(null, Propaccess.SetMode.No, root, PAContext.NeverCreate, null, pa.length(), false).stringValue())
                    .isEqualTo("v");
        }

        @Test
        @DisplayName("Numeric bracket index, with array growth/padding")
        void numericIndexWithGrowth() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("items[3]");
            pa.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, F.stringNode("v"), pa.length(), false);
            JsonNode items = root.get("items");
            assertThat(items.size()).isEqualTo(4);
            assertThat(items.get(0).isNull()).isTrue();
            assertThat(items.get(3).stringValue()).isEqualTo("v");
        }

        @Test
        @DisplayName("Dot inside brackets does not split the segment (HITORRO-1 regression, reconfirmed)")
        void dotInsideBracketsDoesNotSplit() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("mls[en.US].text");
            assertThat(pa.length()).isEqualTo(2);
            pa.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, F.stringNode("hi"), pa.length(), false);
            assertThat(root.get("mls").get(0).get("text").stringValue()).isEqualTo("hi");
        }

        @Test
        @DisplayName("Leading dot sets the relative flag and is stripped before compiling")
        void leadingDotSetsRelative() {
            Propaccess pa = new Propaccess(".a.b");
            assertThat(pa.isRelative()).isTrue();
            assertThat(pa.compiled().isRelative()).isTrue();
            assertThat(pa.compiled().length()).isEqualTo(2);
        }

        @Test
        @DisplayName("Empty segment resolves to null under NeverCreate, throws under AlwaysCreate set, same as old engine")
        void emptySegment() {
            Propaccess pa = new Propaccess("a..b");
            ObjectNode root = F.objectNode();
            assertThat(assertDoesNotThrow(() -> pa.getSetNew(null, Propaccess.SetMode.No, root, PAContext.NeverCreate, null, pa.length(), false)))
                    .isNull();
            assertThatThrownBy(() -> pa.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, F.stringNode("v"), pa.length(), false))
                    .isInstanceOf(PropaccessError.class);
        }

        @Test
        @DisplayName("Empty bracket index resolves to null under NeverCreate, throws a Jackson exception under AlwaysCreate set against an array")
        void emptyBracketIndex() {
            Propaccess pa = new Propaccess("key[]");
            ObjectNode populated = F.objectNode();
            populated.putArray("key").add("x");
            assertThat(assertDoesNotThrow(() -> pa.getSetNew(null, Propaccess.SetMode.No, populated, PAContext.NeverCreate, null, pa.length(), false)))
                    .isNull();
            assertThatThrownBy(() -> pa.getSetNew(null, Propaccess.SetMode.Set, populated, PAContext.AlwaysCreate, F.stringNode("v"), pa.length(), false))
                    .isInstanceOf(JsonNodeException.class);
        }

        @Test
        @DisplayName("Malformed input throws PropertyException at construction, before any engine runs")
        void malformedInputThrowsAtConstruction() {
            assertThatThrownBy(() -> new Propaccess("a[1.b")).isInstanceOf(PropertyException.class);
        }
    }

    @Nested
    @DisplayName("Policies")
    class Policies {

        @Test
        @DisplayName("NeverCreate never mutates the tree")
        void neverCreateDoesNotMutate() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.putObject("a");
            String before = root.toString();
            Propaccess pa = new Propaccess("a.b.c");
            JsonNode result = pa.getSetNew(null, Propaccess.SetMode.No, root, PAContext.NeverCreate, null, pa.length(), false);
            assertThat(result).isNull();
            assertThat(root.toString()).isEqualTo(before);
        }

        @Test
        @DisplayName("AlwaysCreate materializes every missing intermediate object")
        void alwaysCreateMaterializesIntermediates() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess pa = new Propaccess("a.b.c");
            pa.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, F.stringNode("v"), pa.length(), false);
            assertThat(root.get("a").isObject()).isTrue();
            assertThat(root.get("a").get("b").isObject()).isTrue();
            assertThat(root.get("a").get("b").get("c").stringValue()).isEqualTo("v");
        }

        @Test
        @DisplayName("Setting null removes the key rather than writing a null node")
        void settingNullRemoves() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.put("a", "value");
            Propaccess pa = new Propaccess("a");
            JsonNode removed = pa.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, null, pa.length(), false);
            assertThat(removed.stringValue()).isEqualTo("value");
            assertThat(root.has("a")).isFalse();
        }

        @Test
        @DisplayName("append() always adds to the end regardless of any index in the path")
        void appendAddsToEnd() throws PropaccessError {
            ObjectNode root = F.objectNode();
            root.putArray("items").add("x");
            Propaccess pa = new Propaccess("items");
            pa.getSetNew(null, Propaccess.SetMode.Append, root, PAContext.AlwaysCreate, F.stringNode("y"), pa.length(), false);
            JsonNode items = root.get("items");
            assertThat(items.size()).isEqualTo(2);
            assertThat(items.get(1).stringValue()).isEqualTo("y");
        }

        @Test
        @DisplayName("size (via retLeaf) returns 0 for a missing path and the element count for an existing array")
        void sizeSemantics() throws PropaccessError {
            ObjectNode root = F.objectNode();
            Propaccess missing = new Propaccess("a.items");
            JsonNode missingLeaf = missing.getSetNew(null, Propaccess.SetMode.No, root, PAContext.NeverCreate, null, missing.length(), true);
            assertThat(missingLeaf == null ? 0 : missingLeaf.size()).isEqualTo(0);

            root.putArray("items").add("x").add("y").add("z");
            Propaccess present = new Propaccess("items");
            JsonNode presentLeaf = present.getSetNew(null, Propaccess.SetMode.No, root, PAContext.AlwaysCreate, null, present.length(), true);
            assertThat(presentLeaf.size()).isEqualTo(3);
        }
    }

    private static JsonNode assertDoesNotThrow(ThrowingSupplier s) {
        try {
            return s.get();
        } catch (PropaccessError e) {
            throw new AssertionError("expected no exception, got " + e, e);
        }
    }

    private interface ThrowingSupplier {
        JsonNode get() throws PropaccessError;
    }
}
