package dev.m3de.editor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.m3de.core.EditorSession;
import dev.m3de.core.dff.Atomic;
import dev.m3de.core.dff.DffModel;
import dev.m3de.core.dff.Geometry;
import dev.m3de.core.math.Mat4;
import dev.m3de.core.math.OrbitCamera;
import dev.m3de.core.obj.ObjIO;
import dev.m3de.core.scene.Scene;
import dev.m3de.core.txd.TxdFile;
import dev.m3de.core.txd.TxdTexture;

public final class MainActivity extends Activity implements ViewportView.Listener {
    private static final int PICK = 1;

    enum Tool { SELECT, MOVE, ROTATE, SCALE, FACES }

    interface UriAction {
        void accept(Uri uri) throws IOException;
    }

    final EditorSession session = new EditorSession();
    private final OrbitCamera camera = new OrbitCamera();

    private ViewportView viewport;
    private BoxOverlay box;
    private LinearLayout toolbar, toolRow, optionRow;
    private ListView tree;
    private TextView info;

    private Tool tool = Tool.SELECT;
    /** 0, 1, 2 = X, Y, Z; 3 = livre/todos. */
    private int axis = 3;
    private boolean moveFrame, boxMode, wireframe, hideExtras = true;
    private int selected = -1;
    private String selectedName = "";
    private boolean[] faces;
    private final Set<String> hidden = new HashSet<>();
    private Scene scene;
    private Map<String, RenderState.Image> images = new HashMap<>();
    private float[] preview, boxRect;
    private Set<Integer> previewFrames;
    private UriAction pending;
    private Uri dffUri;
    private String dffName = "modelo.dff", txdName = "modelo.txd";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        viewport = findViewById(R.id.viewport);
        box = findViewById(R.id.box);
        toolbar = findViewById(R.id.toolbar);
        toolRow = findViewById(R.id.tools);
        optionRow = findViewById(R.id.options);
        tree = findViewById(R.id.tree);
        info = findViewById(R.id.info);
        viewport.setListener(this);
        tree.setAdapter(new NodeAdapter());
        tree.setOnItemClickListener((parent, view, position, id) -> select(position));
        tree.setOnItemLongClickListener((parent, view, position, id) -> {
            select(position);
            nodeMenu();
            return true;
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        viewport.onResume();
    }

    @Override
    protected void onPause() {
        viewport.onPause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (session.dffChanged() || session.txdChanged()) {
            Ui.confirm(this, "Há alterações não salvas. Sair mesmo assim?", this::finish);
        } else {
            super.onBackPressed();
        }
    }

    // ---- estado e tela ----

    private DffModel model() {
        return session.model();
    }

    private void refresh() {
        DffModel m = model();
        if (m != null) {
            // índices mudam ao apagar, reorganizar ou desfazer: reencontra pelo nome
            if (selected >= m.frames.size() || selected >= 0 && !m.frames.get(selected).name().equals(selectedName)) {
                selected = -1;
                for (int i = 0; i < m.frames.size(); i++) {
                    if (!selectedName.isEmpty() && m.frames.get(i).name().equals(selectedName)) selected = i;
                }
            }
            Atomic a = selected < 0 ? null : m.atomicAt(selected);
            if (faces != null && (a == null || a.geometry.triangleCount() != faces.length)) faces = null;
            if (tool == Tool.FACES && faces == null && a != null) faces = new boolean[a.geometry.triangleCount()];
            Set<Integer> hiddenFrames = new HashSet<>();
            for (int i = 0; i < m.frames.size(); i++) {
                String name = m.frames.get(i).name();
                String lower = name.toLowerCase(Locale.ROOT);
                if (hidden.contains(name) || hideExtras && (lower.endsWith("_dam") || lower.endsWith("_vlo"))) {
                    hiddenFrames.add(i);
                }
            }
            scene = Scene.build(m, hiddenFrames);
        } else {
            scene = null;
            selected = -1;
            faces = null;
        }
        ((BaseAdapter) tree.getAdapter()).notifyDataSetChanged();
        buildBars();
        updateInfo();
        redraw();
    }

    private void redraw() {
        RenderState s = new RenderState();
        s.scene = scene;
        s.textures = images;
        int w = Math.max(1, viewport.getWidth()), h = Math.max(1, viewport.getHeight());
        s.viewProjection = camera.viewProjection(w, h);
        s.viewDirection = camera.axes()[2];
        s.markerSize = camera.unitsPerPixel(h) * 8;
        s.selected = selected;
        s.faces = faces == null ? null : faces.clone();
        s.wireframe = wireframe;
        s.preview = preview;
        s.previewFrames = previewFrames;
        if (selected >= 0 && tool != Tool.SELECT && tool != Tool.FACES && !model().isSkinned()) {
            float[] world = model().worldMatrix(selected);
            s.pivot = new float[]{world[12], world[13], world[14]};
        }
        viewport.show(s);
    }

    private void updateInfo() {
        if (model() == null) {
            info.setText("Toque em Arquivo → Abrir DFF");
            return;
        }
        String text = dffName + (session.dffChanged() ? " *" : "");
        if (selected >= 0) {
            text += "\n" + model().displayName(selected);
            Atomic a = model().atomicAt(selected);
            if (a != null) {
                Geometry g = a.geometry;
                text += "  •  " + g.vertexCount() + " vértices, " + g.triangleCount() + " faces, "
                        + g.materials.size() + " materiais" + (g.isSkinned() ? "  •  com esqueleto" : "");
            }
        }
        if (faces != null) {
            int n = 0;
            for (boolean f : faces) if (f) n++;
            text += "\n" + n + " face(s) selecionada(s)";
        }
        info.setText(text);
    }

    private void buildBars() {
        toolbar.removeAllViews();
        Ui.button(toolbar, "Arquivo", this::fileMenu);
        Ui.button(toolbar, "Peças", () -> {
            tree.setVisibility(tree.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });
        Ui.button(toolbar, "Desfazer", () -> history(true)).setEnabled(session.canUndo());
        Ui.button(toolbar, "Refazer", () -> history(false)).setEnabled(session.canRedo());
        Ui.button(toolbar, "Texturas", () -> new TextureDialog(this).show()).setEnabled(model() != null);
        Ui.button(toolbar, "Vista", this::viewMenu);
        Ui.button(toolbar, wireframe ? "Aramado ✓" : "Aramado", () -> {
            wireframe = !wireframe;
            refresh();
        });
        Ui.button(toolbar, hideExtras ? "_dam/_vlo ocultos" : "_dam/_vlo visíveis", () -> {
            hideExtras = !hideExtras;
            refresh();
        });

        toolRow.removeAllViews();
        optionRow.removeAllViews();
        if (model() == null) return;
        toolButton("Selecionar", Tool.SELECT);
        toolButton("Mover", Tool.MOVE);
        toolButton("Girar", Tool.ROTATE);
        toolButton("Escalar", Tool.SCALE);
        toolButton("Faces", Tool.FACES);
        Ui.button(toolRow, "Material", () -> withPart(() -> new MaterialDialog(this, selected).show()));
        Ui.button(toolRow, "UV", () -> withPart(() -> new UvDialog(this, selected).show()));
        Ui.button(toolRow, "Peça…", this::nodeMenu);

        if (tool == Tool.MOVE || tool == Tool.ROTATE || tool == Tool.SCALE) {
            String[] labels = {"X", "Y", "Z", tool == Tool.SCALE ? "Todos" : "Livre"};
            for (int i = 0; i < 4; i++) {
                if (tool == Tool.ROTATE && i == 3) continue;
                final int value = i;
                boolean active = axis == i || tool == Tool.ROTATE && axis == 3 && i == 2;
                Ui.button(optionRow, active ? "[" + labels[i] + "]" : labels[i], () -> {
                    axis = value;
                    refresh();
                });
            }
            if (tool != Tool.SCALE) {
                Ui.button(optionRow, moveFrame ? "Alvo: pivô + filhos" : "Alvo: só a malha", () -> {
                    moveFrame = !moveFrame;
                    refresh();
                });
            }
            Ui.button(optionRow, "Digitar valor", this::numericTransform);
        } else if (tool == Tool.FACES) {
            Ui.button(optionRow, boxMode ? "Caixa ✓" : "Caixa", () -> {
                boxMode = !boxMode;
                refresh();
            });
            Ui.button(optionRow, "Ligadas", () -> withFaces(() -> Scene.growConnected(scene.part(selected), faces)));
            Ui.button(optionRow, "Mesmo material", () -> withFaces(this::selectSameMaterial));
            Ui.button(optionRow, "Inverter", () -> withFaces(() -> {
                for (int i = 0; i < faces.length; i++) faces[i] = !faces[i];
            }));
            Ui.button(optionRow, "Limpar", () -> withFaces(() -> java.util.Arrays.fill(faces, false)));
            Ui.button(optionRow, "Destacar", this::detachFaces);
            Ui.button(optionRow, "Apagar faces", this::deleteFaces);
        }
    }

    private void toolButton(String label, Tool value) {
        Button b = Ui.button(toolRow, tool == value ? "[" + label + "]" : label, () -> {
            tool = value;
            faces = null;
            refresh();
        });
        b.setSelected(tool == value);
    }

    private void select(int frame) {
        selected = frame;
        selectedName = frame < 0 ? "" : model().frames.get(frame).name();
        faces = null;
        refresh();
    }

    private void withPart(Runnable action) {
        if (selected < 0 || model().atomicAt(selected) == null) Ui.toast(this, "Selecione uma peça com malha.");
        else action.run();
    }

    private void withFaces(Runnable action) {
        if (faces == null || scene.part(selected) == null) {
            Ui.toast(this, "Selecione uma peça visível.");
            return;
        }
        action.run();
        updateInfo();
        redraw();
    }

    private void selectSameMaterial() {
        Geometry g = model().atomicAt(selected).geometry;
        Set<Integer> wanted = new HashSet<>();
        for (int t = 0; t < faces.length; t++) if (faces[t]) wanted.add(g.triangleMaterial[t]);
        for (int t = 0; t < faces.length; t++) if (wanted.contains(g.triangleMaterial[t])) faces[t] = true;
    }

    private void detachFaces() {
        if (faces == null) return;
        boolean[] selection = faces.clone();
        int source = selected;
        Ui.prompt(this, "Nome da nova peça", model().freeName(model().frames.get(source).name() + "_parte"), name -> {
            int[] created = {-1};
            if (edit(() -> created[0] = model().detach(source, selection, name))) select(created[0]);
        });
    }

    private void deleteFaces() {
        if (faces == null) return;
        boolean[] selection = faces.clone();
        int part = selected;
        Ui.confirm(this, "Apagar as faces selecionadas?", () -> {
            if (edit(() -> model().deleteFaces(part, selection))) {
                faces = null;
                refresh();
            }
        });
    }

    /** Aplica uma alteração com desfazer; mostra o motivo se ela não for possível. */
    boolean edit(EditorSession.Edit change) {
        try {
            session.editModel(change);
            return true;
        } catch (RuntimeException e) {
            Ui.toast(this, String.valueOf(e.getMessage()));
            return false;
        } finally {
            refresh();
        }
    }

    boolean editTextures(EditorSession.Edit change) {
        try {
            session.editTextures(change);
            return true;
        } catch (RuntimeException e) {
            Ui.toast(this, String.valueOf(e.getMessage()));
            return false;
        } finally {
            reloadTextures();
            refresh();
        }
    }

    void reloadTextures() {
        Map<String, RenderState.Image> next = new HashMap<>();
        List<TxdFile> txds = session.txds();
        // do último para o primeiro: o TXD principal tem prioridade
        for (int i = txds.size() - 1; i >= 0; i--) {
            for (TxdTexture t : txds.get(i).textures) {
                if (t.unsupportedReason() != null) continue;
                try {
                    next.put(t.name().toLowerCase(Locale.ROOT),
                            new RenderState.Image(t.width(), t.height(), t.rgba()));
                } catch (RuntimeException e) {
                    Ui.toast(this, t.name() + ": " + e.getMessage());
                }
            }
        }
        images = next;
    }

    private void history(boolean undo) {
        if (undo) session.undo();
        else session.redo();
        faces = null;
        reloadTextures();
        refresh();
    }

    // ---- toque na área 3D ----

    @Override
    public boolean onDragStart(float x, float y) {
        if (model() == null || selected < 0) return false;
        if (tool == Tool.FACES) return boxMode && faces != null;
        if (tool == Tool.SELECT) return false;
        if (!canTransform()) return false;
        previewFrames = new HashSet<>();
        previewFrames.add(selected);
        if (targetsFrame()) {
            for (int i = selected + 1; i < model().frames.size(); i++) {
                if (previewFrames.contains(model().frames.get(i).parent)) previewFrames.add(i);
            }
        }
        return true;
    }

    private boolean canTransform() {
        String problem = null;
        if (model().isSkinned()) problem = "Mover/girar/escalar não é suportado em modelo com esqueleto.";
        else if (tool == Tool.SCALE && model().atomicAt(selected) == null) problem = "Dummies não podem ser escalados.";
        if (problem != null) Ui.toast(this, problem);
        return problem == null;
    }

    private boolean targetsFrame() {
        return model().atomicAt(selected) == null || moveFrame && tool != Tool.SCALE;
    }

    @Override
    public void onDrag(float x0, float y0, float x, float y) {
        if (tool == Tool.FACES) {
            box.show(x0, y0, x, y);
            boxRect = new float[]{x0, y0, x, y};
            return;
        }
        preview = dragTransform(x - x0, y - y0);
        redraw();
    }

    /** Transformação no mundo correspondente a um arrasto de (dx, dy) pixels. */
    private float[] dragTransform(float dx, float dy) {
        float[] world = model().worldMatrix(selected);
        float[] pivot = {world[12], world[13], world[14]};
        float unit = camera.unitsPerPixel(viewport.getHeight());
        float[][] screen = camera.axes();
        if (tool == Tool.MOVE) {
            float[] delta = new float[3];
            if (axis == 3) {
                for (int i = 0; i < 3; i++) delta[i] = (screen[0][i] * dx - screen[1][i] * dy) * unit;
            } else {
                // projeta o arrasto na direção em que o eixo aparece na tela
                float sx = screen[0][axis], sy = -screen[1][axis], length = sx * sx + sy * sy;
                delta[axis] = length > 0.05f ? (dx * sx + dy * sy) / length * unit : -dy * unit;
            }
            return Mat4.translation(delta[0], delta[1], delta[2]);
        }
        if (tool == Tool.ROTATE) {
            return Mat4.around(Mat4.rotation(axis == 3 ? 2 : axis, dx * 0.4f), pivot);
        }
        float f = (float) Math.exp((dx - dy) * 0.003f);
        return Mat4.around(Mat4.scaling(
                axis == 0 || axis == 3 ? f : 1,
                axis == 1 || axis == 3 ? f : 1,
                axis == 2 || axis == 3 ? f : 1), pivot);
    }

    @Override
    public void onDragEnd(boolean commit) {
        if (tool == Tool.FACES) {
            box.hide();
            if (commit && boxRect != null && faces != null && scene.part(selected) != null) {
                Scene.boxSelect(scene.part(selected), camera, viewport.getWidth(), viewport.getHeight(),
                        boxRect[0], boxRect[1], boxRect[2], boxRect[3], faces);
                updateInfo();
                redraw();
            }
            boxRect = null;
            return;
        }
        float[] transform = preview;
        preview = null;
        previewFrames = null;
        if (commit && transform != null) applyTransform(transform);
        else redraw();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        UriAction action = pending;
        pending = null;
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null || action == null) return;
        try {
            action.accept(data.getData());
        } catch (IOException | RuntimeException e) {
            new AlertDialog.Builder(this).setTitle("Não deu certo").setMessage(String.valueOf(e.getMessage()))
                    .setPositiveButton("OK", null).show();
        }
    }

    private void applyTransform(float[] transform) {
        int frame = selected;
        boolean asFrame = targetsFrame();
        edit(() -> {
            DffModel m = model();
            float[] world = m.worldMatrix(frame);
            if (asFrame) {
                int parent = m.frames.get(frame).parent;
                float[] parentWorld = parent < 0 ? Mat4.identity() : m.worldMatrix(parent);
                m.frames.get(frame).setLocalMatrix(
                        Mat4.mul(Mat4.invertAffine(parentWorld), Mat4.mul(transform, world)));
            } else {
                m.atomicAt(frame).geometry.transform(
                        Mat4.mul(Mat4.invertAffine(world), Mat4.mul(transform, world)));
            }
        });
    }

    private void numericTransform() {
        if (selected < 0) {
            Ui.toast(this, "Selecione uma peça ou dummy.");
            return;
        }
        if (!canTransform()) return;
        LinearLayout l = Ui.column(this);
        String start = tool == Tool.SCALE ? "1" : "0";
        EditText x = Ui.field(l, "X", start, true);
        EditText y = Ui.field(l, "Y", start, true);
        EditText z = Ui.field(l, "Z", start, true);
        String title = tool == Tool.MOVE ? "Mover (unidades)" : tool == Tool.ROTATE ? "Girar (graus)" : "Escalar (fator)";
        new AlertDialog.Builder(this).setTitle(title).setView(Ui.scroll(l))
                .setPositiveButton("Aplicar", (d, w) -> {
                    try {
                        float a = Ui.number(x), b = Ui.number(y), c = Ui.number(z);
                        float[] world = model().worldMatrix(selected);
                        float[] pivot = {world[12], world[13], world[14]};
                        float[] t;
                        if (tool == Tool.MOVE) {
                            t = Mat4.translation(a, b, c);
                        } else if (tool == Tool.ROTATE) {
                            t = Mat4.around(Mat4.mul(Mat4.rotation(2, c),
                                    Mat4.mul(Mat4.rotation(1, b), Mat4.rotation(0, a))), pivot);
                        } else {
                            if (a == 0 || b == 0 || c == 0) throw new IllegalArgumentException("Escala não pode ser zero.");
                            t = Mat4.around(Mat4.scaling(a, b, c), pivot);
                        }
                        applyTransform(t);
                    } catch (IllegalArgumentException e) {
                        Ui.toast(this, e.getMessage());
                    }
                })
                .setNegativeButton("Cancelar", null).show();
    }

    @Override
    public void onTap(float x, float y) {
        if (scene == null) return;
        int w = viewport.getWidth(), h = viewport.getHeight();
        if (tool == Tool.FACES && faces != null) {
            Scene.Hit hit = scene.pick(camera.ray(x, y, w, h), selected);
            if (hit.triangle >= 0) {
                faces[hit.triangle] = !faces[hit.triangle];
                updateInfo();
                redraw();
            }
            return;
        }
        int dummy = scene.pickDummy(camera, x, y, w, h, Ui.dp(this, 20));
        select(dummy >= 0 ? dummy : scene.pick(camera.ray(x, y, w, h), -1).frame);
    }

    @Override
    public void onOrbit(float dx, float dy) {
        camera.orbit(dx, dy);
        redraw();
    }

    @Override
    public void onPanZoom(float dx, float dy, float factor) {
        camera.pan(dx, dy, viewport.getHeight());
        camera.zoom(factor);
        redraw();
    }

    @Override
    public void onResized() {
        redraw();
    }

    // ---- menus ----

    private void viewMenu() {
        String[] items = {"Enquadrar tudo", "Frente", "Trás", "Direita", "Esquerda", "Cima", "Baixo", "Mostrar peças ocultas"};
        float[][] angles = {{90, 0}, {-90, 0}, {0, 0}, {180, 0}, {-90, 89.5f}, {-90, -89.5f}};
        Ui.choose(this, "Vista", items, which -> {
            if (which == 0 && scene != null) camera.frame(scene.bounds());
            else if (which >= 1 && which <= 6) {
                camera.yaw = angles[which - 1][0];
                camera.pitch = angles[which - 1][1];
            } else if (which == 7) {
                hidden.clear();
            }
            refresh();
        });
    }

    private void fileMenu() {
        String[] items = {"Abrir DFF", "Abrir TXD do modelo", "Adicionar TXD extra (só visualizar)",
                "Salvar DFF", "Salvar DFF como…", "Salvar TXD como…", "Exportar tudo em OBJ",
                "Reparar nomes repetidos ou vazios", "Sobre"};
        Ui.choose(this, "Arquivo", items, which -> {
            if (which == 0) openDff();
            else if (which == 1 || which == 2) openTxd(which == 1);
            else if (which == 8) about();
            else if (model() == null) Ui.toast(this, "Abra um DFF primeiro.");
            else if (which == 3) saveDff();
            else if (which == 4) saveDffAs();
            else if (which == 5) saveTxd();
            else if (which == 6) exportObj(-1);
            else {
                int[] fixed = {0};
                if (edit(() -> fixed[0] = model().repairNames())) Ui.toast(this, fixed[0] + " nome(s) corrigido(s).");
            }
        });
    }

    private void about() {
        new AlertDialog.Builder(this).setTitle("Mobile 3D Editor")
                .setMessage("Editor de DFF/TXD do GTA San Andreas para Android.\nLicença GPL-3.0.\n"
                        + "Formato conferido com o DragonFF, de Parik.")
                .setPositiveButton("OK", null).show();
    }

    void pick(Intent intent, UriAction action) {
        pending = action;
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, PICK);
    }

    void open(UriAction action) {
        pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), action);
    }

    void create(String name, UriAction action) {
        pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, name), action);
    }

    private void openDff() {
        Runnable go = () -> open(uri -> {
            byte[] data = Documents.read(getContentResolver(), uri);
            session.openModel(data);
            dffUri = uri;
            dffName = Documents.name(getContentResolver(), uri);
            txdName = dffName.replaceAll("(?i)\\.dff$", "") + ".txd";
            selected = -1;
            selectedName = "";
            faces = null;
            hidden.clear();
            tool = Tool.SELECT;
            reloadTextures();
            refresh();
            camera.yaw = 45;
            camera.pitch = 20;
            camera.frame(scene.bounds());
            redraw();
            Ui.toast(this, "Modelo aberto. Agora abra o TXD para ver as texturas.");
        });
        if (session.dffChanged() || session.txdChanged()) {
            Ui.confirm(this, "Descartar as alterações não salvas?", go);
        } else {
            go.run();
        }
    }

    private void openTxd(boolean main) {
        if (model() == null) {
            Ui.toast(this, "Abra o DFF primeiro.");
            return;
        }
        open(uri -> {
            byte[] data = Documents.read(getContentResolver(), uri);
            if (main) {
                if (session.txdChanged()) throw new IOException("Salve o TXD atual antes de trocar.");
                session.openTxd(data);
                txdName = Documents.name(getContentResolver(), uri);
            } else {
                session.addExtraTxd(data);
            }
            reloadTextures();
            refresh();
        });
    }

    private void saveDff() {
        if (dffUri == null) {
            saveDffAs();
            return;
        }
        Ui.confirm(this, "Substituir " + dffName + "?\nGuarde uma cópia do original antes.", () -> {
            try {
                Documents.write(getContentResolver(), dffUri, model().save());
                saved();
            } catch (IOException | RuntimeException e) {
                Ui.toast(this, "Não foi possível substituir. Use \"Salvar DFF como…\". " + e.getMessage());
            }
        });
    }

    private void saveDffAs() {
        create(dffName, uri -> {
            Documents.write(getContentResolver(), uri, model().save());
            dffUri = uri;
            dffName = Documents.name(getContentResolver(), uri);
            saved();
        });
    }

    private void saved() {
        session.markDffSaved();
        updateInfo();
        Ui.toast(this, "DFF salvo.");
    }

    private void saveTxd() {
        if (session.mainTxd() == null) {
            Ui.toast(this, "Nenhum TXD do modelo aberto.");
            return;
        }
        create(txdName, uri -> {
            Documents.write(getContentResolver(), uri, session.mainTxd().save());
            session.markTxdSaved();
            Ui.toast(this, "TXD salvo.");
        });
    }

    private void exportObj(int frame) {
        String name = frame < 0 ? dffName.replaceAll("(?i)\\.dff$", "") : model().displayName(frame);
        create(name + ".obj", uri -> {
            byte[] data = ObjIO.export(model(), frame).getBytes(StandardCharsets.UTF_8);
            Documents.write(getContentResolver(), uri, data);
            Ui.toast(this, "OBJ exportado.");
        });
    }

    private void nodeMenu() {
        if (model() == null || selected < 0) {
            Ui.toast(this, "Selecione um item.");
            return;
        }
        int frame = selected;
        boolean hasMesh = model().atomicAt(frame) != null;
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        add(labels, actions, "Renomear", () -> Ui.prompt(this, "Novo nome", model().frames.get(frame).name(), name -> {
            if (edit(() -> model().rename(frame, name))) select(frame);
        }));
        add(labels, actions, hidden.contains(model().frames.get(frame).name()) ? "Mostrar" : "Ocultar", () -> {
            String name = model().frames.get(frame).name();
            if (!hidden.remove(name)) hidden.add(name);
            refresh();
        });
        if (hasMesh) {
            add(labels, actions, "Duplicar", () -> created(() -> model().duplicatePart(frame)));
            add(labels, actions, "Unir outra peça nesta", () -> chooseFrame("Unir qual peça?", true, frame,
                    from -> {
                        if (edit(() -> model().attach(frame, from))) select(selected);
                    }));
            add(labels, actions, "Substituir malha por OBJ", () -> open(uri -> {
                ObjIO.Mesh mesh = ObjIO.parse(new String(
                        Documents.read(getContentResolver(), uri), StandardCharsets.UTF_8));
                edit(() -> ObjIO.replacePart(model(), frame, mesh));
            }));
            add(labels, actions, "Exportar esta peça (OBJ)", () -> exportObj(frame));
        }
        add(labels, actions, "Novo dummy filho", () -> Ui.prompt(this, "Nome do dummy", model().freeName("dummy"),
                name -> created(() -> model().addDummy(frame, name))));
        add(labels, actions, "Importar peça de outro DFF", () -> open(uri -> {
            DffModel donor = DffModel.load(Documents.read(getContentResolver(), uri));
            List<Integer> frames = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (Atomic a : donor.atomics) {
                frames.add(a.frame);
                names.add(donor.displayName(a.frame));
            }
            Ui.choose(this, "Importar qual peça?", names.toArray(new CharSequence[0]),
                    i -> created(() -> model().importPart(donor, frames.get(i), frame)));
        }));
        add(labels, actions, "Mover para outro pai", () -> chooseFrame("Novo pai", false, frame, parent -> {
            int[] moved = {-1};
            if (edit(() -> moved[0] = model().reparent(frame, parent))) select(moved[0]);
        }));
        add(labels, actions, "Apagar (com filhos)", () -> Ui.confirm(this,
                "Apagar " + model().displayName(frame) + " e tudo que está dentro?", () -> {
                    if (edit(() -> model().deleteFrame(frame))) select(-1);
                }));
        Ui.choose(this, model().displayName(frame), labels.toArray(new CharSequence[0]), i -> actions.get(i).run());
    }

    private static void add(List<String> labels, List<Runnable> actions, String label, Runnable action) {
        labels.add(label);
        actions.add(action);
    }

    private interface Creation {
        int run();
    }

    private void created(Creation creation) {
        int[] frame = {-1};
        if (edit(() -> frame[0] = creation.run())) select(frame[0]);
    }

    private void chooseFrame(String title, boolean meshOnly, int except, Ui.IndexAction action) {
        List<Integer> frames = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < model().frames.size(); i++) {
            if (i == except || meshOnly && model().atomicAt(i) == null) continue;
            frames.add(i);
            names.add(model().displayName(i));
        }
        Ui.choose(this, title, names.toArray(new CharSequence[0]), i -> action.accept(frames.get(i)));
    }

    /** A hierarquia como lista recuada; a ordem dos frames já garante pais antes dos filhos. */
    private final class NodeAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return model() == null ? 0 : model().frames.size();
        }

        @Override
        public Object getItem(int position) {
            return position;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            TextView row = (TextView) convert;
            if (row == null) row = (TextView) getLayoutInflater().inflate(R.layout.row_node, parent, false);
            int depth = 0;
            for (int i = model().frames.get(position).parent; i >= 0; i = model().frames.get(i).parent) depth++;
            String mark = model().atomicAt(position) != null ? "■ " : "+ ";
            boolean off = hidden.contains(model().frames.get(position).name());
            row.setText(mark + model().displayName(position) + (off ? "  (oculto)" : ""));
            row.setPadding(Ui.dp(MainActivity.this, 6 + depth * 10), row.getPaddingTop(), 4, row.getPaddingBottom());
            row.setBackgroundColor(position == selected ? 0xFF5A4520 : 0);
            row.setAlpha(off ? 0.5f : 1);
            return row;
        }
    }
}
