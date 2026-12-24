package dev.m3de.core.dff;

import dev.m3de.core.math.Mat4;
import dev.m3de.core.rw.Chunk;
import dev.m3de.core.rw.In;
import dev.m3de.core.rw.Out;
import dev.m3de.core.rw.RwException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Malha de uma peça. Os vetores públicos são a cópia de trabalho; depois de alterá-los,
 * chame {@link #commit()} (ou {@link #commitTopology()} se triângulos/vértices mudaram).
 */
public final class Geometry {
    static final int TRISTRIP = 0x01, POSITIONS = 0x02, TEXTURED = 0x04, PRELIT = 0x08,
            NORMALS = 0x10, TEXTURED2 = 0x80, NATIVE = 0x01000000;
    public static final int MAX_VERTICES = 65535;

    final Chunk chunk;
    int flags;
    private float[] surfaceProps;
    private float[] sphere = new float[4];
    private int hasPositions, hasNormals;

    public float[] positions = new float[0];
    public float[] normals;
    public float[][] uvs = new float[0][];
    public byte[] prelit;
    public byte[] night;
    /** Três índices por triângulo. */
    public int[] triangles = new int[0];
    public int[] triangleMaterial = new int[0];
    public final List<Material> materials = new ArrayList<>();

    private String readOnlyReason;

    Geometry(Chunk chunk) {
        this.chunk = chunk;
        decode();
    }

    public int vertexCount() { return positions.length / 3; }
    public int triangleCount() { return triangles.length / 3; }
    public boolean isSkinned() { return chunk.plugin(Chunk.PLUGIN_SKIN) != null; }
    /** Inversa de repouso do primeiro osso (índice 0 da pele), ou null se não há esqueleto. */
    float[] rootInverseBind() {
        Chunk skin = chunk.plugin(Chunk.PLUGIN_SKIN);
        if (skin == null || skin.data.length < 4) return null;
        In in = new In(skin.data);
        int bones = in.u8(), used = in.u8();
        in.skip(2);
        // índices dos ossos usados, depois 4 índices e 4 pesos por vértice
        long at = 4L + used + (long) vertexCount() * 20 + (used == 0 ? 4 : 0);
        if (bones == 0 || at + 64 > skin.data.length) return null;
        in.seek((int) at);
        float[] m = in.floats(16);
        m[3] = m[7] = m[11] = 0;
        m[15] = 1;
        return m;
    }

    /** Motivo pelo qual a malha não pode ser alterada (materiais continuam editáveis), ou null. */
    public String readOnlyReason() { return readOnlyReason; }

    private void decode() {
        Chunk struct = chunk.require(Chunk.STRUCT);
        In in = new In(struct.data);
        flags = in.i32();
        int numTris = in.i32();
        int numVerts = in.i32();
        int numMorphs = in.i32();
        if (Chunk.rwVersion(struct.version) < 0x34000) surfaceProps = in.floats(3);
        decodeMaterials();

        if ((flags & NATIVE) != 0) {
            readOnlyReason = "Geometria em formato nativo de console/celular (não é o DFF de PC).";
            return;
        }
        in.count(numVerts, 1);
        in.count(numTris, 8);
        if ((flags & PRELIT) != 0) prelit = in.bytes(in.count(numVerts, 4) * 4);
        int sets = (flags >>> 16) & 0xFF;
        if (sets == 0) sets = (flags & TEXTURED2) != 0 ? 2 : (flags & TEXTURED) != 0 ? 1 : 0;
        uvs = new float[sets][];
        for (int s = 0; s < sets; s++) uvs[s] = in.floats(numVerts * 2);

        triangles = new int[numTris * 3];
        triangleMaterial = new int[numTris];
        for (int t = 0; t < numTris; t++) {
            int b = in.u16(), a = in.u16(), mat = in.u16(), c = in.u16();
            if (a >= numVerts || b >= numVerts || c >= numVerts) throw new RwException("Triângulo fora da malha");
            triangles[t * 3] = a;
            triangles[t * 3 + 1] = b;
            triangles[t * 3 + 2] = c;
            triangleMaterial[t] = mat;
        }

        if (numMorphs != 1) {
            readOnlyReason = "Geometria com vários alvos de morph.";
        }
        if (numMorphs > 0) {
            sphere = in.floats(4);
            hasPositions = in.i32();
            hasNormals = in.i32();
            if (hasPositions != 0) positions = in.floats(numVerts * 3);
            if (hasNormals != 0) normals = in.floats(numVerts * 3);
        }
        if (positions.length != numVerts * 3) {
            positions = new float[numVerts * 3];
            readOnlyReason = "Geometria sem posições de vértice.";
        }
        Chunk nightChunk = chunk.plugin(Chunk.PLUGIN_NIGHT_COLORS);
        if (nightChunk != null && nightChunk.data.length >= 4 + numVerts * 4
                && new In(nightChunk.data).i32() != 0) {
            night = Arrays.copyOfRange(nightChunk.data, 4, 4 + numVerts * 4);
        }
    }

    private void decodeMaterials() {
        Chunk list = chunk.require(Chunk.MATERIAL_LIST);
        In in = new In(list.require(Chunk.STRUCT).data);
        int n = in.count(in.i32(), 4);
        List<Chunk> own = list.childrenOf(Chunk.MATERIAL);
        int next = 0;
        for (int i = 0; i < n; i++) {
            int ref = in.i32();
            if (ref < 0) {
                if (next >= own.size()) throw new RwException("Lista de materiais incompleta");
                materials.add(new Material(own.get(next++)));
            } else {
                if (ref >= materials.size()) throw new RwException("Referência de material inválida");
                materials.add(materials.get(ref));
            }
        }
    }

    /** Regrava vértices, UVs e triângulos sem mudar quantidades nem a divisão por material. */
    public void commit() {
        checkEditable();
        encodeStruct();
        if (night != null) {
            Chunk c = chunk.plugin(Chunk.PLUGIN_NIGHT_COLORS);
            int magic = new In(c.data).i32();
            c.data = new Out().i32(magic).bytes(night).toByteArray();
        }
    }

    /** Regrava tudo que depende da topologia, inclusive a divisão por material (BinMesh). */
    public void commitTopology() {
        checkEditable();
        if (isSkinned()) throw new RwException("Não dá para mudar a topologia de uma malha com esqueleto.");
        if (vertexCount() > MAX_VERTICES) throw new RwException("A peça passaria de 65535 vértices.");
        flags &= ~TRISTRIP;
        encodeMaterials();
        commit();
        encodeBinMesh();
    }

    private void checkEditable() {
        if (readOnlyReason != null) throw new RwException(readOnlyReason);
    }

    private void encodeStruct() {
        Chunk struct = chunk.require(Chunk.STRUCT);
        Out out = new Out();
        out.i32(flags).i32(triangleCount()).i32(vertexCount()).i32(1);
        if (surfaceProps != null) out.floats(surfaceProps);
        if ((flags & PRELIT) != 0) out.bytes(prelit);
        for (float[] set : uvs) out.floats(set);
        for (int t = 0; t < triangleCount(); t++) {
            out.u16(triangles[t * 3 + 1]).u16(triangles[t * 3])
                    .u16(triangleMaterial[t]).u16(triangles[t * 3 + 2]);
        }
        out.floats(sphere);
        out.i32(hasPositions).i32(hasNormals);
        if (hasPositions != 0) out.floats(positions);
        if (hasNormals != 0) out.floats(normals);
        struct.data = out.toByteArray();
    }

    private void encodeMaterials() {
        Chunk list = chunk.require(Chunk.MATERIAL_LIST);
        Out index = new Out();
        index.i32(materials.size());
        List<Chunk> own = new ArrayList<>();
        for (int i = 0; i < materials.size(); i++) {
            int first = materials.indexOf(materials.get(i));
            index.i32(first == i ? -1 : first);
            if (first == i) own.add(materials.get(i).chunk);
        }
        Chunk struct = list.require(Chunk.STRUCT);
        struct.data = index.toByteArray();
        list.children.clear();
        list.children.add(struct);
        list.children.addAll(own);
    }

    private void encodeBinMesh() {
        Chunk ext = chunk.child(Chunk.EXTENSION);
        if (ext == null) {
            ext = Chunk.container(Chunk.EXTENSION, chunk.version);
            chunk.children.add(ext);
        }
        Out meshes = new Out();
        int numMeshes = 0;
        for (int m = 0; m < materials.size(); m++) {
            Out indices = new Out();
            int count = 0;
            for (int t = 0; t < triangleCount(); t++) {
                if (triangleMaterial[t] != m) continue;
                for (int k = 0; k < 3; k++) indices.i32(triangles[t * 3 + k]);
                count += 3;
            }
            if (count == 0) continue;
            meshes.i32(count).i32(m).bytes(indices.toByteArray());
            numMeshes++;
        }
        byte[] data = new Out().i32(0).i32(numMeshes).i32(triangles.length).bytes(meshes.toByteArray()).toByteArray();
        Chunk bin = ext.child(Chunk.PLUGIN_BINMESH);
        if (bin == null) ext.children.add(0, Chunk.leaf(Chunk.PLUGIN_BINMESH, chunk.version, data));
        else bin.data = data;
    }

    // ---- operações ----

    /** Aplica uma matriz aos vértices, normais, esfera envolvente e efeitos 2dfx. */
    public void transform(float[] m) {
        checkEditable();
        if (isSkinned()) throw new RwException("Mover/girar/escalar não é suportado em malha com esqueleto.");
        float[] nm = Mat4.normalMatrix(m);
        for (int i = 0; i < positions.length; i += 3) {
            float[] p = Mat4.point(m, positions[i], positions[i + 1], positions[i + 2]);
            System.arraycopy(p, 0, positions, i, 3);
        }
        if (normals != null) {
            for (int i = 0; i < normals.length; i += 3) {
                float[] n = Mat4.normalize(Mat4.point(nm, normals[i], normals[i + 1], normals[i + 2]));
                System.arraycopy(n, 0, normals, i, 3);
            }
        }
        if (Mat4.determinant3(m) < 0) flipWinding();
        recomputeSphere();
        transformEffects(m);
        commit();
        if (Mat4.determinant3(m) < 0) encodeBinMeshAsList();
    }

    private void encodeBinMeshAsList() {
        flags &= ~TRISTRIP;
        commit();
        encodeBinMesh();
    }

    private void flipWinding() {
        for (int t = 0; t < triangleCount(); t++) {
            int tmp = triangles[t * 3 + 1];
            triangles[t * 3 + 1] = triangles[t * 3 + 2];
            triangles[t * 3 + 2] = tmp;
        }
    }

    private void transformEffects(float[] m) {
        Chunk fx = chunk.plugin(Chunk.PLUGIN_EFFECT_2DFX);
        if (fx == null || fx.data.length < 4) return;
        byte[] data = fx.data.clone();
        In in = new In(data);
        int n = in.i32();
        for (int i = 0; i < n && in.remaining() >= 20; i++) {
            int at = in.position();
            float[] p = Mat4.point(m, in.f32(), in.f32(), in.f32());
            byte[] moved = new Out().floats(p).toByteArray();
            System.arraycopy(moved, 0, data, at, 12);
            in.i32();
            int size = in.i32();
            if (size < 0 || size > in.remaining()) break;
            in.skip(size);
        }
        fx.data = data;
    }

    public float[] bounds() {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int i = 0; i < positions.length; i++) {
            int axis = i % 3;
            b[axis] = Math.min(b[axis], positions[i]);
            b[3 + axis] = Math.max(b[3 + axis], positions[i]);
        }
        if (positions.length == 0) Arrays.fill(b, 0);
        return b;
    }

    public float[] center() {
        float[] b = bounds();
        return new float[]{(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2};
    }

    void recompute() {
        recomputeSphere();
    }

    private void recomputeSphere() {
        float[] c = center();
        float r2 = 0;
        for (int i = 0; i < positions.length; i += 3) {
            float x = positions[i] - c[0], y = positions[i + 1] - c[1], z = positions[i + 2] - c[2];
            r2 = Math.max(r2, x * x + y * y + z * z);
        }
        sphere = new float[]{c[0], c[1], c[2], (float) Math.sqrt(r2)};
    }

    /**
     * Ajusta o UV dos vértices usados por um material (-1 = todos):
     * escala em torno de (0.5, 0.5), depois desloca. Escala -1 espelha.
     */
    public void transformUv(int material, int set, float scaleU, float scaleV,
                            float rotateDegrees, float moveU, float moveV) {
        checkEditable();
        if (set >= uvs.length) throw new RwException("Esta peça não tem UV.");
        boolean[] used = new boolean[vertexCount()];
        for (int t = 0; t < triangleCount(); t++) {
            if (material < 0 || triangleMaterial[t] == material) {
                for (int k = 0; k < 3; k++) used[triangles[t * 3 + k]] = true;
            }
        }
        float cos = (float) Math.cos(Math.toRadians(rotateDegrees));
        float sin = (float) Math.sin(Math.toRadians(rotateDegrees));
        float[] uv = uvs[set];
        for (int v = 0; v < used.length; v++) {
            if (!used[v]) continue;
            float u = (uv[v * 2] - 0.5f) * scaleU, w = (uv[v * 2 + 1] - 0.5f) * scaleV;
            uv[v * 2] = u * cos - w * sin + 0.5f + moveU;
            uv[v * 2 + 1] = u * sin + w * cos + 0.5f + moveV;
        }
        commit();
    }

    /** Mantém apenas os triângulos marcados e descarta os vértices que ficarem sem uso. */
    void keep(boolean[] keep) {
        int[] remap = new int[vertexCount()];
        Arrays.fill(remap, -1);
        List<Integer> order = new ArrayList<>();
        int kept = 0;
        for (int t = 0; t < triangleCount(); t++) if (keep[t]) kept++;
        int[] tris = new int[kept * 3];
        int[] mats = new int[kept];
        for (int t = 0, o = 0; t < triangleCount(); t++) {
            if (!keep[t]) continue;
            for (int k = 0; k < 3; k++) {
                int v = triangles[t * 3 + k];
                if (remap[v] < 0) {
                    remap[v] = order.size();
                    order.add(v);
                }
                tris[o * 3 + k] = remap[v];
            }
            mats[o++] = triangleMaterial[t];
        }
        positions = pick(positions, order, 3);
        if (normals != null) normals = pick(normals, order, 3);
        for (int s = 0; s < uvs.length; s++) uvs[s] = pick(uvs[s], order, 2);
        if (prelit != null) prelit = pick(prelit, order, 4);
        if (night != null) night = pick(night, order, 4);
        triangles = tris;
        triangleMaterial = mats;
        recomputeSphere();
    }

    private static float[] pick(float[] src, List<Integer> order, int stride) {
        float[] out = new float[order.size() * stride];
        for (int i = 0; i < order.size(); i++) System.arraycopy(src, order.get(i) * stride, out, i * stride, stride);
        return out;
    }

    private static byte[] pick(byte[] src, List<Integer> order, int stride) {
        byte[] out = new byte[order.size() * stride];
        for (int i = 0; i < order.size(); i++) System.arraycopy(src, order.get(i) * stride, out, i * stride, stride);
        return out;
    }

    /** Anexa outra malha, já levada para o espaço desta pela matriz. */
    void append(Geometry other, float[] m) {
        int base = vertexCount(), add = other.vertexCount();
        if (base + add > MAX_VERTICES) throw new RwException("A união passaria de 65535 vértices.");

        float[] nm = Mat4.normalMatrix(m);
        float[] pos = Arrays.copyOf(positions, (base + add) * 3);
        for (int v = 0; v < add; v++) {
            float[] p = Mat4.point(m, other.positions[v * 3], other.positions[v * 3 + 1], other.positions[v * 3 + 2]);
            System.arraycopy(p, 0, pos, (base + v) * 3, 3);
        }
        positions = pos;

        if (normals != null) {
            float[] n = Arrays.copyOf(normals, (base + add) * 3);
            for (int v = 0; v < add; v++) {
                float[] r = {0, 0, 1};
                if (other.normals != null) {
                    r = Mat4.normalize(Mat4.point(nm, other.normals[v * 3],
                            other.normals[v * 3 + 1], other.normals[v * 3 + 2]));
                }
                System.arraycopy(r, 0, n, (base + v) * 3, 3);
            }
            normals = n;
        }
        for (int s = 0; s < uvs.length; s++) {
            float[] uv = Arrays.copyOf(uvs[s], (base + add) * 2);
            if (other.uvs.length > 0) {
                System.arraycopy(other.uvs[Math.min(s, other.uvs.length - 1)], 0, uv, base * 2, add * 2);
            }
            uvs[s] = uv;
        }
        if (prelit != null) prelit = joinColors(prelit, other.prelit, base, add);
        if (night != null) night = joinColors(night, other.night != null ? other.night : other.prelit, base, add);

        int[] materialMap = new int[other.materials.size()];
        for (int i = 0; i < materialMap.length; i++) {
            Material src = other.materials.get(i);
            int found = -1;
            for (int j = 0; j < materials.size() && found < 0; j++) {
                if (materials.get(j).sameAs(src)) found = j;
            }
            if (found < 0) {
                found = materials.size();
                materials.add(src.copy());
            }
            materialMap[i] = found;
        }

        int oldTris = triangleCount();
        triangles = Arrays.copyOf(triangles, (oldTris + other.triangleCount()) * 3);
        triangleMaterial = Arrays.copyOf(triangleMaterial, oldTris + other.triangleCount());
        boolean mirrored = Mat4.determinant3(m) < 0;
        for (int t = 0; t < other.triangleCount(); t++) {
            int o = oldTris + t;
            triangles[o * 3] = base + other.triangles[t * 3];
            triangles[o * 3 + 1] = base + other.triangles[t * 3 + (mirrored ? 2 : 1)];
            triangles[o * 3 + 2] = base + other.triangles[t * 3 + (mirrored ? 1 : 2)];
            triangleMaterial[o] = materialMap[other.triangleMaterial[t]];
        }
        recomputeSphere();
    }

    private static byte[] joinColors(byte[] a, byte[] b, int base, int add) {
        byte[] out = Arrays.copyOf(a, (base + add) * 4);
        if (b != null) System.arraycopy(b, 0, out, base * 4, add * 4);
        else Arrays.fill(out, base * 4, out.length, (byte) 255);
        return out;
    }
}
