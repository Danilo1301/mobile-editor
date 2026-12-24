package dev.m3de.core.rw;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Leitor little-endian. */
public final class In {
    private final ByteBuffer buf;

    public In(byte[] bytes) {
        buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    public int position() { return buf.position(); }
    public void seek(int p) { buf.position(p); }
    public void skip(int n) { need(n); buf.position(buf.position() + n); }
    public int remaining() { return buf.remaining(); }
    public int u8() { need(1); return buf.get() & 0xFF; }
    public int u16() { need(2); return buf.getShort() & 0xFFFF; }
    public int i32() { need(4); return buf.getInt(); }
    public float f32() { need(4); return buf.getFloat(); }

    public byte[] bytes(int n) {
        need(n);
        byte[] b = new byte[n];
        buf.get(b);
        return b;
    }

    public float[] floats(int n) {
        need(n * 4L);
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = buf.getFloat();
        return f;
    }

    /** Lê um campo de texto de tamanho fixo, terminado em zero. */
    public String text(int n) {
        byte[] b = bytes(n);
        int len = 0;
        while (len < b.length && b[len] != 0) len++;
        return new String(b, 0, len, StandardCharsets.ISO_8859_1);
    }

    /** Valida uma contagem vinda do arquivo antes de alocar memória para ela. */
    public int count(int value, int bytesPerItem) {
        if (value < 0 || (long) value * bytesPerItem > remaining()) {
            throw new RwException("Contagem inválida no arquivo: " + value);
        }
        return value;
    }

    private void need(long n) {
        if (n < 0 || n > buf.remaining()) throw new RwException("Arquivo truncado ou corrompido");
    }
}
