package dev.m3de.core.scene;

import dev.m3de.core.dff.DffModel;
import dev.m3de.core.dff.Geometry;
import dev.m3de.core.dff.Material;
import dev.m3de.core.math.Mat4;
import dev.m3de.core.math.OrbitCamera;
import dev.m3de.core.math.Ray;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Cópia imutável do que aparece na tela. A interface monta uma nova a cada alteração e a
 * entrega à thread de desenho, que assim nunca lê o modelo enquanto ele é editado.
 */
public final class Scene {
    /** Faces de uma peça que usam o mesmo material. */
    public static final class Batch {
        public short[] indices;
        public float[] color;
        /** Nome da textura em minúsculas, ou null. */
        public String texture;
    }

    public static final class Part {
        public int frame;
        public float[] world;
        public float[] positions, normals, uvs, colors;
        public int[] triangles;
        public final List<Batch> batches = new ArrayList<>();
        /** Arestas para o modo aramado. */
        public short[] lines;
    }

    public static final class Dummy {
        public int frame;
        public float[] position;
    }

    public final List<Part> parts = new ArrayList<>();
    public final List<Dummy> dummies = new ArrayList<>();

    public static Scene build(DffModel model, Set<Integer> hiddenFrames) {
        Scene scene = new Scene();
        // O esqueleto dos personagens tem o "cima" em Y. Só a exibição é girada para Z, o arquivo não muda.
        float[] upright = model.isSkinned() ? Mat4.rotation(0, 90) : Mat4.identity();
        for (int f = 0; f < model.frames.size(); f++) {
            float[] world = Mat4.mul(upright, model.worldMatrix(f));
            boolean mesh = false;
            for (dev.m3de.core.dff.Atomic a : model.atomics) {
                if (a.frame != f) continue;
                mesh = true;
                if (!hiddenFrames.contains(f)) scene.parts.add(part(f, Mat4.mul(upright, model.meshMatrix(a)), a.geometry));
            }
            if (!mesh && !hiddenFrames.contains(f)) {
                Dummy d = new Dummy();
                d.frame = f;
                d.position = new float[]{world[12], world[13], world[14]};
                scene.dummies.add(d);
            }
        }
        return scene;
    }

    private static Part part(int frame, float[] world, Geometry g) {
        Part p = new Part();
        p.frame = frame;
        p.world = world;
        p.positions = g.positions.clone();
        p.triangles = g.triangles.clone();
        p.normals = g.normals == null ? null : g.normals.clone();
        p.uvs = g.uvs.length == 0 ? null : g.uvs[0].clone();
        if (g.prelit != null) {
            p.colors = new float[g.prelit.length];
            for (int i = 0; i < p.colors.length; i++) p.colors[i] = (g.prelit[i] & 0xFF) / 255f;
        }
        for (int m = 0; m < g.materials.size(); m++) {
            int count = 0;
            for (int t = 0; t < g.triangleCount(); t++) if (g.triangleMaterial[t] == m) count++;
            if (count == 0) continue;
            Batch b = new Batch();
            b.indices = new short[count * 3];
            for (int t = 0, o = 0; t < g.triangleCount(); t++) {
                if (g.triangleMaterial[t] != m) continue;
                for (int k = 0; k < 3; k++) b.indices[o++] = (short) g.triangles[t * 3 + k];
            }
            Material material = g.materials.get(m);
            int[] c = material.color();
            b.color = new float[]{c[0] / 255f, c[1] / 255f, c[2] / 255f, c[3] / 255f};
            String name = material.textureName();
            b.texture = name == null ? null : name.toLowerCase(java.util.Locale.ROOT);
            p.batches.add(b);
        }
        p.lines = edges(g.triangles);
        return p;
    }

    private static short[] edges(int[] triangles) {
        Set<Long> seen = new HashSet<>();
        short[] out = new short[triangles.length * 2];
        int n = 0;
        for (int t = 0; t < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                int a = triangles[t + k], b = triangles[t + (k + 1) % 3];
                if (seen.add((long) Math.min(a, b) << 32 | Math.max(a, b))) {
                    out[n++] = (short) a;
                    out[n++] = (short) b;
                }
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    public Part part(int frame) {
        for (Part p : parts) if (p.frame == frame) return p;
        return null;
    }

    public float[] bounds() {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (Part p : parts) {
            for (int i = 0; i < p.positions.length; i += 3) {
                float[] w = Mat4.point(p.world, p.positions[i], p.positions[i + 1], p.positions[i + 2]);
                for (int k = 0; k < 3; k++) {
                    b[k] = Math.min(b[k], w[k]);
                    b[3 + k] = Math.max(b[3 + k], w[k]);
                }
            }
        }
        if (b[0] > b[3]) return new float[]{-1, -1, -1, 1, 1, 1};
        return b;
    }

    public static final class Hit {
        public int frame = -1;
        public int triangle = -1;
        float distance = Float.MAX_VALUE;
    }

    /** Peça e face mais próximas sob o raio. Com onlyFrame >= 0, procura só naquela peça. */
    public Hit pick(Ray ray, int onlyFrame) {
        Hit hit = new Hit();
        for (Part p : parts) {
            if (onlyFrame >= 0 && p.frame != onlyFrame) continue;
            float[][] w = world(p);
            for (int t = 0; t < p.triangles.length / 3; t++) {
                float d = ray.hit(w[p.triangles[t * 3]], w[p.triangles[t * 3 + 1]], w[p.triangles[t * 3 + 2]]);
                if (d >= 0 && d < hit.distance) {
                    hit.distance = d;
                    hit.frame = p.frame;
                    hit.triangle = t;
                }
            }
        }
        return hit;
    }

    /** Dummy cujo marcador está a até {@code radius} pixels do toque, ou -1. */
    public int pickDummy(OrbitCamera camera, float x, float y, int width, int height, float radius) {
        float[] vp = camera.viewProjection(width, height);
        int best = -1;
        float bestDistance = radius * radius;
        for (Dummy d : dummies) {
            float[] s = camera.project(vp, d.position, width, height);
            if (s == null) continue;
            float q = (s[0] - x) * (s[0] - x) + (s[1] - y) * (s[1] - y);
            if (q < bestDistance) {
                bestDistance = q;
                best = d.frame;
            }
        }
        return best;
    }

    private static float[][] world(Part p) {
        float[][] w = new float[p.positions.length / 3][];
        for (int i = 0; i < w.length; i++) {
            w[i] = Mat4.point(p.world, p.positions[i * 3], p.positions[i * 3 + 1], p.positions[i * 3 + 2]);
        }
        return w;
    }

    /** Marca as faces de uma peça cujo centro cai dentro do retângulo na tela. */
    public static void boxSelect(Part p, OrbitCamera camera, int width, int height,
                                 float x0, float y0, float x1, float y1, boolean[] selected) {
        float[] vp = camera.viewProjection(width, height);
        float[][] w = world(p);
        for (int t = 0; t < selected.length; t++) {
            float[] c = new float[3];
            for (int k = 0; k < 3; k++)
                for (int i = 0; i < 3; i++) c[i] += w[p.triangles[t * 3 + k]][i] / 3;
            float[] s = camera.project(vp, c, width, height);
            if (s != null && s[0] >= Math.min(x0, x1) && s[0] <= Math.max(x0, x1)
                    && s[1] >= Math.min(y0, y1) && s[1] <= Math.max(y0, y1)) {
                selected[t] = true;
            }
        }
    }

    /**
     * Estende a seleção a todas as faces ligadas às já marcadas. Vértices na mesma posição
     * contam como o mesmo ponto, mesmo quando o UV os duplica.
     */
    public static void growConnected(Part p, boolean[] selected) {
        java.util.Map<String, Integer> points = new java.util.HashMap<>();
        int[] point = new int[p.positions.length / 3];
        for (int v = 0; v < point.length; v++) {
            String key = p.positions[v * 3] + "," + p.positions[v * 3 + 1] + "," + p.positions[v * 3 + 2];
            Integer id = points.get(key);
            if (id == null) {
                id = points.size();
                points.put(key, id);
            }
            point[v] = id;
        }
        boolean[] touched = new boolean[points.size()];
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int t = 0; t < selected.length; t++) {
                if (!selected[t]) continue;
                for (int k = 0; k < 3; k++) touched[point[p.triangles[t * 3 + k]]] = true;
            }
            for (int t = 0; t < selected.length; t++) {
                if (selected[t]) continue;
                for (int k = 0; k < 3; k++) {
                    if (touched[point[p.triangles[t * 3 + k]]]) {
                        selected[t] = true;
                        changed = true;
                        break;
                    }
                }
            }
        }
    }
}
