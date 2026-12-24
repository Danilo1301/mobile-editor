package dev.m3de.core.txd;

import dev.m3de.core.rw.Chunk;
import dev.m3de.core.rw.In;
import dev.m3de.core.rw.Out;
import dev.m3de.core.rw.RwException;

import java.util.ArrayList;
import java.util.List;

/** Um dicionário de texturas (.txd). */
public final class TxdFile {
    private final Chunk.File file;
    private final Chunk dictionary;
    public final List<TxdTexture> textures = new ArrayList<>();

    private TxdFile(Chunk.File file) {
        this.file = file;
        this.dictionary = file.find(Chunk.TEXTURE_DICTIONARY);
        if (dictionary == null) throw new RwException("O arquivo não é um TXD.");
        for (Chunk c : dictionary.childrenOf(Chunk.TEXTURE_NATIVE)) textures.add(new TxdTexture(c));
    }

    public static TxdFile load(byte[] bytes) {
        return new TxdFile(Chunk.parseFile(bytes));
    }

    public byte[] save() {
        return file.toBytes();
    }

    public TxdTexture find(String name) {
        for (TxdTexture t : textures) if (t.name().equalsIgnoreCase(name)) return t;
        return null;
    }

    /** Substitui a textura com este nome ou adiciona uma nova. */
    public TxdTexture put(String name, byte[] rgba, int width, int height) {
        TxdTexture texture = find(name);
        if (texture != null) {
            texture.setImage(texture.name(), rgba, width, height);
            return texture;
        }
        Chunk chunk = Chunk.container(Chunk.TEXTURE_NATIVE, dictionary.version);
        chunk.children.add(Chunk.leaf(Chunk.STRUCT, dictionary.version, emptyHeader()));
        chunk.children.add(Chunk.container(Chunk.EXTENSION, dictionary.version));
        texture = new TxdTexture(chunk);
        texture.setImage(name, rgba, width, height);
        int at = 1 + textures.size();
        dictionary.children.add(Math.min(at, dictionary.children.size()), chunk);
        textures.add(texture);
        updateCount();
        return texture;
    }

    public void remove(TxdTexture texture) {
        dictionary.children.remove(texture.chunk);
        textures.remove(texture);
        updateCount();
    }

    private static byte[] emptyHeader() {
        Out out = new Out().i32(9).u8(6).u8(0x11).u16(0);
        out.text("", 32).text("", 32);
        out.i32(0x0200).i32(0).u16(4).u16(4).u8(16).u8(0).u8(4).u8(0);
        return out.toByteArray();
    }

    private void updateCount() {
        Chunk struct = dictionary.require(Chunk.STRUCT);
        In in = new In(struct.data);
        in.u16();
        int device = struct.data.length >= 4 ? in.u16() : 0;
        struct.data = new Out().u16(textures.size()).u16(device).toByteArray();
    }
}
