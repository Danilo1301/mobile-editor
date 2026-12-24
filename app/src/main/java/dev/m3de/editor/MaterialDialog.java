package dev.m3de.editor;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import dev.m3de.core.dff.Material;
import dev.m3de.core.txd.TxdFile;
import dev.m3de.core.txd.TxdTexture;

/** Lista e edição dos materiais de uma peça. */
final class MaterialDialog {
    private final MainActivity activity;
    private final int frame;

    MaterialDialog(MainActivity activity, int frame) {
        this.activity = activity;
        this.frame = frame;
    }

    private List<Material> materials() {
        return activity.session.model().atomicAt(frame).geometry.materials;
    }

    void show() {
        LinearLayout list = Ui.column(activity);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Materiais")
                .setView(Ui.scroll(list)).setNegativeButton("Fechar", null).create();
        List<Material> materials = materials();
        for (int i = 0; i < materials.size(); i++) {
            Material m = materials.get(i);
            int[] c = m.color();
            final int index = i;
            String texture = m.textureName() == null ? "sem textura" : m.textureName();
            Button b = Ui.button(list, i + ":  " + texture + "   " + hex(c) + "  α" + c[3], () -> {
                dialog.dismiss();
                edit(index);
            });
            GradientDrawable swatch = new GradientDrawable();
            swatch.setColor(0xFF000000 | c[0] << 16 | c[1] << 8 | c[2]);
            int size = Ui.dp(activity, 20);
            swatch.setSize(size, size);
            swatch.setBounds(0, 0, size, size);
            b.setCompoundDrawables(swatch, null, null, null);
            b.setCompoundDrawablePadding(size / 2);
        }
        dialog.show();
    }

    private static String hex(int[] c) {
        return String.format("#%02X%02X%02X", c[0], c[1], c[2]);
    }

    private void edit(int index) {
        Material m = materials().get(index);
        int[] c = m.color();
        float[] surface = m.surface();
        LinearLayout l = Ui.column(activity);
        EditText color = Ui.field(l, "Cor (#RRGGBB)", hex(c), false);
        EditText alpha = Ui.field(l, "Opacidade (0 a 255)", String.valueOf(c[3]), true);
        EditText texture = Ui.field(l, "Textura (vazio = sem textura)",
                m.textureName() == null ? "" : m.textureName(), false);
        Ui.button(l, "Escolher textura do TXD", () -> {
            List<String> names = new ArrayList<>();
            for (TxdFile txd : activity.session.txds()) {
                for (TxdTexture t : txd.textures) if (!names.contains(t.name())) names.add(t.name());
            }
            if (names.isEmpty()) Ui.toast(activity, "Abra um TXD primeiro.");
            else Ui.choose(activity, "Textura", names.toArray(new CharSequence[0]),
                    i -> texture.setText(names.get(i)));
        });
        EditText ambient = null, specular = null, diffuse = null;
        if (surface != null) {
            ambient = Ui.field(l, "Ambiente", String.valueOf(surface[0]), true);
            specular = Ui.field(l, "Especular", String.valueOf(surface[1]), true);
            diffuse = Ui.field(l, "Difusa", String.valueOf(surface[2]), true);
        }
        final EditText fa = ambient, fs = specular, fd = diffuse;
        new AlertDialog.Builder(activity).setTitle("Material " + index).setView(Ui.scroll(l))
                .setPositiveButton("Aplicar", (d, w) -> {
                    try {
                        String code = color.getText().toString().trim().replace("#", "");
                        if (!code.matches("[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Cor inválida.");
                        int rgb = Integer.parseInt(code, 16);
                        int a = Math.max(0, Math.min(255, (int) Ui.number(alpha)));
                        String name = texture.getText().toString().trim();
                        if (name.length() > 31) throw new IllegalArgumentException("Nome de textura muito longo.");
                        float[] s = fa == null ? null : new float[]{Ui.number(fa), Ui.number(fs), Ui.number(fd)};
                        activity.edit(() -> {
                            Material target = materials().get(index);
                            target.setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, a);
                            target.setTextureName(name);
                            if (s != null) target.setSurface(s[0], s[1], s[2]);
                        });
                    } catch (IllegalArgumentException e) {
                        Ui.toast(activity, e.getMessage());
                    }
                })
                .setNegativeButton("Cancelar", null).show();
    }
}
