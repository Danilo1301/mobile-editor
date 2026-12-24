package dev.m3de.core.math;

/** Câmera orbital com Z para cima (convenção do GTA). */
public final class OrbitCamera {
    public static final float FOV = 45;

    public final float[] target = {0, 0, 0};
    public float yaw = 45, pitch = 25, distance = 10;

    public float[] eye() {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new float[]{
                target[0] + (float) (distance * Math.cos(p) * Math.cos(y)),
                target[1] + (float) (distance * Math.cos(p) * Math.sin(y)),
                target[2] + (float) (distance * Math.sin(p))};
    }

    /** Vetores unitários da tela no mundo: {direita, cima, frente}. */
    public float[][] axes() {
        float[] e = eye();
        float[] f = Mat4.normalize(new float[]{target[0] - e[0], target[1] - e[1], target[2] - e[2]});
        float[] r = Mat4.normalize(Mat4.cross(f, new float[]{0, 0, 1}));
        return new float[][]{r, Mat4.cross(r, f), f};
    }

    public void orbit(float dx, float dy) {
        yaw -= dx * 0.4f;
        pitch = Math.max(-89.5f, Math.min(89.5f, pitch + dy * 0.4f));
    }

    /** Arrasta a cena, em pixels, numa tela com a altura dada. */
    public void pan(float dx, float dy, int viewHeight) {
        float unit = unitsPerPixel(viewHeight);
        float[][] a = axes();
        for (int i = 0; i < 3; i++) target[i] += (-a[0][i] * dx + a[1][i] * dy) * unit;
    }

    public void zoom(float factor) {
        distance = Math.max(0.05f, Math.min(2000, distance / factor));
    }

    /** Quanto do mundo cabe em um pixel, na distância do alvo. */
    public float unitsPerPixel(int viewHeight) {
        return (float) (2 * distance * Math.tan(Math.toRadians(FOV / 2)) / Math.max(1, viewHeight));
    }

    public void frame(float[] bounds) {
        for (int i = 0; i < 3; i++) target[i] = (bounds[i] + bounds[3 + i]) / 2;
        float x = bounds[3] - bounds[0], y = bounds[4] - bounds[1], z = bounds[5] - bounds[2];
        distance = Math.max(0.5f, (float) Math.sqrt(x * x + y * y + z * z) * 1.4f);
    }

    public float[] viewProjection(int width, int height) {
        float near = Math.max(0.01f, distance / 500), far = distance * 20 + 100;
        return Mat4.mul(Mat4.perspective(FOV, (float) width / Math.max(1, height), near, far),
                Mat4.lookAt(eye(), target, new float[]{0, 0, 1}));
    }

    /** Raio que sai da câmera passando pelo pixel (x, y). */
    public Ray ray(float x, float y, int width, int height) {
        float[][] a = axes();
        float t = (float) Math.tan(Math.toRadians(FOV / 2));
        float sx = (2 * x / width - 1) * t * width / Math.max(1, height);
        float sy = (1 - 2 * y / height) * t;
        float[] d = new float[3];
        for (int i = 0; i < 3; i++) d[i] = a[2][i] + a[0][i] * sx + a[1][i] * sy;
        return new Ray(eye(), Mat4.normalize(d));
    }

    /** Posição na tela de um ponto do mundo, ou null se estiver atrás da câmera. */
    public float[] project(float[] viewProjection, float[] p, int width, int height) {
        float[] m = viewProjection;
        float w = m[3] * p[0] + m[7] * p[1] + m[11] * p[2] + m[15];
        if (w <= 1e-5f) return null;
        float[] c = Mat4.point(m, p[0], p[1], p[2]);
        return new float[]{(c[0] / w + 1) * width / 2, (1 - c[1] / w) * height / 2};
    }
}
