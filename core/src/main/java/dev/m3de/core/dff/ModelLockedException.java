package dev.m3de.core.dff;

import dev.m3de.core.rw.RwException;

/** O autor do modelo o marcou como travado. O editor respeita a marca e não abre o arquivo. */
public final class ModelLockedException extends RwException {
    public ModelLockedException() {
        super("Este DFF foi travado pelo autor contra edição.");
    }
}
