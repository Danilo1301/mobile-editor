package dev.m3de.editor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Pequenos atalhos para montar a interface sem bibliotecas externas. */
final class Ui {
    private Ui() {}

    interface TextAction {
        void accept(String text);
    }

    interface IndexAction {
        void accept(int index);
    }

    static int dp(Context c, int value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static void toast(Context c, String text) {
        Toast.makeText(c, text, Toast.LENGTH_LONG).show();
    }

    static Button button(ViewGroup parent, String text, Runnable action) {
        Button b = new Button(parent.getContext(), null, android.R.attr.buttonStyleSmall);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinWidth(dp(parent.getContext(), 44));
        b.setMinimumWidth(dp(parent.getContext(), 44));
        b.setOnClickListener(v -> action.run());
        parent.addView(b);
        return b;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 16);
        l.setPadding(p, p / 2, p, p / 2);
        return l;
    }

    static LinearLayout row(ViewGroup parent) {
        LinearLayout l = new LinearLayout(parent.getContext());
        l.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(l);
        return l;
    }

    static View scroll(View content) {
        ScrollView s = new ScrollView(content.getContext());
        s.addView(content);
        return s;
    }

    static EditText field(LinearLayout parent, String label, String value, boolean number) {
        TextView t = new TextView(parent.getContext());
        t.setText(label);
        parent.addView(t);
        EditText e = new EditText(parent.getContext());
        e.setSingleLine(true);
        e.setInputType(number
                ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // sem teclado em tela cheia na horizontal
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setText(value);
        parent.addView(e);
        return e;
    }

    static float number(EditText field) {
        try {
            float v = Float.parseFloat(field.getText().toString().trim().replace(',', '.'));
            if (Float.isNaN(v) || Float.isInfinite(v)) throw new NumberFormatException();
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Número inválido: " + field.getText());
        }
    }

    static void prompt(Activity a, String title, String value, TextAction action) {
        LinearLayout l = column(a);
        EditText e = field(l, "", value, false);
        new AlertDialog.Builder(a).setTitle(title).setView(l)
                .setPositiveButton("OK", (d, w) -> action.accept(e.getText().toString().trim()))
                .setNegativeButton("Cancelar", null).show();
    }

    static void choose(Activity a, String title, CharSequence[] items, IndexAction action) {
        new AlertDialog.Builder(a).setTitle(title)
                .setItems(items, (d, which) -> action.accept(which)).show();
    }

    static void confirm(Activity a, String message, Runnable action) {
        new AlertDialog.Builder(a).setMessage(message)
                .setPositiveButton("Sim", (d, w) -> action.run())
                .setNegativeButton("Não", null).show();
    }
}
