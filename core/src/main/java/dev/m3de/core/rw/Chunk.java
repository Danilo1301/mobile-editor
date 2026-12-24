package dev.m3de.core.rw;

import java.util.ArrayList;
import java.util.List;

/**
 * Nó da árvore de seções de um arquivo RenderWare (DFF/TXD).
 *
 * A árvore é "sem perdas": tudo que o editor não altera é gravado de volta byte a byte,
 * inclusive plugins desconhecidos, colisão embutida e o preenchimento no fim do arquivo.
 */
public final class Chunk {
    public static final int STRUCT = 0x01;
    public static final int STRING = 0x02;
    public static final int EXTENSION = 0x03;
    public static final int CAMERA = 0x05;
    public static final int TEXTURE = 0x06;
    public static final int MATERIAL = 0x07;
    public static final int MATERIAL_LIST = 0x08;
    public static final int FRAME_LIST = 0x0E;
    public static final int GEOMETRY = 0x0F;
    public static final int CLUMP = 0x10;
    public static final int LIGHT = 0x12;
    public static final int ATOMIC = 0x14;
    public static final int TEXTURE_NATIVE = 0x15;
    public static final int TEXTURE_DICTIONARY = 0x16;
    public static final int GEOMETRY_LIST = 0x1A;

    public static final int PLUGIN_SKIN = 0x116;
    public static final int PLUGIN_HANIM = 0x11E;
    public static final int PLUGIN_BINMESH = 0x50E;
    public static final int PLUGIN_EFFECT_2DFX = 0x0253F2F8;
    public static final int PLUGIN_NIGHT_COLORS = 0x0253F2F9;
    public static final int PLUGIN_FRAME_NAME = 0x0253F2FE;
    /** Marca gravada em DFFs que o autor travou contra edição (o ZModeler se recusa a abri-los). */
    public static final int PLUGIN_AUTHOR_LOCK = 0xF21E;

    private static final int MAX_DEPTH = 16;

    public int type;
    public int version;
    /** Conteúdo de uma seção folha; null em contêineres. */
    public byte[] data;
    /** Filhos de um contêiner; null em folhas. */
    public List<Chunk> children;
    /** Bytes que sobram dentro de um contêiner depois do último filho. */
    public byte[] tail = new byte[0];

    public static Chunk leaf(int type, int version, byte[] data) {
        Chunk c = new Chunk();
        c.type = type;
        c.version = version;
        c.data = data;
        return c;
    }

    public static Chunk container(int type, int version) {
        Chunk c = new Chunk();
        c.type = type;
        c.version = version;
        c.children = new ArrayList<>();
        return c;
    }

    private static boolean isContainer(int type) {
        switch (type) {
            case EXTENSION: case CAMERA: case TEXTURE: case MATERIAL: case MATERIAL_LIST:
            case FRAME_LIST: case GEOMETRY: case CLUMP: case LIGHT: case ATOMIC:
            case TEXTURE_NATIVE: case TEXTURE_DICTIONARY: case GEOMETRY_LIST:
                return true;
            default:
                return false;
        }
    }

    /** Resultado de {@link #parseFile}: as seções de topo e o que sobrou depois delas. */
    public static final class File {
        public final List<Chunk> roots = new ArrayList<>();
        public byte[] trailing = new byte[0];

        public Chunk find(int type) {
            for (Chunk c : roots) if (c.type == type) return c;
            return null;
        }

        public byte[] toBytes() {
            Out out = new Out();
            for (Chunk c : roots) c.write(out);
            out.bytes(trailing);
            return out.toByteArray();
        }
    }

    public static File parseFile(byte[] bytes) {
        File file = new File();
        In in = new In(bytes);
        while (in.remaining() >= 12) {
            int mark = in.position();
            int type = in.i32();
            int size = in.i32();
            if (type == 0 || size < 0 || size > in.remaining() - 4) {
                in.seek(mark);
                break;
            }
            in.seek(mark);
            file.roots.add(read(in, false, 0));
        }
        file.trailing = in.bytes(in.remaining());
        if (file.roots.isEmpty()) throw new RwException("Arquivo não parece ser RenderWare");
        return file;
    }

    private static Chunk read(In in, boolean insideExtension, int depth) {
        Chunk c = new Chunk();
        c.type = in.i32();
        int size = in.i32();
        c.version = in.i32();
        if (size < 0 || size > in.remaining()) {
            throw new RwException("Seção 0x" + Integer.toHexString(c.type) + " com tamanho inválido");
        }
        // Dentro de Extension cada filho é um plugin opaco.
        if (insideExtension || !isContainer(c.type) || depth >= MAX_DEPTH) {
            c.data = in.bytes(size);
            return c;
        }
        int end = in.position() + size;
        c.children = new ArrayList<>();
        while (end - in.position() >= 12) {
            int mark = in.position();
            in.i32();
            int childSize = in.i32();
            in.seek(mark);
            if (childSize < 0 || childSize > end - mark - 12) break;
            c.children.add(read(in, c.type == EXTENSION, depth + 1));
        }
        c.tail = in.bytes(end - in.position());
        return c;
    }

    public void write(Out out) {
        out.i32(type);
        int sizeAt = out.size();
        out.i32(0);
        out.i32(version);
        if (children == null) {
            out.bytes(data);
        } else {
            for (Chunk child : children) child.write(out);
            out.bytes(tail);
        }
        out.patchI32(sizeAt, out.size() - sizeAt - 8);
    }

    public Chunk child(int childType) {
        if (children != null) for (Chunk c : children) if (c.type == childType) return c;
        return null;
    }

    public List<Chunk> childrenOf(int childType) {
        List<Chunk> list = new ArrayList<>();
        if (children != null) for (Chunk c : children) if (c.type == childType) list.add(c);
        return list;
    }

    public Chunk require(int childType) {
        Chunk c = child(childType);
        if (c == null) throw new RwException("Falta a seção 0x" + Integer.toHexString(childType)
                + " dentro de 0x" + Integer.toHexString(type));
        return c;
    }

    /** Procura um plugin dentro da Extension desta seção. */
    public Chunk plugin(int pluginType) {
        Chunk ext = child(EXTENSION);
        return ext == null ? null : ext.child(pluginType);
    }

    public boolean containsType(int wanted) {
        if (type == wanted) return true;
        if (children != null) for (Chunk c : children) if (c.containsType(wanted)) return true;
        return false;
    }

    public Chunk copy() {
        Chunk c = new Chunk();
        c.type = type;
        c.version = version;
        c.tail = tail.clone();
        if (data != null) c.data = data.clone();
        if (children != null) {
            c.children = new ArrayList<>();
            for (Chunk child : children) c.children.add(child.copy());
        }
        return c;
    }

    /** Converte o carimbo de versão do cabeçalho para o número de versão do RenderWare (ex.: 0x36003). */
    public static int rwVersion(int stamp) {
        if ((stamp & 0xFFFF0000) != 0) {
            return ((stamp >>> 14 & 0x3FF00) + 0x30000) | (stamp >>> 16 & 0x3F);
        }
        return stamp << 8;
    }
}
