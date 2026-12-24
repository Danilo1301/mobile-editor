package dev.m3de.core.dff;

import dev.m3de.core.rw.Chunk;
import dev.m3de.core.rw.In;
import dev.m3de.core.rw.Out;

import java.nio.charset.StandardCharsets;

/** Material de uma geometria. As alterações são escritas direto na árvore de seções. */
public final class Material {
    private static final int TEXTURED_AT = 12;
    private static final int SURFACE_AT = 16;

    final Chunk chunk;

    Material(Chunk chunk) {
        this.chunk = chunk;
    }

    private byte[] struct() {
        return chunk.require(Chunk.STRUCT).data;
    }

    /** Cor como {r, g, b, a}, de 0 a 255. */
    public int[] color() {
        byte[] d = struct();
        return new int[]{d[4] & 0xFF, d[5] & 0xFF, d[6] & 0xFF, d[7] & 0xFF};
    }

    public void setColor(int r, int g, int b, int a) {
        byte[] d = struct();
        d[4] = (byte) r;
        d[5] = (byte) g;
        d[6] = (byte) b;
        d[7] = (byte) a;
    }

    /** {ambiente, especular, difusa} ou null em versões antigas que não guardam esses valores aqui. */
    public float[] surface() {
        byte[] d = struct();
        if (d.length < SURFACE_AT + 12) return null;
        In in = new In(d);
        in.seek(SURFACE_AT);
        return in.floats(3);
    }

    public void setSurface(float ambient, float specular, float diffuse) {
        byte[] d = struct();
        if (d.length < SURFACE_AT + 12) return;
        byte[] v = new Out().f32(ambient).f32(specular).f32(diffuse).toByteArray();
        System.arraycopy(v, 0, d, SURFACE_AT, v.length);
    }

    /** Nome da textura usada, ou null. */
    public String textureName() {
        Chunk tex = chunk.child(Chunk.TEXTURE);
        if (tex == null) return null;
        Chunk name = tex.child(Chunk.STRING);
        return name == null ? null : new In(name.data).text(name.data.length);
    }

    public void setTextureName(String name) {
        Chunk tex = chunk.child(Chunk.TEXTURE);
        if (name == null || name.isEmpty()) {
            if (tex != null) chunk.children.remove(tex);
            setTextured(false);
            return;
        }
        if (tex == null) {
            tex = Chunk.container(Chunk.TEXTURE, chunk.version);
            // filtro linear com mipmap linear, repetição em U e V
            tex.children.add(Chunk.leaf(Chunk.STRUCT, chunk.version, new Out().i32(0x1106).toByteArray()));
            tex.children.add(Chunk.leaf(Chunk.STRING, chunk.version, paddedText(name)));
            tex.children.add(Chunk.leaf(Chunk.STRING, chunk.version, paddedText("")));
            tex.children.add(Chunk.container(Chunk.EXTENSION, chunk.version));
            chunk.children.add(1, tex);
        } else {
            tex.require(Chunk.STRING).data = paddedText(name);
        }
        setTextured(true);
    }

    private void setTextured(boolean textured) {
        struct()[TEXTURED_AT] = (byte) (textured ? 1 : 0);
    }

    private static byte[] paddedText(String s) {
        byte[] src = s.getBytes(StandardCharsets.ISO_8859_1);
        byte[] out = new byte[(src.length / 4 + 1) * 4];
        System.arraycopy(src, 0, out, 0, src.length);
        return out;
    }

    Material copy() {
        return new Material(chunk.copy());
    }

    boolean sameAs(Material other) {
        Out a = new Out(), b = new Out();
        chunk.write(a);
        other.chunk.write(b);
        return java.util.Arrays.equals(a.toByteArray(), b.toByteArray());
    }
}
