package dev.m3de.core.math;

/** Matrizes 4x4 em ordem de coluna (a mesma do OpenGL). */
public final class Mat4 {
    private Mat4() {}

    public static float[] identity() {
        float[] m = new float[16];
        m[0] = m[5] = m[10] = m[15] = 1;
        return m;
    }

    public static float[] mul(float[] a, float[] b) {
        float[] r = new float[16];
        for (int c = 0; c < 4; c++)
            for (int row = 0; row < 4; row++)
                r[c * 4 + row] = a[row] * b[c * 4] + a[4 + row] * b[c * 4 + 1]
                        + a[8 + row] * b[c * 4 + 2] + a[12 + row] * b[c * 4 + 3];
        return r;
    }

    public static float[] translation(float x, float y, float z) {
        float[] m = identity();
        m[12] = x; m[13] = y; m[14] = z;
        return m;
    }

    public static float[] scaling(float x, float y, float z) {
        float[] m = identity();
        m[0] = x; m[5] = y; m[10] = z;
        return m;
    }

    /** Rotação em graus ao redor do eixo 0=X, 1=Y, 2=Z. */
    public static float[] rotation(int axis, float degrees) {
        float[] m = identity();
        float c = (float) Math.cos(Math.toRadians(degrees));
        float s = (float) Math.sin(Math.toRadians(degrees));
        int a = (axis + 1) % 3, b = (axis + 2) % 3;
        m[a * 4 + a] = c;
        m[b * 4 + b] = c;
        m[a * 4 + b] = s;
        m[b * 4 + a] = -s;
        return m;
    }

    public static float[] perspective(float fovYDegrees, float aspect, float near, float far) {
        float[] m = new float[16];
        float f = (float) (1 / Math.tan(Math.toRadians(fovYDegrees) / 2));
        m[0] = f / aspect;
        m[5] = f;
        m[10] = (far + near) / (near - far);
        m[11] = -1;
        m[14] = 2 * far * near / (near - far);
        return m;
    }

    public static float[] lookAt(float[] eye, float[] center, float[] up) {
        float[] f = normalize(new float[]{center[0] - eye[0], center[1] - eye[1], center[2] - eye[2]});
        float[] s = normalize(cross(f, up));
        float[] u = cross(s, f);
        float[] m = identity();
        for (int i = 0; i < 3; i++) {
            m[i * 4] = s[i];
            m[i * 4 + 1] = u[i];
            m[i * 4 + 2] = -f[i];
        }
        return mul(m, translation(-eye[0], -eye[1], -eye[2]));
    }

    public static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    public static float[] normalize(float[] v) {
        float len = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (len > 1e-12f) { v[0] /= len; v[1] /= len; v[2] /= len; }
        return v;
    }

    public static float[] point(float[] m, float x, float y, float z) {
        return new float[]{
                m[0] * x + m[4] * y + m[8] * z + m[12],
                m[1] * x + m[5] * y + m[9] * z + m[13],
                m[2] * x + m[6] * y + m[10] * z + m[14]};
    }

    public static float determinant3(float[] m) {
        return m[0] * (m[5] * m[10] - m[9] * m[6])
                - m[4] * (m[1] * m[10] - m[9] * m[2])
                + m[8] * (m[1] * m[6] - m[5] * m[2]);
    }

    /** Matriz para normais: cofatores da parte 3x3 (equivale à inversa transposta a menos de escala). */
    public static float[] normalMatrix(float[] m) {
        float[] r = identity();
        float sign = determinant3(m) < 0 ? -1 : 1;
        for (int c = 0; c < 3; c++)
            for (int row = 0; row < 3; row++) {
                int c1 = (c + 1) % 3, c2 = (c + 2) % 3, r1 = (row + 1) % 3, r2 = (row + 2) % 3;
                r[c * 4 + row] = sign * (m[c1 * 4 + r1] * m[c2 * 4 + r2] - m[c2 * 4 + r1] * m[c1 * 4 + r2]);
            }
        return r;
    }

    /** Inversa de uma transformação afim; matriz não inversível devolve a identidade. */
    public static float[] invertAffine(float[] m) {
        float det = determinant3(m);
        if (Math.abs(det) < 1e-12f) return identity();
        float[] n = normalMatrix(m);
        float d = Math.abs(det);
        float[] r = identity();
        for (int c = 0; c < 3; c++)
            for (int row = 0; row < 3; row++) r[c * 4 + row] = n[row * 4 + c] / d;
        float[] t = point(r, m[12], m[13], m[14]);
        r[12] = -t[0]; r[13] = -t[1]; r[14] = -t[2];
        return r;
    }

    /** Transforma em torno de um ponto fixo: T(p) * m * T(-p). */
    public static float[] around(float[] m, float[] pivot) {
        return mul(translation(pivot[0], pivot[1], pivot[2]),
                mul(m, translation(-pivot[0], -pivot[1], -pivot[2])));
    }
}
