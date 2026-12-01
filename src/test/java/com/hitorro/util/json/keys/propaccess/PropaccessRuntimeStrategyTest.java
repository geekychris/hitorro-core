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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link Propaccess#setStrategy} switches the engine while the JVM runs. Which engine evaluated a
 * call is seen through the lazily built {@code compiled} path: only the NEW engine builds it.
 */
@DisplayName("Propaccess strategy can be switched at runtime")
class PropaccessRuntimeStrategyTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private Propaccess.Strategy saved;

    @BeforeEach
    void save() {
        saved = Propaccess.getStrategy();
    }

    @AfterEach
    void restore() {
        Propaccess.setStrategy(saved);
    }

    private static Object compiledOf(Propaccess pa) throws Exception {
        Field f = Propaccess.class.getDeclaredField("compiled");
        f.setAccessible(true);
        return f.get(pa);
    }

    private static ObjectNode doc() throws PropaccessError {
        ObjectNode root = F.objectNode();
        new Propaccess("a.b[1].c").set(null, root, PAContext.AlwaysCreate, F.stringNode("v"));
        return root;
    }

    @Test
    @DisplayName("The default follows hitorro.propaccess.strategy")
    void defaultFollowsTheProperty() {
        assertThat(Propaccess.resolveStrategy()).isEqualTo(
                "NEW".equalsIgnoreCase(System.getProperty("hitorro.propaccess.strategy")) ? Propaccess.Strategy.NEW
                        : "OPTIMIZED".equalsIgnoreCase(System.getProperty("hitorro.propaccess.strategy"))
                        ? Propaccess.Strategy.OPTIMIZED : Propaccess.Strategy.LEGACY);
    }

    @Test
    @DisplayName("setStrategy changes the engine the next get uses, and back again")
    void switchesEngineForTheNextCall() throws Exception {
        ObjectNode root = doc();

        assertThat(Propaccess.setStrategy(Propaccess.Strategy.LEGACY)).isEqualTo(saved);
        Propaccess legacy = new Propaccess("a.b[1].c");
        assertThat(legacy.get(null, root, PAContext.NeverCreate).stringValue()).isEqualTo("v");
        assertThat(compiledOf(legacy)).as("old engine does not compile the path").isNull();

        assertThat(Propaccess.setStrategy(Propaccess.Strategy.NEW)).isEqualTo(Propaccess.Strategy.LEGACY);
        assertThat(Propaccess.getStrategy()).isEqualTo(Propaccess.Strategy.NEW);
        Propaccess fresh = new Propaccess("a.b[1].c");
        assertThat(fresh.get(null, root, PAContext.NeverCreate).stringValue()).isEqualTo("v");
        assertThat(compiledOf(fresh)).as("NEW engine compiles the path").isNotNull();
        // The same instance the old engine used switches too.
        assertThat(legacy.get(null, root, PAContext.NeverCreate).stringValue()).isEqualTo("v");
        assertThat(compiledOf(legacy)).isNotNull();

        Propaccess.setStrategy(Propaccess.Strategy.OPTIMIZED);
        Propaccess back = new Propaccess("a.b[1].c");
        assertThat(back.get(null, root, PAContext.NeverCreate).stringValue()).isEqualTo("v");
        assertThat(compiledOf(back)).isNull();
    }

    @Test
    @DisplayName("Sets made under one engine read back under the other")
    void writesUnderOneEngineReadUnderTheOther() throws Exception {
        Propaccess.setStrategy(Propaccess.Strategy.NEW);
        ObjectNode root = doc();
        Propaccess.setStrategy(Propaccess.Strategy.LEGACY);
        assertThat(new Propaccess("a.b[1].c").get(null, root, PAContext.NeverCreate).stringValue()).isEqualTo("v");
        assertThat(root.get("a").get("b").size()).isEqualTo(2);
    }

    @Test
    @DisplayName("null is refused")
    void nullIsRefused() {
        assertThatThrownBy(() -> Propaccess.setStrategy(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
