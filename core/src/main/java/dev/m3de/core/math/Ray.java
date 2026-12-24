package dev.m3de.core.math;

/** Raio para seleção por toque. */
public final class Ray {
    public final float[] origin;
    public final float[] direction;

    public Ray(float[] origin, float[] direction) {
        this.origin = origin;
        this.direction = direction;
    }

    /** Distância até o triângulo (Möller–Trumbore) ou -1 se não acerta. */
    public float hit(float[] a, float[] b, float[] c) {
        float[] e1 = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        float[] e2 = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
        float[] p = Mat4.cross(direction, e2);
        float det = e1[0] * p[0] + e1[1] * p[1] + e1[2] * p[2];
        if (Math.abs(det) < 1e-10f) return -1;
        float inv = 1 / det;
        float[] t = {origin[0] - a[0], origin[1] - a[1], origin[2] - a[2]};
        float u = (t[0] * p[0] + t[1] * p[1] + t[2] * p[2]) * inv;
        if (u < 0 || u > 1) return -1;
        float[] q = Mat4.cross(t, e1);
        float v = (direction[0] * q[0] + direction[1] * q[1] + direction[2] * q[2]) * inv;
        if (v < 0 || u + v > 1) return -1;
        float dist = (e2[0] * q[0] + e2[1] * q[1] + e2[2] * q[2]) * inv;
        return dist > 0 ? dist : -1;
    }
}
