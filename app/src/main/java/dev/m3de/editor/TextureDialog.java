package dev.m3de.editor;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.widget.Button;
import android.widget.LinearLayout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

import dev.m3de.core.txd.TxdFile;
import dev.m3de.core.txd.TxdTexture;

/** Texturas do TXD do modelo: ver, exportar PNG, substituir, adicionar e remover. */
final class TextureDialog {
    private final MainActivity activity;

    TextureDialog(MainActivity activity) {
        this.activity = activity;
    }

    void show() {
        if (activity.session.mainTxd() == null) {
            Ui.toast(activity, "Abra o TXD do modelo em Arquivo.");
            return;
        }
        LinearLayout list = Ui.column(activity);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Texturas do TXD")
                .setView(Ui.scroll(list)).setNegativeButton("Fechar", null).create();
        Ui.button(list, "+ Adicionar imagem", () -> {
            dialog.dismiss();
            activity.open(uri -> {
                String file = Documents.name(activity.getContentResolver(), uri);
                String suggestion = file.replaceAll("\\.[^.]*$", "");
                Bitmap image = decode(uri);
                Ui.prompt(activity, "Nome da textura", suggestion, name -> put(name, image));
            });
        });
        for (TxdTexture t : activity.session.mainTxd().textures) {
            String name = t.name();
            Button b = Ui.button(list, name + "  " + t.width() + "x" + t.height() + "  " + t.formatName(), () -> {
                dialog.dismiss();
                options(name);
            });
            if (t.unsupportedReason() == null) {
                int size = Ui.dp(activity, 48);
                BitmapDrawable thumbnail = new BitmapDrawable(activity.getResources(), bitmap(t, true));
                thumbnail.setBounds(0, 0, size, size);
                b.setCompoundDrawables(thumbnail, null, null, null);
                b.setCompoundDrawablePadding(size / 4);
            }
        }
        dialog.show();
    }

    private void options(String name) {
        Ui.choose(activity, name, new String[]{"Substituir por imagem", "Exportar PNG", "Remover do TXD"}, which -> {
            if (which == 0) {
                activity.open(uri -> put(name, decode(uri)));
            } else if (which == 1) {
                activity.create(name + ".png", uri -> {
                    TxdTexture t = activity.session.mainTxd().find(name);
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    bitmap(t, false).compress(Bitmap.CompressFormat.PNG, 100, png);
                    Documents.write(activity.getContentResolver(), uri, png.toByteArray());
                    Ui.toast(activity, "PNG exportado.");
                });
            } else {
                Ui.confirm(activity, "Remover " + name + " do TXD?", () -> activity.editTextures(() -> {
                    TxdFile txd = activity.session.mainTxd();
                    txd.remove(txd.find(name));
                }));
            }
        });
    }

    /** A miniatura precisa de alfa pré-multiplicado para ser desenhada; o PNG exportado, não. */
    private static Bitmap bitmap(TxdTexture t, boolean forScreen) {
        byte[] rgba = t.rgba();
        if (forScreen) {
            int[] argb = new int[t.width() * t.height()];
            for (int i = 0; i < argb.length; i++) {
                argb[i] = (rgba[i * 4 + 3] & 255) << 24 | (rgba[i * 4] & 255) << 16
                        | (rgba[i * 4 + 1] & 255) << 8 | rgba[i * 4 + 2] & 255;
            }
            return Bitmap.createBitmap(argb, t.width(), t.height(), Bitmap.Config.ARGB_8888);
        }
        Bitmap b = Bitmap.createBitmap(t.width(), t.height(), Bitmap.Config.ARGB_8888);
        b.setPremultiplied(false);
        b.copyPixelsFromBuffer(ByteBuffer.wrap(rgba));
        return b;
    }

    private Bitmap decode(Uri uri) throws IOException {
        byte[] data = Documents.read(activity.getContentResolver(), uri);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0) throw new IOException("Não é uma imagem.");
        if (options.outWidth > 2048 || options.outHeight > 2048) throw new IOException("Imagem maior que 2048.");
        options.inJustDecodeBounds = false;
        options.inPremultiplied = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap image = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (image == null || image.getConfig() != Bitmap.Config.ARGB_8888) {
            throw new IOException("Não foi possível ler a imagem.");
        }
        return image;
    }

    private void put(String name, Bitmap image) {
        ByteBuffer pixels = ByteBuffer.allocate(image.getWidth() * image.getHeight() * 4);
        image.copyPixelsToBuffer(pixels);
        activity.editTextures(() -> activity.session.mainTxd()
                .put(name, pixels.array(), image.getWidth(), image.getHeight()));
    }
}
