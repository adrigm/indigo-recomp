// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.setup;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reader and writer for the subset of Ruby Marshal 4.8 used by RGSS script
 * bundles: nil, booleans, integers, floats, symbols, strings with instance
 * variables, arrays and hashes, including symbol and object links.
 *
 * <p>The writer follows Ruby's {@code Marshal.dump}: loading a stream and
 * writing it again yields the same bytes. Any other Ruby type is rejected,
 * because an RGSS bundle never needs one.
 */
public final class RubyMarshal {
    private RubyMarshal() {}

    public static final class FormatException extends Exception {
        FormatException(String message) { super(message); }
    }

    /** A Ruby Symbol. Symbols compare by name and encoding. */
    public static final class Sym {
        public final byte[] name;
        /** Instance variables written after the symbol (its encoding), or empty. */
        public final List<Object[]> ivars;

        public Sym(byte[] name, List<Object[]> ivars) {
            this.name = name;
            this.ivars = ivars;
        }

        public static Sym of(String ascii) {
            return new Sym(ascii.getBytes(java.nio.charset.StandardCharsets.US_ASCII), new ArrayList<>());
        }

        String key() {
            return new String(name, java.nio.charset.StandardCharsets.ISO_8859_1)
                    + "\u0000" + ivars.size();
        }

        @Override public String toString() { return ":" + new String(name, java.nio.charset.StandardCharsets.UTF_8); }
    }

    /** A Ruby String: raw bytes plus its instance variables, usually the encoding. */
    public static final class Str {
        public byte[] bytes;
        public final List<Object[]> ivars;

        public Str(byte[] bytes, List<Object[]> ivars) {
            this.bytes = bytes;
            this.ivars = ivars;
        }

        /** A binary (ASCII-8BIT) string, as Zlib returns. */
        public static Str binary(byte[] bytes) { return new Str(bytes, new ArrayList<>()); }

        public String utf8() { return new String(bytes, java.nio.charset.StandardCharsets.UTF_8); }

        public boolean is(String value) {
            return Arrays.equals(bytes, value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        @Override public String toString() { return utf8(); }
    }

    /** A Ruby Array, compared by identity like the Ruby object. */
    public static final class RArray extends ArrayList<Object> {
        public RArray() { super(); }
        public RArray(List<Object> items) { super(items); }
        @Override public boolean equals(Object other) { return this == other; }
        @Override public int hashCode() { return System.identityHashCode(this); }
    }

    /** A Ruby Hash: ordered key/value pairs and an optional default. */
    public static final class RHash {
        public final List<Object[]> pairs = new ArrayList<>();
        public boolean hasDefault;
        public Object defaultValue;
    }

    /** A Float, kept as Ruby wrote it so that the bytes survive a round trip. */
    public static final class RFloat {
        public final byte[] text;
        RFloat(byte[] text) { this.text = text; }
    }

    /** An Integer that Ruby wrote as a Bignum. */
    public static final class RBignum {
        public final BigInteger value;
        RBignum(BigInteger value) { this.value = value; }
    }

    // ---------------------------------------------------------------- reading

    public static Object load(byte[] data) throws FormatException {
        Reader reader = new Reader(data);
        if (data.length < 2 || data[0] != 4 || data[1] != 8)
            throw new FormatException("Not a Marshal 4.8 stream.");
        reader.position = 2;
        Object value = reader.object();
        if (reader.position != data.length)
            throw new FormatException("Trailing bytes after the Marshal stream.");
        return value;
    }

    private static final class Reader {
        final byte[] data;
        int position;
        final List<Sym> symbols = new ArrayList<>();
        final List<Object> objects = new ArrayList<>();

        Reader(byte[] data) { this.data = data; }

        int byteValue() throws FormatException {
            if (position >= data.length) throw new FormatException("Truncated Marshal stream.");
            return data[position++] & 0xff;
        }

        long longValue() throws FormatException {
            int c = (byte) byteValue();
            if (c == 0) return 0;
            if (c >= 5) return c - 5;
            if (c <= -5) return c + 5;
            if (c > 0) {
                long x = 0;
                for (int i = 0; i < c; i++) x |= (long) byteValue() << (8 * i);
                return x;
            }
            int n = -c;
            long x = -1;
            for (int i = 0; i < n; i++) {
                x &= ~(0xffL << (8 * i));
                x |= (long) byteValue() << (8 * i);
            }
            return x;
        }

        byte[] bytes() throws FormatException {
            long length = longValue();
            if (length < 0 || length > data.length - position)
                throw new FormatException("Invalid byte length.");
            byte[] out = Arrays.copyOfRange(data, position, position + (int) length);
            position += (int) length;
            return out;
        }

        Sym symbol() throws FormatException {
            int type = byteValue();
            if (type == ';') {
                long index = longValue();
                if (index < 0 || index >= symbols.size()) throw new FormatException("Bad symbol link.");
                return symbols.get((int) index);
            }
            if (type == ':') return symbolBody(false);
            if (type == 'I' && byteValue() == ':') return symbolBody(true);
            throw new FormatException("Expected a symbol.");
        }

        Sym symbolBody(boolean withIvars) throws FormatException {
            byte[] name = bytes();
            List<Object[]> ivars = new ArrayList<>();
            Sym sym = new Sym(name, ivars);
            symbols.add(sym);
            if (withIvars) readIvars(ivars);
            return sym;
        }

        void readIvars(List<Object[]> into) throws FormatException {
            long count = longValue();
            if (count < 0 || count > 64) throw new FormatException("Unexpected instance variables.");
            for (long i = 0; i < count; i++) into.add(new Object[]{symbol(), object()});
        }

        Object object() throws FormatException {
            int type = byteValue();
            switch (type) {
                case '0': return null;
                case 'T': return Boolean.TRUE;
                case 'F': return Boolean.FALSE;
                case 'i': return longValue();
                case ':': return symbolBody(false);
                case ';': {
                    position--;
                    return symbol();
                }
                case '@': {
                    long index = longValue();
                    if (index < 0 || index >= objects.size()) throw new FormatException("Bad object link.");
                    return objects.get((int) index);
                }
                case 'I': {
                    int inner = byteValue();
                    if (inner == ':') return symbolBody(true);
                    if (inner != '"') throw new FormatException("Unsupported instance variables on type " + (char) inner);
                    Str str = new Str(bytes(), new ArrayList<>());
                    objects.add(str);
                    readIvars(str.ivars);
                    return str;
                }
                case '"': {
                    Str str = new Str(bytes(), new ArrayList<>());
                    objects.add(str);
                    return str;
                }
                case 'f': {
                    RFloat value = new RFloat(bytes());
                    objects.add(value);
                    return value;
                }
                case 'l': {
                    int sign = byteValue();
                    long words = longValue();
                    if (words < 0 || words * 2 > data.length - position) throw new FormatException("Bad bignum.");
                    byte[] little = Arrays.copyOfRange(data, position, position + (int) words * 2);
                    position += (int) words * 2;
                    byte[] big = new byte[little.length + 1];
                    for (int i = 0; i < little.length; i++) big[big.length - 1 - i] = little[i];
                    BigInteger magnitude = new BigInteger(big);
                    RBignum value = new RBignum(sign == '-' ? magnitude.negate() : magnitude);
                    objects.add(value);
                    return value;
                }
                case '[': {
                    long length = longValue();
                    if (length < 0 || length > data.length) throw new FormatException("Bad array length.");
                    RArray array = new RArray();
                    objects.add(array);
                    for (long i = 0; i < length; i++) array.add(object());
                    return array;
                }
                case '{':
                case '}': {
                    long length = longValue();
                    if (length < 0 || length > data.length) throw new FormatException("Bad hash length.");
                    RHash hash = new RHash();
                    objects.add(hash);
                    for (long i = 0; i < length; i++) hash.pairs.add(new Object[]{object(), object()});
                    if (type == '}') {
                        hash.hasDefault = true;
                        hash.defaultValue = object();
                    }
                    return hash;
                }
                default:
                    throw new FormatException("Unsupported Marshal type '" + (char) type + "'.");
            }
        }
    }

    // ---------------------------------------------------------------- writing

    public static byte[] dump(Object value) throws FormatException {
        Writer writer = new Writer();
        writer.out.write(4);
        writer.out.write(8);
        writer.object(value);
        return writer.out.toByteArray();
    }

    private static final class Writer {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final Map<String, Integer> symbols = new java.util.HashMap<>();
        final Map<Object, Integer> objects = new IdentityHashMap<>();

        void longValue(long x) throws FormatException {
            if (x < -0x40000000L || x > 0x3fffffffL) throw new FormatException("Integer outside Fixnum range.");
            if (x == 0) { out.write(0); return; }
            if (x > 0 && x < 123) { out.write((int) (x + 5)); return; }
            if (x < 0 && x > -124) { out.write((int) ((x - 5) & 0xff)); return; }
            byte[] buffer = new byte[4];
            int i;
            for (i = 0; i < 4; i++) {
                buffer[i] = (byte) (x & 0xff);
                x >>= 8;
                if (x == 0) { i++; out.write(i); break; }
                if (x == -1) { i++; out.write(-i & 0xff); break; }
            }
            out.write(buffer, 0, i);
        }

        void bytes(byte[] value) throws FormatException {
            longValue(value.length);
            out.write(value, 0, value.length);
        }

        void symbol(Sym sym) throws FormatException {
            Integer index = symbols.get(sym.key());
            if (index != null) {
                out.write(';');
                longValue(index);
                return;
            }
            if (!sym.ivars.isEmpty()) out.write('I');
            out.write(':');
            bytes(sym.name);
            symbols.put(sym.key(), symbols.size());
            if (!sym.ivars.isEmpty()) ivars(sym.ivars);
        }

        void ivars(List<Object[]> ivars) throws FormatException {
            longValue(ivars.size());
            for (Object[] pair : ivars) {
                symbol((Sym) pair[0]);
                object(pair[1]);
            }
        }

        boolean linked(Object value) throws FormatException {
            Integer index = objects.get(value);
            if (index == null) {
                objects.put(value, objects.size());
                return false;
            }
            out.write('@');
            longValue(index);
            return true;
        }

        void object(Object value) throws FormatException {
            if (value == null) { out.write('0'); return; }
            if (value instanceof Boolean) { out.write((Boolean) value ? 'T' : 'F'); return; }
            if (value instanceof Long || value instanceof Integer) {
                out.write('i');
                longValue(((Number) value).longValue());
                return;
            }
            if (value instanceof Sym) { symbol((Sym) value); return; }
            if (linked(value)) return;
            if (value instanceof Str) {
                Str str = (Str) value;
                if (!str.ivars.isEmpty()) out.write('I');
                out.write('"');
                bytes(str.bytes);
                if (!str.ivars.isEmpty()) ivars(str.ivars);
            } else if (value instanceof RFloat) {
                out.write('f');
                bytes(((RFloat) value).text);
            } else if (value instanceof RBignum) {
                BigInteger number = ((RBignum) value).value;
                out.write('l');
                out.write(number.signum() < 0 ? '-' : '+');
                byte[] big = number.abs().toByteArray();
                int start = big.length > 1 && big[0] == 0 ? 1 : 0;
                int length = big.length - start;
                int words = (length + 1) / 2;
                longValue(words);
                for (int i = 0; i < words * 2; i++) {
                    int source = big.length - 1 - i;
                    out.write(source >= start ? big[source] & 0xff : 0);
                }
            } else if (value instanceof RArray) {
                RArray array = (RArray) value;
                out.write('[');
                longValue(array.size());
                for (Object item : array) object(item);
            } else if (value instanceof RHash) {
                RHash hash = (RHash) value;
                out.write(hash.hasDefault ? '}' : '{');
                longValue(hash.pairs.size());
                for (Object[] pair : hash.pairs) {
                    object(pair[0]);
                    object(pair[1]);
                }
                if (hash.hasDefault) object(hash.defaultValue);
            } else {
                throw new FormatException("Cannot write " + value.getClass().getSimpleName());
            }
        }
    }
}
