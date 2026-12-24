package dev.m3de.editor;

import android.app.AlertDialog;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import java.util.ArrayList;
import java.util.List;

import dev.m3de.core.dff.Geometry;

/** Espelhar, girar, mover e escalar o mapeamento UV de uma peça ou de um material. */
final class UvDialog {
    private final MainActivity activity;
    private final int frame;

    UvDialog(MainActivity activity, int frame) {
        this.activity = activity;
        this.frame = frame;
    }

    private Geometry geometry() {
        return activity.session.model().atomicAt(frame).geometry;
    }

    void show() {
        Geometry g = geometry();
        if (g.uvs.length == 0) {
            Ui.toast(activity, "Esta peça não tem UV.");
            return;
        }
        LinearLayout l = Ui.column(activity);
        List<String> names = new ArrayList<>();
        names.add("Todos os materiais");
        for (int i = 0; i < g.materials.size(); i++) {
            String t = g.materials.get(i).textureName();
            names.add("Material " + i + (t == null ? "" : " - " + t));
        }
        Spinner material = new Spinner(activity);
        material.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, names));
        l.addView(material);

        LinearLayout quick = Ui.row(l);
        Ui.button(quick, "Espelhar U", () -> apply(material, -1, 1, 0, 0, 0));
        Ui.button(quick, "Espelhar V", () -> apply(material, 1, -1, 0, 0, 0));
        Ui.button(quick, "Girar 90°", () -> apply(material, 1, 1, 90, 0, 0));

        EditText su = Ui.field(l, "Escala U", "1", true);
        EditText sv = Ui.field(l, "Escala V", "1", true);
        EditText mu = Ui.field(l, "Mover U", "0", true);
        EditText mv = Ui.field(l, "Mover V", "0", true);
        new AlertDialog.Builder(activity).setTitle("UV").setView(Ui.scroll(l))
                .setPositiveButton("Aplicar valores", (d, w) -> {
                    try {
                        apply(material, Ui.number(su), Ui.number(sv), 0, Ui.number(mu), Ui.number(mv));
                    } catch (IllegalArgumentException e) {
                        Ui.toast(activity, e.getMessage());
                    }
                })
                .setNegativeButton("Fechar", null).show();
    }

    private void apply(Spinner material, float su, float sv, float rotate, float mu, float mv) {
        int which = material.getSelectedItemPosition() - 1;
        activity.edit(() -> {
            Geometry g = geometry();
            g.transformUv(which, 0, su, sv, rotate, mu, mv);
        });
    }
}
