package dev.m3de.core.dff;

import dev.m3de.core.rw.Chunk;

/** Liga uma geometria a um frame. */
public final class Atomic {
    final Chunk chunk;
    public int frame;
    public Geometry geometry;
    int flags;
    int unused;

    Atomic(Chunk chunk) {
        this.chunk = chunk;
    }
}
