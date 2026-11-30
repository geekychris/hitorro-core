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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Segment and CompiledPath")
class SegmentAndCompiledPathTest {

    @Nested
    @DisplayName("Segment")
    class SegmentTests {

        @Test
        @DisplayName("of(Part) mirrors a plain field Part exactly")
        void ofPlainField() {
            Part part = new Part("name");
            Segment seg = Segment.of(part);
            assertThat(seg.isIndexed()).isFalse();
            assertThat(seg.isNumeric()).isFalse();
            assertThat(seg.isNull()).isFalse();
            assertThat(seg.name()).isEqualTo("name");
        }

        @Test
        @DisplayName("of(IndexedPart) mirrors a numeric IndexedPart exactly")
        void ofNumericIndex() {
            IndexedPart part = new IndexedPart("items");
            part.setValue("3");
            Segment seg = Segment.of(part);
            assertThat(seg.isIndexed()).isTrue();
            assertThat(seg.isNumeric()).isTrue();
            assertThat(seg.indexPosition()).isEqualTo(3);
            assertThat(seg.isNull()).isFalse();
        }

        @Test
        @DisplayName("of(IndexedPart) mirrors a string IndexedPart exactly")
        void ofStringIndex() {
            IndexedPart part = new IndexedPart("mls");
            part.setValue("en.US");
            Segment seg = Segment.of(part);
            assertThat(seg.isIndexed()).isTrue();
            assertThat(seg.isNumeric()).isFalse();
            assertThat(seg.isNull()).isFalse();
        }

        @Test
        @DisplayName("of(IndexedPart) mirrors an empty-bracket IndexedPart (isNull) exactly")
        void ofEmptyIndex() {
            IndexedPart part = new IndexedPart("key");
            part.setValue("");
            Segment seg = Segment.of(part);
            assertThat(seg.isIndexed()).isTrue();
            assertThat(seg.isNumeric()).isFalse();
            assertThat(seg.isNull()).isTrue();
        }

        @Test
        @DisplayName("Factory methods produce the same shape as of(Part)")
        void factoryMethodsMatchOf() {
            assertThat(Segment.field("x").isIndexed()).isFalse();
            assertThat(Segment.numericIndex("a", 2).isIndexed()).isTrue();
            assertThat(Segment.numericIndex("a", 2).isNumeric()).isTrue();
            assertThat(Segment.numericIndex("a", 2).indexPosition()).isEqualTo(2);
            assertThat(Segment.stringIndex("a").isIndexed()).isTrue();
            assertThat(Segment.stringIndex("a").isNumeric()).isFalse();
        }

        @Test
        @DisplayName("toString() is informative for both kinds")
        void toStringIsInformative() {
            assertThat(Segment.field("x").toString()).isEqualTo("x");
            assertThat(Segment.numericIndex("a", 2).toString()).contains("a").contains("2");
        }
    }

    @Nested
    @DisplayName("CompiledPath")
    class CompiledPathTests {

        @Test
        @DisplayName("compile() builds one Segment per Part, in order")
        void compileFromParts() {
            Propaccess pa = new Propaccess("a.b[2].c");
            CompiledPath path = pa.compiled();
            assertThat(path.length()).isEqualTo(3);
            assertThat(path.get(0).isIndexed()).isFalse();
            assertThat(path.get(1).isIndexed()).isTrue();
            assertThat(path.get(1).indexPosition()).isEqualTo(2);
            assertThat(path.get(2).isIndexed()).isFalse();
        }

        @Test
        @DisplayName("isRelative() mirrors the Propaccess it was compiled from")
        void relativeFlagPreserved() {
            Propaccess pa = new Propaccess(".a.b");
            assertThat(pa.compiled().isRelative()).isTrue();
        }

        @Test
        @DisplayName("of() defensively copies its input array")
        void ofDefensivelyCopies() {
            Segment[] segments = {Segment.field("a"), Segment.field("b")};
            CompiledPath path = CompiledPath.of(segments, false);
            segments[0] = Segment.field("mutated");
            assertThat(path.get(0).name()).isEqualTo("a");
        }

        @Test
        @DisplayName("of() builds a usable path independent of any Propaccess")
        void ofBuildsUsablePath() {
            CompiledPath path = CompiledPath.of(new Segment[]{Segment.field("x")}, false);
            assertThat(path.length()).isEqualTo(1);
            assertThat(path.isRelative()).isFalse();
            assertThat(path.get(0).name()).isEqualTo("x");
        }
    }
}
