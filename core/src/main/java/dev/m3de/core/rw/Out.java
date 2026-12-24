package dev.m3de.core.rw;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Escritor little-endian. */
public final class Out {
    private byte[] b = new byte[256];
    private int n;

    public int size() { return n; }
    public byte[] toByteArray() { return Arrays.copyOf(b, n); }

    private void room(int extra) {
        if (n + extra > b.length) b = Arrays.copyOf(b, Math.max(b.length * 2, n + extra));
    }

    public Out u8(int v) { room(1); b[n++] = (byte) v; return this; }
    public Out u16(int v) { return u8(v).u8(v >>> 8); }
    public Out i32(int v) { return u16(v).u16(v >>> 16); }
    public Out f32(float v) { return i32(Float.floatToRawIntBits(v)); }

    public Out bytes(byte[] src) {
        room(src.length);
        System.arraycopy(src, 0, b, n, src.length);
        n += src.length;
        return this;
    }

    public Out floats(float[] src) {
        for (float f : src) f32(f);
        return this;
    }

    /** Campo de texto de tamanho fixo, sempre terminado em zero. */
    public Out text(String s, int length) {
        byte[] src = s.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < length; i++) u8(i < src.length && i < length - 1 ? src[i] : 0);
        return this;
    }

    public void patchI32(int at, int v) {
        for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >>> (8 * i));
    }
}
