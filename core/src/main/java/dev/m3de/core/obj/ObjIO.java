package dev.m3de.core.obj;

import dev.m3de.core.dff.DffModel;
import dev.m3de.core.dff.Geometry;
import dev.m3de.core.dff.Material;
import dev.m3de.core.math.Mat4;
import dev.m3de.core.rw.RwException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Importação e exportação de Wavefront OBJ. Os eixos são mantidos como no DFF (Z para cima).
 * O V da textura é invertido porque o OBJ conta de baixo para cima.
 */
public final class ObjIO {
    private ObjIO() {}

    /** Exporta uma peça (frame) ou, com frame -1, o modelo inteiro já posicionado. */
    public static String export(DffModel model, int frame) {
        StringBuilder sb = new StringBuilder("# Mobile 3D Editor\n");
        int base = 1;
        for (int f = 0; f < model.frames.size(); f++) {
            if (frame >= 0 && f != frame) continue;
            if (model.atomicAt(f) == null) continue;
            Geometry g = model.atomicAt(f).geometry;
            float[] m = model.meshMatrix(model.atomicAt(f));
            float[] nm = Mat4.normalMatrix(m);
            boolean uv = g.uvs.length > 0, normals = g.normals != null;
            sb.append("o ").append(model.displayName(f).replace(' ', '_')).append('\n');
            for (int v = 0; v < g.vertexCount(); v++) {
                float[] p = Mat4.point(m, g.positions[v * 3], g.positions[v * 3 + 1], g.positions[v * 3 + 2]);
                line(sb, "v", p[0], p[1], p[2]);
            }
            for (int v = 0; uv && v < g.vertexCount(); v++) {
                line(sb, "vt", g.uvs[0][v * 2], 1 - g.uvs[0][v * 2 + 1]);
            }
            for (int v = 0; normals && v < g.vertexCount(); v++) {
                float[] n = Mat4.normalize(Mat4.point(nm, g.normals[v * 3], g.normals[v * 3 + 1], g.normals[v * 3 + 2]));
                line(sb, "vn", n[0], n[1], n[2]);
            }
            int current = -1;
            for (int t = 0; t < g.triangleCount(); t++) {
                if (g.triangleMaterial[t] != current) {
                    current = g.triangleMaterial[t];
                    String tex = current < g.materials.size() ? g.materials.get(current).textureName() : null;
                    sb.append("usemtl ").append(tex != null ? tex : "material" + current).append('\n');
                }
                sb.append('f');
                for (int k = 0; k < 3; k++) {
                    int i = base + g.triangles[t * 3 + k];
                    sb.append(' ').append(i);
                    if (uv || normals) sb.append('/');
                    if (uv) sb.append(i);
                    if (normals) sb.append('/').append(i);
                }
                sb.append('\n');
            }
            base += g.vertexCount();
        }
        if (base == 1) throw new RwException("Não há malha para exportar.");
        return sb.toString();
    }

    private static void line(StringBuilder sb, String key, float... values) {
        sb.append(key);
        for (float v : values) sb.append(' ').append(String.format(Locale.ROOT, "%.6f", v));
        sb.append('\n');
    }

    /** Malha lida de um OBJ, com vértices já unificados por combinação v/vt/vn. */
    public static final class Mesh {
        public float[] positions, normals, uv;
        public int[] triangles, triangleMaterial;
        public final List<String> materials = new ArrayList<>();
    }

    /** Lê todos os objetos do arquivo como uma única malha. */
    public static Mesh parse(String text) {
        List<float[]> v = new ArrayList<>(), vt = new ArrayList<>(), vn = new ArrayList<>();
        List<float[]> outV = new ArrayList<>(), outT = new ArrayList<>(), outN = new ArrayList<>();
        List<int[]> tris = new ArrayList<>();
        Map<String, Integer> unique = new HashMap<>();
        Mesh mesh = new Mesh();
        int material = -1;
        boolean missingNormals = false;
        try {
            for (String raw : text.split("\n")) {
                String[] s = raw.trim().split("\\s+");
                switch (s[0]) {
                    case "v": v.add(floats(s, 3)); break;
                    case "vt": vt.add(floats(s, 2)); break;
                    case "vn": vn.add(floats(s, 3)); break;
                    case "usemtl": {
                        String name = s.length > 1 ? s[1] : "material";
                        material = mesh.materials.indexOf(name);
                        if (material < 0) {
                            material = mesh.materials.size();
                            mesh.materials.add(name);
                        }
                        break;
                    }
                    case "f": {
                        if (material < 0) {
                            material = 0;
                            mesh.materials.add("material");
                        }
                        int[] corner = new int[s.length - 1];
                        for (int i = 1; i < s.length; i++) {
                            String[] ids = s[i].split("/", -1);
                            int pi = index(ids[0], v.size());
                            int ti = ids.length > 1 && !ids[1].isEmpty() ? index(ids[1], vt.size()) : -1;
                            int ni = ids.length > 2 && !ids[2].isEmpty() ? index(ids[2], vn.size()) : -1;
                            String key = pi + "/" + ti + "/" + ni;
                            Integer at = unique.get(key);
                            if (at == null) {
                                at = outV.size();
                                unique.put(key, at);
                                outV.add(v.get(pi));
                                outT.add(ti < 0 ? new float[]{0, 0} : new float[]{vt.get(ti)[0], 1 - vt.get(ti)[1]});
                                if (ni < 0) missingNormals = true;
                                outN.add(ni < 0 ? new float[]{0, 0, 0} : vn.get(ni));
                            }
                            corner[i - 1] = at;
                        }
                        for (int i = 2; i < corner.length; i++) {
                            tris.add(new int[]{corner[0], corner[i - 1], corner[i], material});
                        }
                        break;
                    }
                    default:
                        break;
                }
            }
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            throw new RwException("OBJ inválido: " + e.getMessage());
        }
        if (tris.isEmpty()) throw new RwException("O OBJ não tem faces.");
        if (outV.size() > Geometry.MAX_VERTICES) throw new RwException("OBJ com mais de 65535 vértices.");

        mesh.positions = flatten(outV, 3);
        mesh.uv = flatten(outT, 2);
        mesh.normals = flatten(outN, 3);
        mesh.triangles = new int[tris.size() * 3];
        mesh.triangleMaterial = new int[tris.size()];
        for (int t = 0; t < tris.size(); t++) {
            System.arraycopy(tris.get(t), 0, mesh.triangles, t * 3, 3);
            mesh.triangleMaterial[t] = tris.get(t)[3];
        }
        if (missingNormals) computeNormals(mesh);
        return mesh;
    }

    private static void computeNormals(Mesh mesh) {
        float[] n = new float[mesh.positions.length];
        for (int t = 0; t < mesh.triangles.length; t += 3) {
            int a = mesh.triangles[t] * 3, b = mesh.triangles[t + 1] * 3, c = mesh.triangles[t + 2] * 3;
            float[] p = mesh.positions;
            float[] face = Mat4.cross(
                    new float[]{p[b] - p[a], p[b + 1] - p[a + 1], p[b + 2] - p[a + 2]},
                    new float[]{p[c] - p[a], p[c + 1] - p[a + 1], p[c + 2] - p[a + 2]});
            for (int k = 0; k < 3; k++) {
                n[a + k] += face[k];
                n[b + k] += face[k];
                n[c + k] += face[k];
            }
        }
        for (int i = 0; i < n.length; i += 3) {
            float[] u = Mat4.normalize(new float[]{n[i], n[i + 1], n[i + 2]});
            System.arraycopy(u, 0, n, i, 3);
        }
        mesh.normals = n;
    }

    private static float[] floats(String[] s, int n) {
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = Float.parseFloat(s[i + 1]);
        return f;
    }

    private static int index(String s, int size) {
        int i = Integer.parseInt(s);
        int at = i < 0 ? size + i : i - 1;
        if (at < 0 || at >= size) throw new RwException("OBJ com índice fora do intervalo: " + i);
        return at;
    }

    private static float[] flatten(List<float[]> list, int stride) {
        float[] out = new float[list.size() * stride];
        for (int i = 0; i < list.size(); i++) System.arraycopy(list.get(i), 0, out, i * stride, stride);
        return out;
    }

    /** Aplica um OBJ sobre a peça indicada, convertendo do mundo para o espaço da peça. */
    public static void replacePart(DffModel model, int frame, Mesh mesh) {
        float[] inverse = Mat4.invertAffine(model.worldMatrix(frame));
        float[] nm = Mat4.normalMatrix(inverse);
        float[] pos = mesh.positions.clone(), nor = mesh.normals.clone();
        for (int i = 0; i < pos.length; i += 3) {
            System.arraycopy(Mat4.point(inverse, pos[i], pos[i + 1], pos[i + 2]), 0, pos, i, 3);
            System.arraycopy(Mat4.normalize(Mat4.point(nm, nor[i], nor[i + 1], nor[i + 2])), 0, nor, i, 3);
        }
        List<String> names = new ArrayList<>();
        for (String name : mesh.materials) names.add(name.length() > 31 ? name.substring(0, 31) : name);
        model.replaceMesh(frame, pos, nor, mesh.uv.clone(), mesh.triangles.clone(),
                names, mesh.triangleMaterial.clone());
    }

    /** Nomes de textura usados pelo modelo, sem repetição. */
    public static List<String> textureNames(DffModel model) {
        List<String> names = new ArrayList<>();
        for (Geometry g : model.geometries()) {
            for (Material m : g.materials) {
                String n = m.textureName();
                if (n != null && !names.contains(n)) names.add(n);
            }
        }
        return names;
    }
}
