package dev.m3de.core;

import dev.m3de.core.dff.DffModel;
import dev.m3de.core.txd.TxdFile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Modelo e texturas abertos, com desfazer/refazer. Cada passo guarda uma cópia dos arquivos,
 * o que é simples e confiável para os tamanhos de arquivo do jogo.
 */
public final class EditorSession {
    private static final int MAX_STEPS = 30;
    private static final long MAX_BYTES = 48L * 1024 * 1024;

    private static final class Snapshot {
        byte[] dff;
        byte[] txd;

        long size() {
            return (long) (dff == null ? 0 : dff.length) + (txd == null ? 0 : txd.length);
        }
    }

    private DffModel model;
    private TxdFile mainTxd;
    private final List<TxdFile> extraTxds = new ArrayList<>();
    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private final Deque<Snapshot> redo = new ArrayDeque<>();
    private boolean dffChanged, txdChanged;

    public DffModel model() { return model; }
    /** O TXD do modelo, que é o editado e salvo; pode ser null. */
    public TxdFile mainTxd() { return mainTxd; }

    /** Todos os TXDs abertos, o do modelo primeiro. Os extras servem só para visualização. */
    public List<TxdFile> txds() {
        List<TxdFile> all = new ArrayList<>();
        if (mainTxd != null) all.add(mainTxd);
        all.addAll(extraTxds);
        return all;
    }
    public boolean dffChanged() { return dffChanged; }
    public boolean txdChanged() { return txdChanged; }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public void openModel(byte[] dff) {
        DffModel loaded = DffModel.load(dff);
        model = loaded;
        mainTxd = null;
        extraTxds.clear();
        undo.clear();
        redo.clear();
        dffChanged = txdChanged = false;
    }

    public void openTxd(byte[] bytes) {
        mainTxd = TxdFile.load(bytes);
        txdChanged = false;
        undo.clear();
        redo.clear();
    }

    public void addExtraTxd(byte[] bytes) {
        extraTxds.add(TxdFile.load(bytes));
    }

    public void markDffSaved() { dffChanged = false; }
    public void markTxdSaved() { txdChanged = false; }

    public interface Edit {
        void run();
    }

    /** Executa uma alteração no modelo; se ela falhar, o estado anterior é restaurado. */
    public void editModel(Edit edit) {
        apply(edit);
        dffChanged = true;
    }

    public void editTextures(Edit edit) {
        apply(edit);
        txdChanged = true;
    }

    private void apply(Edit edit) {
        Snapshot before = take();
        try {
            edit.run();
        } catch (RuntimeException e) {
            restore(before);
            throw e;
        }
        undo.push(before);
        redo.clear();
        long total = 0;
        for (Snapshot s : undo) total += s.size();
        while (undo.size() > 1 && (undo.size() > MAX_STEPS || total > MAX_BYTES)) total -= undo.removeLast().size();
    }

    public void undo() {
        if (undo.isEmpty()) return;
        redo.push(take());
        restore(undo.pop());
        dffChanged = txdChanged = true;
    }

    public void redo() {
        if (redo.isEmpty()) return;
        undo.push(take());
        restore(redo.pop());
        dffChanged = txdChanged = true;
    }

    private Snapshot take() {
        Snapshot s = new Snapshot();
        if (model != null) s.dff = model.save();
        if (mainTxd != null) s.txd = mainTxd.save();
        return s;
    }

    private void restore(Snapshot s) {
        if (s.dff != null) model = DffModel.load(s.dff);
        if (s.txd != null) mainTxd = TxdFile.load(s.txd);
    }
}
