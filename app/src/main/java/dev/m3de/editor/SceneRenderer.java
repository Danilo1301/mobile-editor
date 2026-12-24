package dev.m3de.editor;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.util.Log;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import dev.m3de.core.math.Mat4;
import dev.m3de.core.scene.Scene;

/** Desenho em OpenGL ES 2.0. */
final class SceneRenderer implements GLSurfaceView.Renderer {
    private static final String VERTEX =
            "attribute vec3 aPos; attribute vec3 aNormal; attribute vec2 aUv; attribute vec4 aColor;\n"
            + "uniform mat4 uViewProj; uniform mat4 uModel;\n"
            + "varying vec3 vNormal; varying vec2 vUv; varying vec4 vColor;\n"
            + "void main() {\n"
            + "  vNormal = (uModel * vec4(aNormal, 0.0)).xyz; vUv = aUv; vColor = aColor;\n"
            + "  gl_Position = uViewProj * uModel * vec4(aPos, 1.0);\n"
            + "}\n";
    private static final String FRAGMENT =
            "precision mediump float;\n"
            + "varying vec3 vNormal; varying vec2 vUv; varying vec4 vColor;\n"
            + "uniform vec4 uColor; uniform vec4 uTint; uniform vec3 uViewDir;\n"
            + "uniform sampler2D uTex; uniform float uUseTex; uniform float uLit;\n"
            + "void main() {\n"
            + "  vec4 c = uColor * vColor;\n"
            + "  if (uUseTex > 0.5) c *= texture2D(uTex, vUv);\n"
            + "  if (c.a < 0.02) discard;\n"
            + "  if (uLit > 0.5) c.rgb *= 0.4 + 0.6 * abs(dot(normalize(vNormal), uViewDir));\n"
            + "  c.rgb = mix(c.rgb, uTint.rgb, uTint.a);\n"
            + "  gl_FragColor = c;\n"
            + "}\n";

    private static final class GpuBatch {
        ShortBuffer indices;
        float[] color;
        String texture;
    }

    private static final class GpuPart {
        Scene.Part source;
        FloatBuffer positions, normals, uvs, colors;
        final List<GpuBatch> batches = new ArrayList<>();
        ShortBuffer lines;
    }

    private static final class GpuTexture {
        int id;
        boolean translucent;
    }

    private volatile RenderState state;

    private int program, aPos, aNormal, aUv, aColor;
    private int uViewProj, uModel, uColor, uTint, uViewDir, uUseTex, uLit;
    private Scene uploadedScene;
    private Map<String, RenderState.Image> uploadedImages;
    private final List<GpuPart> parts = new ArrayList<>();
    private final Map<String, GpuTexture> textures = new HashMap<>();
    private FloatBuffer grid;

    void setState(RenderState next) {
        state = next;
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX));
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
        GLES20.glLinkProgram(program);
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aNormal = GLES20.glGetAttribLocation(program, "aNormal");
        aUv = GLES20.glGetAttribLocation(program, "aUv");
        aColor = GLES20.glGetAttribLocation(program, "aColor");
        uViewProj = GLES20.glGetUniformLocation(program, "uViewProj");
        uModel = GLES20.glGetUniformLocation(program, "uModel");
        uColor = GLES20.glGetUniformLocation(program, "uColor");
        uTint = GLES20.glGetUniformLocation(program, "uTint");
        uViewDir = GLES20.glGetUniformLocation(program, "uViewDir");
        uUseTex = GLES20.glGetUniformLocation(program, "uUseTex");
        uLit = GLES20.glGetUniformLocation(program, "uLit");

        // o contexto foi recriado: tudo que estava na GPU se perdeu
        uploadedScene = null;
        uploadedImages = null;
        textures.clear();

        float[] lines = new float[21 * 4 * 3];
        int n = 0;
        for (int i = -10; i <= 10; i++) {
            float[] segment = {i, -10, 0, i, 10, 0, -10, i, 0, 10, i, 0};
            System.arraycopy(segment, 0, lines, n, 12);
            n += 12;
        }
        grid = floats(lines);
    }

    private static int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("M3DE", GLES20.glGetShaderInfoLog(shader));
        return shader;
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClearColor(0.16f, 0.17f, 0.19f, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        RenderState s = state;
        if (s == null || s.viewProjection == null) return;
        upload(s);

        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(uViewProj, 1, false, s.viewProjection, 0);
        GLES20.glUniform3fv(uViewDir, 1, s.viewDirection, 0);

        lines(Mat4.identity(), grid, grid.capacity() / 3, 0.32f, 0.33f, 0.36f);

        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                GLES20.glEnable(GLES20.GL_BLEND);
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                GLES20.glDepthMask(false);
            }
            for (GpuPart p : parts) draw(s, p, pass == 1);
        }
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);

        for (GpuPart p : parts) {
            if (s.wireframe) {
                bindPositions(model(s, p.source.frame, p.source.world), p.positions);
                solid(0.05f, 0.05f, 0.05f, 1);
                GLES20.glDrawElements(GLES20.GL_LINES, p.lines.capacity(), GLES20.GL_UNSIGNED_SHORT, p.lines);
            }
            if (s.faces != null && p.source.frame == s.selected) drawFaces(s, p);
        }

        // marcadores sempre visíveis
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        if (s.scene != null) {
            for (Scene.Dummy d : s.scene.dummies) {
                float[] m = model(s, d.frame, Mat4.translation(d.position[0], d.position[1], d.position[2]));
                boolean selected = d.frame == s.selected;
                float k = s.markerSize * (selected ? 2 : 1);
                FloatBuffer cross = floats(new float[]{-k, 0, 0, k, 0, 0, 0, -k, 0, 0, k, 0, 0, 0, -k, 0, 0, k});
                if (selected) lines(m, cross, 6, 1, 0.85f, 0.1f);
                else lines(m, cross, 6, 0.3f, 0.8f, 0.9f);
            }
        }
        if (s.pivot != null) {
            float k = s.markerSize * 6;
            float[] m = model(s, s.selected, Mat4.translation(s.pivot[0], s.pivot[1], s.pivot[2]));
            lines(m, floats(new float[]{0, 0, 0, k, 0, 0}), 2, 0.95f, 0.25f, 0.25f);
            lines(m, floats(new float[]{0, 0, 0, 0, k, 0}), 2, 0.35f, 0.85f, 0.3f);
            lines(m, floats(new float[]{0, 0, 0, 0, 0, k}), 2, 0.3f, 0.5f, 1);
        }
    }

    private static float[] model(RenderState s, int frame, float[] world) {
        if (s.preview != null && s.previewFrames.contains(frame)) return Mat4.mul(s.preview, world);
        return world;
    }

    private void draw(RenderState s, GpuPart p, boolean translucentPass) {
        GLES20.glUniformMatrix4fv(uModel, 1, false, model(s, p.source.frame, p.source.world), 0);
        attribute(aPos, 3, p.positions);
        attribute(aNormal, 3, p.normals);
        attribute(aUv, 2, p.uvs);
        attribute(aColor, 4, p.colors);
        GLES20.glUniform1f(uLit, p.normals != null ? 1 : 0);
        boolean selected = p.source.frame == s.selected && s.faces == null;
        GLES20.glUniform4f(uTint, 1, 0.6f, 0.1f, selected ? 0.35f : 0);
        for (GpuBatch b : p.batches) {
            GpuTexture t = b.texture == null || p.uvs == null ? null : textures.get(b.texture);
            boolean translucent = b.color[3] < 0.99f || (t != null && t.translucent);
            if (translucent != translucentPass) continue;
            GLES20.glUniform4fv(uColor, 1, b.color, 0);
            GLES20.glUniform1f(uUseTex, t != null ? 1 : 0);
            if (t != null) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t.id);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, b.indices.capacity(), GLES20.GL_UNSIGNED_SHORT, b.indices);
        }
    }

    private void drawFaces(RenderState s, GpuPart p) {
        int[] triangles = p.source.triangles;
        int count = 0;
        for (int t = 0; t < s.faces.length && t * 3 < triangles.length; t++) if (s.faces[t]) count++;
        if (count == 0) return;
        short[] indices = new short[count * 3];
        for (int t = 0, o = 0; o < indices.length; t++) {
            if (!s.faces[t]) continue;
            for (int k = 0; k < 3; k++) indices[o++] = (short) triangles[t * 3 + k];
        }
        bindPositions(model(s, p.source.frame, p.source.world), p.positions);
        solid(1, 0.55f, 0.05f, 0.65f);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glPolygonOffset(-1, -2);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indices.length, GLES20.GL_UNSIGNED_SHORT, shorts(indices));
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void attribute(int location, int size, Buffer data) {
        if (location < 0) return;
        if (data == null) {
            GLES20.glDisableVertexAttribArray(location);
            if (location == aColor) GLES20.glVertexAttrib4f(location, 1, 1, 1, 1);
            else GLES20.glVertexAttrib4f(location, 0, 0, 1, 0);
        } else {
            GLES20.glEnableVertexAttribArray(location);
            GLES20.glVertexAttribPointer(location, size, GLES20.GL_FLOAT, false, 0, data);
        }
    }

    private void bindPositions(float[] model, FloatBuffer positions) {
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0);
        attribute(aPos, 3, positions);
        attribute(aNormal, 3, null);
        attribute(aUv, 2, null);
        attribute(aColor, 4, null);
    }

    private void solid(float r, float g, float b, float a) {
        GLES20.glUniform4f(uColor, r, g, b, a);
        GLES20.glUniform4f(uTint, 0, 0, 0, 0);
        GLES20.glUniform1f(uUseTex, 0);
        GLES20.glUniform1f(uLit, 0);
    }

    private void lines(float[] model, FloatBuffer positions, int count, float r, float g, float b) {
        bindPositions(model, positions);
        solid(r, g, b, 1);
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, count);
    }

    private void upload(RenderState s) {
        if (s.textures != uploadedImages) {
            for (GpuTexture t : textures.values()) GLES20.glDeleteTextures(1, new int[]{t.id}, 0);
            textures.clear();
            if (s.textures != null) {
                for (Map.Entry<String, RenderState.Image> e : s.textures.entrySet()) {
                    textures.put(e.getKey(), texture(e.getValue()));
                }
            }
            uploadedImages = s.textures;
        }
        if (s.scene != uploadedScene) {
            parts.clear();
            if (s.scene != null) {
                for (Scene.Part source : s.scene.parts) {
                    GpuPart p = new GpuPart();
                    p.source = source;
                    p.positions = floats(source.positions);
                    p.normals = floats(source.normals);
                    p.uvs = floats(source.uvs);
                    p.colors = floats(source.colors);
                    p.lines = shorts(source.lines);
                    for (Scene.Batch batch : source.batches) {
                        GpuBatch b = new GpuBatch();
                        b.indices = shorts(batch.indices);
                        b.color = batch.color;
                        b.texture = batch.texture;
                        p.batches.add(b);
                    }
                    parts.add(p);
                }
            }
            uploadedScene = s.scene;
        }
    }

    private static GpuTexture texture(RenderState.Image image) {
        GpuTexture t = new GpuTexture();
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        t.id = id[0];
        for (int i = 3; i < image.rgba.length && !t.translucent; i += 4) {
            int a = image.rgba[i] & 0xFF;
            t.translucent = a > 5 && a < 250;
        }
        boolean powerOfTwo = Integer.bitCount(image.width) == 1 && Integer.bitCount(image.height) == 1;
        ByteBuffer pixels = ByteBuffer.allocateDirect(image.rgba.length).order(ByteOrder.nativeOrder());
        pixels.put(image.rgba).position(0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t.id);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, image.width, image.height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
        int wrap = powerOfTwo ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE;
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                powerOfTwo ? GLES20.GL_LINEAR_MIPMAP_LINEAR : GLES20.GL_LINEAR);
        if (powerOfTwo) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        return t;
    }

    private static FloatBuffer floats(float[] data) {
        if (data == null) return null;
        FloatBuffer b = ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(data).position(0);
        return b;
    }

    private static ShortBuffer shorts(short[] data) {
        ShortBuffer b = ByteBuffer.allocateDirect(data.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        b.put(data).position(0);
        return b;
    }
}
