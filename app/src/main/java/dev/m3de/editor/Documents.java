package dev.m3de.editor;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Leitura e gravação pelo seletor de arquivos do Android. */
final class Documents {
    private static final int LIMIT = 64 * 1024 * 1024;

    private Documents() {}

    static byte[] read(ContentResolver resolver, Uri uri) throws IOException {
        try (InputStream in = resolver.openInputStream(uri)) {
            if (in == null) throw new IOException("Não foi possível abrir o arquivo.");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) {
                if (out.size() + n > LIMIT) throw new IOException("Arquivo grande demais.");
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    static void write(ContentResolver resolver, Uri uri, byte[] data) throws IOException {
        try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("Não foi possível gravar o arquivo.");
            out.write(data);
        }
    }

    static String name(ContentResolver resolver, Uri uri) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // alguns provedores não informam o nome
        }
        return "arquivo";
    }
}
