package dev.m3de.core.dff;

import dev.m3de.core.math.Mat4;
import dev.m3de.core.rw.Chunk;
import dev.m3de.core.rw.In;
import dev.m3de.core.rw.Out;
import dev.m3de.core.rw.RwException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Um arquivo DFF aberto. */
public final class DffModel {
    /** Limite de caracteres de nome de peça aceito pelo GTA. */
    public static final int MAX_NAME = 23;

    public final List<Frame> frames = new ArrayList<>();
    public final List<Atomic> atomics = new ArrayList<>();

    private final Chunk.File file;
    private final Chunk clump;
    private final List<Attachment> lights = new ArrayList<>();
    private final List<Attachment> cameras = new ArrayList<>();

    /** Luz ou câmera: um Struct com o índice do frame seguido da seção em si. */
    private static final class Attachment {
        int frame;
        Chunk struct, body;
    }

    private DffModel(Chunk.File file) {
        this.file = file;
        this.clump = file.find(Chunk.CLUMP);
        if (clump == null) throw new RwException("O arquivo não contém um modelo (Clump).");
    }

    public static DffModel load(byte[] bytes) {
        Chunk.File file = Chunk.parseFile(bytes);
        for (Chunk root : file.roots) {
            if (root.containsType(Chunk.PLUGIN_AUTHOR_LOCK)) throw new ModelLockedException();
        }
        DffModel model = new DffModel(file);
        model.decode();
        return model;
    }

    private void decode() {
        Chunk frameList = clump.require(Chunk.FRAME_LIST);
        In in = new In(frameList.require(Chunk.STRUCT).data);
        int n = in.count(in.i32(), 56);
        List<Chunk> extensions = frameList.childrenOf(Chunk.EXTENSION);
        for (int i = 0; i < n; i++) {
            Frame f = new Frame(i < extensions.size() ? extensions.get(i)
                    : Chunk.container(Chunk.EXTENSION, clump.version));
            System.arraycopy(in.floats(9), 0, f.rotation, 0, 9);
            System.arraycopy(in.floats(3), 0, f.position, 0, 3);
            f.parent = in.i32();
            f.flags = in.i32();
            if (f.parent >= i) throw new RwException("Hierarquia de frames inválida");
            frames.add(f);
        }

        List<Geometry> geometries = new ArrayList<>();
        Chunk geometryList = clump.child(Chunk.GEOMETRY_LIST);
        if (geometryList == null) throw new RwException("DFF sem lista de geometrias (formato antigo demais).");
        for (Chunk g : geometryList.childrenOf(Chunk.GEOMETRY)) geometries.add(new Geometry(g));

        Attachment pending = null;
        for (Chunk c : clump.children) {
            if (c.type == Chunk.ATOMIC) {
                In a = new In(c.require(Chunk.STRUCT).data);
                Atomic atomic = new Atomic(c);
                atomic.frame = a.i32();
                int geometry = a.i32();
                atomic.flags = a.i32();
                atomic.unused = a.i32();
                if (atomic.frame < 0 || atomic.frame >= frames.size()
                        || geometry < 0 || geometry >= geometries.size()) {
                    throw new RwException("Atomic aponta para peça inexistente");
                }
                atomic.geometry = geometries.get(geometry);
                atomics.add(atomic);
            } else if (c.type == Chunk.STRUCT && c != clump.children.get(0)) {
                pending = new Attachment();
                pending.struct = c;
                pending.frame = new In(c.data).i32();
            } else if ((c.type == Chunk.LIGHT || c.type == Chunk.CAMERA) && pending != null) {
                pending.body = c;
                (c.type == Chunk.LIGHT ? lights : cameras).add(pending);
                pending = null;
            }
        }
    }

    /** Reconstrói as listas do Clump a partir do estado atual e devolve o arquivo. */
    public byte[] save() {
        int version = clump.version;

        Chunk frameList = clump.require(Chunk.FRAME_LIST);
        Out out = new Out();
        out.i32(frames.size());
        for (Frame f : frames) out.floats(f.rotation).floats(f.position).i32(f.parent).i32(f.flags);
        Chunk frameStruct = frameList.require(Chunk.STRUCT);
        frameStruct.data = out.toByteArray();
        frameList.children.clear();
        frameList.children.add(frameStruct);
        for (Frame f : frames) frameList.children.add(f.extension);

        Chunk geometryList = clump.require(Chunk.GEOMETRY_LIST);
        List<Geometry> geometries = geometries();
        Chunk geometryStruct = geometryList.require(Chunk.STRUCT);
        geometryStruct.data = new Out().i32(geometries.size()).toByteArray();
        geometryList.children.clear();
        geometryList.children.add(geometryStruct);
        for (Geometry g : geometries) geometryList.children.add(g.chunk);

        for (Atomic a : atomics) {
            a.chunk.require(Chunk.STRUCT).data = new Out().i32(a.frame)
                    .i32(geometries.indexOf(a.geometry)).i32(a.flags).i32(a.unused).toByteArray();
        }

        Chunk clumpStruct = clump.children.get(0);
        Out counts = new Out().i32(atomics.size());
        if (clumpStruct.data.length >= 12) counts.i32(lights.size()).i32(cameras.size());
        clumpStruct.data = counts.toByteArray();

        Chunk extension = clump.child(Chunk.EXTENSION);
        clump.children.clear();
        clump.children.add(clumpStruct);
        clump.children.add(frameList);
        clump.children.add(geometryList);
        for (Atomic a : atomics) clump.children.add(a.chunk);
        List<Attachment> attachments = new ArrayList<>(lights);
        attachments.addAll(cameras);
        for (Attachment at : attachments) {
            at.struct.data = new Out().i32(at.frame).toByteArray();
            clump.children.add(at.struct);
            clump.children.add(at.body);
        }
        clump.children.add(extension != null ? extension : Chunk.container(Chunk.EXTENSION, version));
        return file.toBytes();
    }

    /** Geometrias em uso, na ordem do arquivo. */
    public List<Geometry> geometries() {
        List<Geometry> list = new ArrayList<>();
        Chunk geometryList = clump.require(Chunk.GEOMETRY_LIST);
        Map<Chunk, Geometry> used = new HashMap<>();
        for (Atomic a : atomics) used.put(a.geometry.chunk, a.geometry);
        for (Chunk c : geometryList.childrenOf(Chunk.GEOMETRY)) {
            Geometry g = used.remove(c);
            if (g != null) list.add(g);
        }
        for (Atomic a : atomics) if (used.containsKey(a.geometry.chunk)) list.add(used.remove(a.geometry.chunk));
        return list;
    }

    public Atomic atomicAt(int frame) {
        for (Atomic a : atomics) if (a.frame == frame) return a;
        return null;
    }

    public List<Integer> childrenOf(int frame) {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) if (frames.get(i).parent == frame) list.add(i);
        return list;
    }

    public float[] worldMatrix(int frame) {
        float[] m = Mat4.identity();
        for (int i = frame; i >= 0; i = frames.get(i).parent) m = Mat4.mul(frames.get(i).localMatrix(), m);
        return m;
    }

    /**
     * Matriz que leva os vértices de uma peça para o mundo. Em malha com esqueleto os vértices
     * estão no espaço da pele; para mostrá-los na pose de repouso usa-se o primeiro osso:
     * matriz do osso no mundo vezes a inversa de repouso dele.
     */
    public float[] meshMatrix(Atomic atomic) {
        float[] world = worldMatrix(atomic.frame);
        float[] inverseBind = atomic.geometry.rootInverseBind();
        if (inverseBind == null) return world;
        int bone = rootBoneFrame();
        return bone < 0 ? world : Mat4.mul(worldMatrix(bone), inverseBind);
    }

    /** Frame do primeiro osso da hierarquia de animação (HAnim), ou -1. */
    private int rootBoneFrame() {
        int first = -1;
        for (Frame f : frames) {
            Chunk hanim = f.extension.child(Chunk.PLUGIN_HANIM);
            if (hanim == null || hanim.data.length < 24) continue;
            In in = new In(hanim.data);
            in.skip(4);
            in.skip(4);
            if (in.i32() > 0) {
                in.skip(8);
                first = in.i32();
                break;
            }
        }
        for (int i = 0; i < frames.size(); i++) {
            Chunk hanim = frames.get(i).extension.child(Chunk.PLUGIN_HANIM);
            if (hanim == null || hanim.data.length < 12) continue;
            In in = new In(hanim.data);
            in.skip(4);
            if (in.i32() == first) return i;
        }
        return -1;
    }

    public boolean isSkinned() {
        for (Atomic a : atomics) if (a.geometry.isSkinned()) return true;
        return false;
    }

    public String displayName(int frame) {
        String name = frames.get(frame).name();
        return name.isEmpty() ? "(sem nome " + frame + ")" : name;
    }

    // ---- edição da hierarquia ----

    public void rename(int frame, String name) {
        checkName(name);
        for (int i = 0; i < frames.size(); i++) {
            if (i != frame && frames.get(i).name().equalsIgnoreCase(name)) {
                throw new RwException("Já existe uma peça chamada " + name + ".");
            }
        }
        frames.get(frame).setName(name);
    }

    private static void checkName(String name) {
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw new RwException("O nome precisa ter de 1 a " + MAX_NAME + " caracteres.");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 32 || c > 126) throw new RwException("Use só letras sem acento, números e símbolos simples.");
        }
    }

    /** Gera um nome ainda não usado, respeitando o limite do jogo. */
    public String freeName(String base) {
        Set<String> used = new HashSet<>();
        for (Frame f : frames) used.add(f.name().toLowerCase(java.util.Locale.ROOT));
        if (base.isEmpty()) base = "peca";
        for (int n = 1; ; n++) {
            String suffix = n == 1 ? "" : "_" + n;
            String name = base.substring(0, Math.min(base.length(), MAX_NAME - suffix.length())) + suffix;
            if (!used.contains(name.toLowerCase(java.util.Locale.ROOT))) return name;
        }
    }

    /** Dá nome a frames sem nome e desfaz nomes repetidos. Devolve quantos foram corrigidos. */
    public int repairNames() {
        Set<String> seen = new HashSet<>();
        int fixed = 0;
        for (int i = 0; i < frames.size(); i++) {
            String name = frames.get(i).name();
            if (name.isEmpty() || !seen.add(name.toLowerCase(java.util.Locale.ROOT))) {
                String repaired = freeName(name.isEmpty() ? "frame" + i : name);
                frames.get(i).setName(repaired);
                seen.add(repaired.toLowerCase(java.util.Locale.ROOT));
                fixed++;
            }
        }
        return fixed;
    }

    public int addDummy(int parent, String name) {
        checkStructureEditable();
        Frame f = new Frame(Chunk.container(Chunk.EXTENSION, clump.version));
        f.parent = parent;
        if (parent >= 0) f.flags = frames.get(parent).flags;
        f.setName(freeName(name));
        frames.add(f);
        return frames.size() - 1;
    }

    private void checkStructureEditable() {
        if (isSkinned()) throw new RwException("Em modelos com esqueleto a hierarquia não pode ser alterada.");
    }

    private Set<Integer> subtree(int frame) {
        Set<Integer> set = new HashSet<>();
        set.add(frame);
        for (int i = frame + 1; i < frames.size(); i++) if (set.contains(frames.get(i).parent)) set.add(i);
        return set;
    }

    /** Remove o nó, seus filhos e as malhas presas a eles. */
    public void deleteFrame(int frame) {
        checkStructureEditable();
        if (frames.get(frame).parent < 0) throw new RwException("O nó raiz não pode ser apagado.");
        Set<Integer> doomed = subtree(frame);
        atomics.removeIf(a -> doomed.contains(a.frame));
        lights.removeIf(a -> doomed.contains(a.frame));
        cameras.removeIf(a -> doomed.contains(a.frame));
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) if (!doomed.contains(i)) order.add(i);
        reorder(order);
    }

    /** Reordena os frames segundo os índices antigos dados e corrige todas as referências. */
    private void reorder(List<Integer> order) {
        int[] remap = new int[frames.size()];
        java.util.Arrays.fill(remap, -1);
        for (int i = 0; i < order.size(); i++) remap[order.get(i)] = i;
        List<Frame> next = new ArrayList<>();
        for (int old : order) {
            Frame f = frames.get(old);
            if (f.parent >= 0) f.parent = remap[f.parent];
            next.add(f);
        }
        frames.clear();
        frames.addAll(next);
        for (Atomic a : atomics) a.frame = remap[a.frame];
        for (Attachment a : lights) a.frame = remap[a.frame];
        for (Attachment a : cameras) a.frame = remap[a.frame];
    }

    /** Troca o pai de um nó mantendo a posição dele no mundo. Devolve o novo índice. */
    public int reparent(int frame, int newParent) {
        checkStructureEditable();
        if (frames.get(frame).parent < 0) throw new RwException("O nó raiz não pode ser movido.");
        if (newParent < 0 || subtree(frame).contains(newParent)) {
            throw new RwException("Não dá para mover um nó para dentro dele mesmo.");
        }
        Frame moved = frames.get(frame);
        float[] world = worldMatrix(frame);
        moved.setLocalMatrix(Mat4.mul(Mat4.invertAffine(worldMatrix(newParent)), world));
        moved.parent = newParent;
        // o formato exige que cada pai venha antes dos filhos
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) if (frames.get(i).parent < 0) visit(i, order);
        int result = order.indexOf(frame);
        reorder(order);
        return result;
    }

    private void visit(int frame, List<Integer> order) {
        order.add(frame);
        for (int child : childrenOf(frame)) visit(child, order);
    }

    // ---- edição de malhas ----

    private Atomic requireAtomic(int frame) {
        Atomic a = atomicAt(frame);
        if (a == null) throw new RwException("Selecione uma peça com malha.");
        return a;
    }

    private Atomic addAtomic(Atomic source, int frame, Geometry geometry) {
        Atomic a = new Atomic(source.chunk.copy());
        a.frame = frame;
        a.geometry = geometry;
        a.flags = source.flags;
        a.unused = source.unused;
        atomics.add(a);
        return a;
    }

    private Geometry addGeometry(Chunk chunk) {
        clump.require(Chunk.GEOMETRY_LIST).children.add(chunk);
        return new Geometry(chunk);
    }

    private int siblingFrame(int frame, String name) {
        Frame source = frames.get(frame);
        int parent = source.parent < 0 ? frame : source.parent;
        int created = addDummy(parent, name);
        if (source.parent >= 0) frames.get(created).setLocalMatrix(source.localMatrix());
        return created;
    }

    /** Copia uma peça com malha. Devolve o frame novo. */
    public int duplicatePart(int frame) {
        checkStructureEditable();
        Atomic source = requireAtomic(frame);
        int created = siblingFrame(frame, frames.get(frame).name() + "_copia");
        addAtomic(source, created, addGeometry(source.geometry.chunk.copy()));
        return created;
    }

    /** Separa os triângulos marcados em uma peça nova. Devolve o frame novo. */
    public int detach(int frame, boolean[] selected, String name) {
        checkStructureEditable();
        Atomic source = requireAtomic(frame);
        Geometry g = source.geometry;
        if (selected.length != g.triangleCount()) throw new RwException("Seleção desatualizada.");
        int count = 0;
        for (boolean s : selected) if (s) count++;
        if (count == 0 || count == selected.length) {
            throw new RwException("Selecione parte das faces (nem nenhuma, nem todas).");
        }
        if (g.readOnlyReason() != null) throw new RwException(g.readOnlyReason());

        Chunk copy = g.chunk.copy();
        Chunk extension = copy.child(Chunk.EXTENSION);
        // efeitos de luz continuam só na peça original
        if (extension != null) extension.children.removeIf(c -> c.type == Chunk.PLUGIN_EFFECT_2DFX);
        Geometry extracted = addGeometry(copy);
        extracted.keep(selected);
        extracted.commitTopology();
        boolean[] rest = new boolean[selected.length];
        for (int i = 0; i < rest.length; i++) rest[i] = !selected[i];
        g.keep(rest);
        g.commitTopology();

        int created = siblingFrame(frame, name);
        addAtomic(source, created, extracted);
        return created;
    }

    public void deleteFaces(int frame, boolean[] selected) {
        Atomic a = requireAtomic(frame);
        Geometry g = a.geometry;
        if (g.readOnlyReason() != null) throw new RwException(g.readOnlyReason());
        if (g.isSkinned()) throw new RwException("Não dá para apagar faces de uma malha com esqueleto.");
        if (selected.length != g.triangleCount()) throw new RwException("Seleção desatualizada.");
        boolean[] keep = new boolean[selected.length];
        int left = 0;
        for (int i = 0; i < keep.length; i++) {
            keep[i] = !selected[i];
            if (keep[i]) left++;
        }
        if (left == 0) throw new RwException("Para remover tudo, apague a peça.");
        g.keep(keep);
        g.commitTopology();
    }

    /** Funde a malha de {@code from} na de {@code into} e remove a peça de origem. */
    public void attach(int into, int from) {
        checkStructureEditable();
        if (into == from) throw new RwException("Escolha duas peças diferentes.");
        Atomic target = requireAtomic(into), source = requireAtomic(from);
        if (target.geometry.readOnlyReason() != null || source.geometry.readOnlyReason() != null) {
            throw new RwException("Uma das peças não pode ser alterada.");
        }
        float[] toTarget = Mat4.mul(Mat4.invertAffine(worldMatrix(into)), worldMatrix(from));
        target.geometry.append(source.geometry, toTarget);
        target.geometry.commitTopology();
        atomics.remove(source);
    }

    /** Traz uma peça (com malha) de outro DFF para dentro deste. Devolve o frame novo. */
    public int importPart(DffModel other, int otherFrame, int parent) {
        checkStructureEditable();
        Atomic source = other.requireAtomic(otherFrame);
        if (source.geometry.isSkinned()) throw new RwException("Peças com esqueleto não podem ser importadas.");
        int created = addDummy(parent, other.displayName(otherFrame));
        frames.get(created).setLocalMatrix(other.frames.get(otherFrame).localMatrix());
        addAtomic(source, created, addGeometry(source.geometry.chunk.copy()));
        return created;
    }

    /** Substitui a malha de uma peça (usado na importação de OBJ). */
    public void replaceMesh(int frame, float[] positions, float[] normals, float[] uv,
                            int[] triangles, List<String> textureNames, int[] triangleMaterial) {
        Atomic a = requireAtomic(frame);
        Geometry g = a.geometry;
        if (g.readOnlyReason() != null) throw new RwException(g.readOnlyReason());
        if (g.isSkinned()) throw new RwException("Não dá para substituir a malha de um modelo com esqueleto.");
        if (positions.length / 3 > Geometry.MAX_VERTICES) throw new RwException("Malha com mais de 65535 vértices.");
        if (g.materials.isEmpty()) throw new RwException("A peça não tem material para usar como base.");

        List<Material> old = new ArrayList<>(g.materials);
        g.materials.clear();
        for (int m = 0; m < textureNames.size(); m++) {
            String tex = textureNames.get(m);
            Material match = null;
            for (Material candidate : old) {
                String name = candidate.textureName();
                if (match == null && name != null && name.equalsIgnoreCase(tex)) match = candidate;
            }
            Material material;
            if (match != null) {
                material = match.copy();
            } else {
                material = old.get(Math.min(m, old.size() - 1)).copy();
                material.setTextureName(tex);
            }
            g.materials.add(material);
        }

        g.positions = positions;
        g.triangles = triangles;
        g.triangleMaterial = triangleMaterial;
        int verts = positions.length / 3;
        if (g.normals != null) g.normals = normals;
        if (g.uvs.length == 0) {
            g.uvs = new float[][]{uv};
            g.flags |= Geometry.TEXTURED;
            g.flags = (g.flags & ~0x00FF0000) | (1 << 16);
        } else {
            for (int s = 0; s < g.uvs.length; s++) g.uvs[s] = uv.clone();
        }
        if (g.prelit != null) g.prelit = white(verts, g.prelit);
        if (g.night != null) g.night = white(verts, g.night);
        g.recompute();
        g.commitTopology();
    }

    /** Repete a primeira cor antiga em todos os vértices novos. */
    private static byte[] white(int verts, byte[] old) {
        byte[] out = new byte[verts * 4];
        for (int i = 0; i < out.length; i++) out[i] = old.length >= 4 ? old[i % 4] : (byte) 255;
        return out;
    }
}
