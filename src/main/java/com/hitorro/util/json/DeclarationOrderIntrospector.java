/*
 * Copyright (c) 2006-2026 Chris Collins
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
package com.hitorro.util.json;

import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.AnnotatedClass;
import tools.jackson.databind.introspect.JacksonAnnotationIntrospector;

import java.io.DataInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Makes bean property order the source declaration order (fields, then getters, superclass
 * first), the way Jackson 2 did in practice on HotSpot. Jackson takes getter order from
 * {@code Class.getDeclaredMethods()}, which the JVM may return in any order, so output could
 * differ between JVMs and runs. The order is read from the class file, where javac records
 * members in source order. A class with {@code @JsonPropertyOrder}, or whose class file can't be
 * read, keeps Jackson's own behavior.
 */
final class DeclarationOrderIntrospector extends JacksonAnnotationIntrospector {
    private static final long serialVersionUID = 1L;

    private static final ConcurrentMap<Class<?>, List<String>> MEMBERS = new ConcurrentHashMap<>();

    @Override
    public String[] findSerializationPropertyOrder(MapperConfig<?> config, AnnotatedClass ac) {
        String[] explicit = super.findSerializationPropertyOrder(config, ac);
        if (explicit != null || config.isEnabled(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)) {
            return explicit;
        }
        List<Class<?>> chain = new ArrayList<>();
        for (Class<?> c = ac.getRawType(); c != null && c != Object.class; c = c.getSuperclass()) {
            chain.add(c);
        }
        Collections.reverse(chain);
        Set<String> fields = new LinkedHashSet<>();
        Set<String> getters = new LinkedHashSet<>();
        for (Class<?> c : chain) {
            for (String m : members(c)) {
                if (m.startsWith("F:")) {
                    fields.add(m.substring(2));
                } else {
                    String p = propertyOf(m.substring(2));
                    if (p != null) {
                        getters.add(p);
                    }
                }
            }
        }
        if (fields.isEmpty() && getters.isEmpty()) {
            return null;
        }
        Set<String> all = new LinkedHashSet<>(fields);
        all.addAll(getters);
        return all.toArray(new String[0]);
    }

    private static String propertyOf(String method) {
        String base;
        if (method.startsWith("get") && method.length() > 3) {
            base = method.substring(3);
        } else if (method.startsWith("is") && method.length() > 2) {
            base = method.substring(2);
        } else {
            return null;
        }
        // Jackson's default legacy mangling: lower-case the leading run of upper-case letters
        char[] chars = base.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (!Character.isUpperCase(chars[i])) {
                break;
            }
            chars[i] = Character.toLowerCase(chars[i]);
        }
        return new String(chars);
    }

    /** "F:name" / "M:name" entries in class-file order; empty if the class file can't be read. */
    private static List<String> members(Class<?> c) {
        return MEMBERS.computeIfAbsent(c, k -> {
            String res = "/" + k.getName().replace('.', '/') + ".class";
            try (InputStream in = k.getResourceAsStream(res)) {
                return in == null ? List.of() : parse(new DataInputStream(in));
            } catch (Exception e) {
                return List.of();
            }
        });
    }

    private static List<String> parse(DataInputStream d) throws java.io.IOException {
        d.readInt(); // magic
        d.readUnsignedShort();
        d.readUnsignedShort();
        int n = d.readUnsignedShort();
        String[] utf = new String[n];
        for (int i = 1; i < n; i++) {
            int tag = d.readUnsignedByte();
            switch (tag) {
                case 1 -> utf[i] = d.readUTF();
                case 3, 4, 9, 10, 11, 12, 17, 18 -> d.readInt();
                case 5, 6 -> {
                    d.readLong();
                    i++;
                }
                case 7, 8, 16, 19, 20 -> d.readUnsignedShort();
                case 15 -> {
                    d.readUnsignedByte();
                    d.readUnsignedShort();
                }
                default -> throw new java.io.IOException("bad constant pool tag " + tag);
            }
        }
        d.readUnsignedShort();
        d.readUnsignedShort();
        d.readUnsignedShort();
        int interfaces = d.readUnsignedShort();
        for (int i = 0; i < interfaces; i++) {
            d.readUnsignedShort();
        }
        List<String> out = new ArrayList<>();
        for (String kind : new String[]{"F:", "M:"}) {
            int count = d.readUnsignedShort();
            for (int i = 0; i < count; i++) {
                int access = d.readUnsignedShort();
                String name = utf[d.readUnsignedShort()];
                d.readUnsignedShort();
                int attrs = d.readUnsignedShort();
                for (int a = 0; a < attrs; a++) {
                    d.readUnsignedShort();
                    d.skipNBytes(d.readInt());
                }
                boolean isStatic = (access & 0x0008) != 0;
                if (!isStatic && (access & 0x1000) == 0) { // skip static and synthetic
                    out.add(kind + name);
                }
            }
        }
        return out;
    }
}
