// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.setup;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Decodes ZIP entry names the way archivers write them in practice.
 *
 * <p>Names flagged as UTF-8 are decoded as UTF-8 by {@link java.util.zip.ZipInputStream}
 * itself and never reach this class. Unflagged names should be CP437 by the
 * ZIP specification, which is what Windows tar.exe and the Explorer write for
 * names with accents, but macOS and Linux tools write UTF-8 without the flag.
 * So an unflagged name is read as UTF-8 when it is valid UTF-8, and as CP437
 * otherwise. Neither ever fails, so one odd name cannot stop an import.
 */
public final class ZipNames {
    /** CP437 code points for bytes 0x80 to 0xFF. */
    private static final String CP437_HIGH =
            "ÇüéâäàåçêëèïîìÄÅ"
            + "ÉæÆôöòûùÿÖÜ¢£¥₧ƒ"
            + "áíóúñÑªº¿⌐¬½¼¡«»"
            + "░▒▓│┤╡╢╖╕╣║╗╝╜╛┐"
            + "└┴┬├─┼╞╟╚╔╩╦╠═╬╧"
            + "╨╤╥╙╘╒╓╫╪┘┌█▄▌▐▀"
            + "αßΓπΣσµτΦΘΩδ∞φε∩"
            + "≡±≥≤⌠⌡÷≈°∙·√ⁿ²■ ";

    /** The charset to hand to {@link java.util.zip.ZipInputStream}. */
    public static final Charset CHARSET = new Charset("x-indigo-zip-names", null) {
        @Override public boolean contains(Charset other) { return false; }
        @Override public boolean canEncode() { return false; }
        @Override public CharsetDecoder newDecoder() { return new NameDecoder(this); }
        @Override public CharsetEncoder newEncoder() { throw new UnsupportedOperationException(); }
    };

    private ZipNames() {}

    /** An unflagged name: UTF-8 when it is valid UTF-8, CP437 otherwise. */
    public static String decode(byte[] name) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(name)).toString();
        } catch (CharacterCodingException notUtf8) {
            return cp437(name);
        }
    }

    static String cp437(byte[] name) {
        char[] out = new char[name.length];
        for (int i = 0; i < name.length; i++) {
            int value = name[i] & 0xFF;
            out[i] = value < 0x80 ? (char) value : CP437_HIGH.charAt(value - 0x80);
        }
        return new String(out);
    }

    /**
     * The ZIP reader decodes each name in one call, with the whole name as
     * input, so the decoder decides per name. Neither UTF-8 nor CP437 yields
     * more characters than bytes, which keeps the output buffer large enough.
     */
    private static final class NameDecoder extends CharsetDecoder {
        NameDecoder(Charset charset) {
            super(charset, 1f, 1f);
        }

        @Override
        protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
            if (!in.hasRemaining()) return CoderResult.UNDERFLOW;
            if (out.remaining() < in.remaining()) return CoderResult.OVERFLOW;
            byte[] name = new byte[in.remaining()];
            in.get(name);
            out.put(ZipNames.decode(name));
            return CoderResult.UNDERFLOW;
        }
    }
}
