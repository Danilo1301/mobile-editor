package dev.m3de.editor;

import java.util.Map;
import java.util.Set;

import dev.m3de.core.scene.Scene;

/** Tudo que a thread de desenho precisa para um quadro. Não é alterado depois de publicado. */
final class RenderState {
    static final class Image {
        final int width, height;
        final byte[] rgba;

        Image(int width, int height, byte[] rgba) {
            this.width = width;
            this.height = height;
            this.rgba = rgba;
        }
    }

    Scene scene;
    /** Chave: nome da textura em minúsculas. */
    Map<String, Image> textures;
    float[] viewProjection;
    float[] viewDirection;
    float markerSize = 0.1f;
    int selected = -1;
    float[] pivot;
    boolean[] faces;
    boolean wireframe;
    /** Matriz de pré-visualização aplicada aos nós em {@code previewFrames} durante um arrasto. */
    float[] preview;
    Set<Integer> previewFrames;
}
