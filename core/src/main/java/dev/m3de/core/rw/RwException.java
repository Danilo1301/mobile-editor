package dev.m3de.core.rw;

/** Erro de leitura ou edição de um arquivo RenderWare, com mensagem pronta para mostrar ao usuário. */
public class RwException extends RuntimeException {
    public RwException(String message) {
        super(message);
    }
}
