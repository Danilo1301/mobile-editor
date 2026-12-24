package dev.m3de.core.dff;

import dev.m3de.core.math.Mat4;
import dev.m3de.core.rw.Chunk;

import java.nio.charset.StandardCharsets;

/** Um nó da hierarquia (peça ou dummy). */
public final class Frame {
    /** Matriz 3x3: direita, cima, frente (9 floats). */
    public final float[] rotation = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    public final float[] position = new float[3];
    public int parent = -1;
    int flags;
    Chunk extension;

    Frame(Chunk extension) {
        this.extension = extension;
    }

    public String name() {
        Chunk c = extension.child(Chunk.PLUGIN_FRAME_NAME);
        if (c == null) return "";
        int len = 0;
        while (len < c.data.length && c.data[len] != 0) len++;
        return new String(c.data, 0, len, StandardCharsets.ISO_8859_1);
    }

    void setName(String name) {
        byte[] data = name.getBytes(StandardCharsets.ISO_8859_1);
        Chunk c = extension.child(Chunk.PLUGIN_FRAME_NAME);
        if (c == null) {
            extension.children.add(Chunk.leaf(Chunk.PLUGIN_FRAME_NAME, extension.version, data));
        } else {
            c.data = data;
        }
    }

    public boolean hasBoneData() {
        return extension.child(Chunk.PLUGIN_HANIM) != null;
    }

    public float[] localMatrix() {
        float[] m = Mat4.identity();
        for (int c = 0; c < 3; c++) System.arraycopy(rotation, c * 3, m, c * 4, 3);
        System.arraycopy(position, 0, m, 12, 3);
        return m;
    }

    public void setLocalMatrix(float[] m) {
        for (int c = 0; c < 3; c++) System.arraycopy(m, c * 4, rotation, c * 3, 3);
        System.arraycopy(m, 12, position, 0, 3);
    }
}
