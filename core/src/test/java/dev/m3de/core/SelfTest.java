package dev.m3de.core;

import dev.m3de.core.dff.DffModel;
import dev.m3de.core.dff.Geometry;
import dev.m3de.core.dff.ModelLockedException;
import dev.m3de.core.math.Mat4;
import dev.m3de.core.math.OrbitCamera;
import dev.m3de.core.scene.Scene;
import dev.m3de.core.obj.ObjIO;
import dev.m3de.core.rw.Chunk;
import dev.m3de.core.rw.In;
import dev.m3de.core.txd.TxdFile;
import dev.m3de.core.txd.TxdTexture;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Teste sem bibliotecas externas. Recebe a pasta com arquivos .dff/.txd;
 * o segundo argumento, opcional, é onde gravar os arquivos editados para conferência.
 */
public final class SelfTest {
    private static int checks, failures;
    private static File outDir;

    public static void main(String[] args) throws IOException {
        File dir = new File(args.length > 0 ? args[0] : "models");
        outDir = args.length > 1 ? new File(args[1]) : null;
        File[] files = dir.listFiles();
        if (files == null) throw new IOException("Pasta não encontrada: " + dir);
        Arrays.sort(files);
        for (File f : files) {
            byte[] bytes = Files.readAllBytes(f.toPath());
            if (f.getName().endsWith(".dff")) model(f.getName(), bytes);
            else if (f.getName().endsWith(".txd")) textures(f.getName(), bytes);
        }
        System.out.println(checks + " verificações, " + failures + " falha(s)");
        System.exit(failures == 0 && checks > 0 ? 0 : 1);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FALHOU: " + what);
        }
    }

    private static void model(String name, byte[] original) throws IOException {
        DffModel m = DffModel.load(original);
        int tris = 0, verts = 0;
        for (Geometry g : m.geometries()) {
            tris += g.triangleCount();
            verts += g.vertexCount();
        }
        System.out.println(name + ": " + m.frames.size() + " frames, " + m.atomics.size() + " peças, "
                + verts + " vértices, " + tris + " triângulos" + (m.isSkinned() ? ", com esqueleto" : ""));

        check(Arrays.equals(original, m.save()), name + " salvar sem editar é idêntico");
        for (Geometry g : m.geometries()) if (g.readOnlyReason() == null) g.commit();
        check(Arrays.equals(original, m.save()), name + " recodificar as malhas é idêntico");
        windingMatches(name, original);
        lock(name, original);

        picking(name, m);

        EditorSession s = new EditorSession();
        s.openModel(original);
        int frame = largestPart(s.model());
        Geometry g = s.model().atomicAt(frame).geometry;
        final int faces = g.triangleCount();

        if (s.model().isSkinned()) {
            try {
                s.editModel(() -> s.model().atomicAt(frame).geometry.transform(Mat4.scaling(2, 2, 2)));
                check(false, name + " deveria recusar escala em malha com esqueleto");
            } catch (RuntimeException e) {
                check(true, "");
            }
            s.editModel(() -> s.model().atomicAt(frame).geometry.transformUv(-1, 0, -1, 1, 0, 0, 0));
            s.undo();
            check(Arrays.equals(original, s.model().save()), name + " desfazer UV volta ao original");
            return;
        }

        s.editModel(() -> s.model().rename(frame, "teste_nome"));
        check(s.model().frames.get(frame).name().equals("teste_nome"), name + " renomear");

        float[] before = s.model().atomicAt(frame).geometry.center();
        s.editModel(() -> s.model().atomicAt(frame).geometry.transform(Mat4.translation(1, 2, 3)));
        float[] after = DffModel.load(s.model().save()).atomicAt(frame).geometry.center();
        check(Math.abs(after[0] - before[0] - 1) < 1e-4 && Math.abs(after[2] - before[2] - 3) < 1e-4, name + " mover");

        final int[] made = new int[1];
        boolean[] half = new boolean[faces];
        for (int i = 0; i < faces / 2; i++) half[i] = true;
        s.editModel(() -> made[0] = s.model().detach(frame, half, "destacada"));
        DffModel r = DffModel.load(s.model().save());
        check(r.atomicAt(made[0]).geometry.triangleCount() == faces / 2
                && r.atomicAt(frame).geometry.triangleCount() == faces - faces / 2, name + " destacar faces");
        binMeshConsistent(name + " após destacar", r);
        write(name.replace(".dff", "_destacado.dff"), s.model().save());

        s.editModel(() -> s.model().attach(frame, made[0]));
        r = DffModel.load(s.model().save());
        check(r.atomicAt(frame).geometry.triangleCount() == faces, name + " unir de volta");
        check(r.atomicAt(made[0]) == null, name + " peça unida sai da lista");
        binMeshConsistent(name + " após unir", r);

        int count = s.model().atomics.size();
        s.editModel(() -> made[0] = s.model().duplicatePart(frame));
        check(s.model().atomics.size() == count + 1, name + " duplicar");
        s.editModel(() -> s.model().deleteFrame(made[0]));
        check(DffModel.load(s.model().save()).atomics.size() == count, name + " apagar");

        s.editModel(() -> made[0] = s.model().addDummy(0, "dummy_novo"));
        s.editModel(() -> made[0] = s.model().reparent(frame, made[0]));
        r = DffModel.load(s.model().save());
        check(r.frames.get(r.frames.get(made[0]).parent).name().equals("dummy_novo"), name + " trocar pai");

        DffModel donor = DffModel.load(original);
        s.editModel(() -> made[0] = s.model().importPart(donor, largestPart(donor), 0));
        r = DffModel.load(s.model().save());
        check(r.atomicAt(made[0]).geometry.triangleCount() == faces, name + " importar peça");

        String obj = ObjIO.export(s.model(), made[0]);
        ObjIO.Mesh mesh = ObjIO.parse(obj);
        final int target = made[0];
        s.editModel(() -> ObjIO.replacePart(s.model(), target, mesh));
        r = DffModel.load(s.model().save());
        check(r.atomicAt(target).geometry.triangleCount() == faces, name + " OBJ exportar e reimportar");
        binMeshConsistent(name + " após OBJ", r);
        write(name.replace(".dff", "_editado.dff"), s.model().save());

        while (s.canUndo()) s.undo();
        check(Arrays.equals(original, s.model().save()), name + " desfazer tudo volta ao original");
        while (s.canRedo()) s.redo();
        check(s.model().atomics.size() == count + 1, name + " refazer tudo");
    }

    /** Toque no centro da tela e seleção em caixa usando a mesma câmera do aplicativo. */
    private static void picking(String name, DffModel m) {
        Scene scene = Scene.build(m, new java.util.HashSet<>());
        OrbitCamera camera = new OrbitCamera();
        camera.frame(scene.bounds());
        int part = largestPart(m);
        Scene.Part p = scene.part(part);
        boolean[] selected = new boolean[p.triangles.length / 3];
        Scene.boxSelect(p, camera, 1600, 900, 0, 0, 1600, 900, selected);
        int n = 0;
        for (boolean b : selected) if (b) n++;
        check(n == selected.length, name + " caixa na tela toda pega todas as faces");
        float[] w = dev.m3de.core.math.Mat4.point(p.world, p.positions[p.triangles[0] * 3],
                p.positions[p.triangles[0] * 3 + 1], p.positions[p.triangles[0] * 3 + 2]);
        float[] screen = camera.project(camera.viewProjection(1600, 900), w, 1600, 900);
        Scene.Hit hit = scene.pick(camera.ray(screen[0], screen[1], 1600, 900), -1);
        check(hit.frame >= 0, name + " toque sobre um vértice acerta a malha");
        boolean[] one = new boolean[selected.length];
        one[0] = true;
        Scene.growConnected(p, one);
        check(one[0], name + " faces ligadas");
    }

    private static int largestPart(DffModel m) {
        int best = -1, size = -1;
        for (dev.m3de.core.dff.Atomic a : m.atomics) {
            if (a.geometry.triangleCount() > size && m.frames.get(a.frame).parent >= 0) {
                size = a.geometry.triangleCount();
                best = a.frame;
            }
        }
        return best < 0 ? m.atomics.get(0).frame : best;
    }

    private static void write(String name, byte[] data) throws IOException {
        if (outDir != null) Files.write(new File(outDir, name).toPath(), data);
    }

    /** A soma dos índices do BinMesh regravado precisa bater com o número de triângulos. */
    private static void binMeshConsistent(String what, DffModel m) {
        Chunk.File file = Chunk.parseFile(m.save());
        Chunk list = file.find(Chunk.CLUMP).require(Chunk.GEOMETRY_LIST);
        boolean ok = true;
        for (Chunk chunk : list.childrenOf(Chunk.GEOMETRY)) {
            In struct = new In(chunk.require(Chunk.STRUCT).data);
            int flags = struct.i32(), tris = struct.i32(), verts = struct.i32();
            Chunk bin = chunk.plugin(Chunk.PLUGIN_BINMESH);
            In in = new In(bin.data);
            int strip = in.i32(), meshes = in.i32(), total = in.i32(), sum = 0;
            for (int i = 0; i < meshes; i++) {
                int n = in.i32();
                in.i32();
                for (int k = 0; k < n; k++) ok &= in.i32() < verts;
                sum += n;
            }
            ok &= sum == total && ((flags & 1) != 0) == (strip == 1);
            if (strip == 0) ok &= total == tris * 3;
        }
        check(ok, what + ": BinMesh coerente");
    }

    /**
     * Confere que os triângulos da lista principal têm a mesma orientação dos que o jogo desenha
     * (BinMesh), para que a regravação não vire faces do avesso.
     */
    private static void windingMatches(String name, byte[] original) {
        Chunk list = Chunk.parseFile(original).find(Chunk.CLUMP).require(Chunk.GEOMETRY_LIST);
        DffModel m = DffModel.load(original);
        int same = 0, flipped = 0, i = 0;
        for (Chunk chunk : list.childrenOf(Chunk.GEOMETRY)) {
            Geometry g = m.geometries().get(i++);
            java.util.Set<String> drawn = new java.util.HashSet<>();
            In in = new In(chunk.plugin(Chunk.PLUGIN_BINMESH).data);
            int strip = in.i32(), meshes = in.i32();
            in.i32();
            for (int n = 0; n < meshes; n++) {
                int count = in.i32();
                in.i32();
                int[] ids = new int[count];
                for (int k = 0; k < count; k++) ids[k] = in.i32();
                for (int k = 0; k + 2 < count; k += strip == 1 ? 1 : 3) {
                    boolean odd = strip == 1 && k % 2 == 1;
                    drawn.add(key(ids[k], ids[k + (odd ? 2 : 1)], ids[k + (odd ? 1 : 2)]));
                }
            }
            for (int t = 0; t < g.triangleCount(); t++) {
                int a = g.triangles[t * 3], b = g.triangles[t * 3 + 1], c = g.triangles[t * 3 + 2];
                if (drawn.contains(key(a, b, c))) same++;
                else if (drawn.contains(key(a, c, b))) flipped++;
            }
        }
        System.out.println("  orientação: " + same + " iguais, " + flipped + " invertidos");
        check(same > 0 && flipped <= same / 50, name + " orientação dos triângulos");
    }

    private static String key(int a, int b, int c) {
        if (b < a && b < c) return b + "," + c + "," + a;
        if (c < a && c < b) return c + "," + a + "," + b;
        return a + "," + b + "," + c;
    }

    private static void lock(String name, byte[] original) {
        Chunk.File file = Chunk.parseFile(original);
        Chunk atomic = file.find(Chunk.CLUMP).child(Chunk.ATOMIC);
        atomic.require(Chunk.EXTENSION).children.add(Chunk.leaf(Chunk.PLUGIN_AUTHOR_LOCK, atomic.version, new byte[4]));
        // os tamanhos das seções são recalculados na escrita
        try {
            DffModel.load(file.toBytes());
            check(false, name + " deveria respeitar a trava do autor");
        } catch (ModelLockedException e) {
            check(true, "");
        }
    }

    private static void textures(String name, byte[] original) {
        TxdFile txd = TxdFile.load(original);
        check(Arrays.equals(original, txd.save()), name + " salvar sem editar é idêntico");
        for (TxdTexture t : txd.textures) {
            byte[] rgba = t.rgba();
            System.out.println(name + ": " + t.name() + " " + t.width() + "x" + t.height() + " " + t.formatName());
            TxdFile copy = TxdFile.load(original);
            copy.put(t.name(), rgba, t.width(), t.height());
            TxdTexture again = TxdFile.load(copy.save()).find(t.name());
            byte[] decoded = again.rgba();
            double error = 0;
            for (int i = 0; i < rgba.length; i++) error += Math.abs((rgba[i] & 0xFF) - (decoded[i] & 0xFF));
            check(error / rgba.length < 6, name + " regravar " + t.name() + " (erro médio " + error / rgba.length + ")");
        }
        int count = txd.textures.size();
        byte[] red = new byte[8 * 8 * 4];
        for (int i = 0; i < red.length; i += 4) {
            red[i] = (byte) 255;
            red[i + 3] = (byte) 128;
        }
        txd.put("nova", red, 8, 8);
        TxdFile again = TxdFile.load(txd.save());
        check(again.textures.size() == count + 1 && (again.find("nova").rgba()[3] & 0xFF) == 128, name + " adicionar");
        again.remove(again.find("nova"));
        check(TxdFile.load(again.save()).textures.size() == count, name + " remover");
    }
}
