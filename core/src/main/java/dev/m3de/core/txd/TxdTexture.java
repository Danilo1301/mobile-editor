package dev.m3de.core.txd;

import dev.m3de.core.rw.Chunk;
import dev.m3de.core.rw.In;
import dev.m3de.core.rw.Out;
import dev.m3de.core.rw.RwException;

import java.util.ArrayList;
import java.util.List;

/** Uma textura de um TXD de PC (plataformas D3D8 e D3D9). */
public final class TxdTexture {
    private static final int D3D8 = 8, D3D9 = 9;
    private static final int DXT1 = 0x31545844, DXT3 = 0x33545844, DXT5 = 0x35545844;

    final Chunk chunk;

    private int platform, filter, addressing, raster, format, width, height, depth, levels, rasterType, flags;
    private String name = "", mask = "";
    private byte[] palette = new byte[0];
    private final List<byte[]> mips = new ArrayList<>();
    private String unsupported;

    TxdTexture(Chunk chunk) {
        this.chunk = chunk;
        decode();
    }

    public String name() { return name; }
    public int width() { return width; }
    public int height() { return height; }
    public int mipCount() { return mips.size(); }
    /** Motivo pelo qual não dá para mostrar esta textura, ou null. */
    public String unsupportedReason() { return unsupported; }

    public String formatName() {
        if (unsupported != null) return "não suportado";
        int dxt = dxtKind();
        if (dxt != 0) return "DXT" + dxt;
        if ((raster & 0x6000) != 0) return (raster & 0x2000) != 0 ? "PAL8" : "PAL4";
        return depth + " bits";
    }

    private void decode() {
        In in = new In(chunk.require(Chunk.STRUCT).data);
        platform = in.i32();
        if (platform != D3D8 && platform != D3D9) {
            unsupported = "Textura de outra plataforma (console ou celular).";
            return;
        }
        filter = in.u8();
        addressing = in.u8();
        in.skip(2);
        name = in.text(32);
        mask = in.text(32);
        raster = in.i32();
        format = in.i32();
        width = in.u16();
        height = in.u16();
        depth = in.u8();
        levels = in.u8();
        rasterType = in.u8();
        flags = in.u8();
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096) {
            unsupported = "Tamanho de textura inválido.";
            return;
        }
        if ((raster & 0x2000) != 0) palette = in.bytes(1024);
        else if ((raster & 0x4000) != 0) palette = in.bytes(depth == 4 ? 64 : 128);
        for (int i = 0; i < levels && in.remaining() >= 4; i++) mips.add(in.bytes(in.count(in.i32(), 1)));
        if (mips.isEmpty()) unsupported = "Textura sem dados.";
    }

    /** 0 quando não é comprimida. */
    private int dxtKind() {
        if (platform == D3D9 && (flags & 8) != 0) {
            return format == DXT1 ? 1 : format == DXT3 ? 3 : format == DXT5 ? 5 : 0;
        }
        return platform == D3D8 && (flags == 1 || flags == 3 || flags == 5) ? flags : 0;
    }

    /** Pixels RGBA do nível principal. */
    public byte[] rgba() {
        if (unsupported != null) throw new RwException(unsupported);
        byte[] src = mips.get(0);
        int dxt = dxtKind();
        if (dxt != 0) return Dxt.decode(src, width, height, dxt);

        byte[] out = new byte[width * height * 4];
        int pixels = width * height;
        int kind = raster & 0x0F00;
        if ((raster & 0x6000) != 0) {
            for (int i = 0; i < pixels; i++) {
                int index;
                if (depth == 4) index = src[i / 2] >>> (i % 2 == 0 ? 4 : 0) & 0xF;
                else index = src[i] & 0xFF;
                if (index * 4 + 4 > palette.length) continue;
                System.arraycopy(palette, index * 4, out, i * 4, 4);
                if (kind == 0x0600) out[i * 4 + 3] = (byte) 255;
            }
            return out;
        }
        for (int i = 0; i < pixels; i++) {
            int r, g, b, a = 255;
            if (depth == 32 || depth == 24) {
                int s = i * (src.length / pixels);
                b = src[s] & 0xFF;
                g = src[s + 1] & 0xFF;
                r = src[s + 2] & 0xFF;
                if (kind == 0x0500) a = src[s + 3] & 0xFF;
            } else if (depth == 16 && format == 51) { // A8L8
                r = g = b = src[i * 2] & 0xFF;
                a = src[i * 2 + 1] & 0xFF;
            } else if (depth == 16) {
                int c = (src[i * 2] & 0xFF) | (src[i * 2 + 1] & 0xFF) << 8;
                if (kind == 0x0200) {
                    int[] v = Dxt.rgb565(c);
                    r = v[0];
                    g = v[1];
                    b = v[2];
                } else if (kind == 0x0300) {
                    a = (c >>> 12) * 17;
                    r = (c >>> 8 & 15) * 17;
                    g = (c >>> 4 & 15) * 17;
                    b = (c & 15) * 17;
                } else {
                    if (kind == 0x0100) a = (c & 0x8000) != 0 ? 255 : 0;
                    r = (c >>> 10 & 31) * 255 / 31;
                    g = (c >>> 5 & 31) * 255 / 31;
                    b = (c & 31) * 255 / 31;
                }
            } else if (depth == 8) {
                r = g = b = src[i] & 0xFF;
            } else {
                throw new RwException("Formato de textura não suportado: " + depth + " bits.");
            }
            out[i * 4] = (byte) r;
            out[i * 4 + 1] = (byte) g;
            out[i * 4 + 2] = (byte) b;
            out[i * 4 + 3] = (byte) a;
        }
        return out;
    }

    private static boolean powerOfTwo(int v) {
        return v > 0 && (v & (v - 1)) == 0;
    }

    /** Troca a imagem, gravando como D3D9 DXT1 (opaca) ou DXT5 (com alfa) com mipmaps. */
    public void setImage(String newName, byte[] rgba, int w, int h) {
        if (!powerOfTwo(w) || !powerOfTwo(h) || w > 2048 || h > 2048) {
            throw new RwException("A imagem precisa ter lados em potência de 2 (até 2048). Ela tem " + w + "x" + h + ".");
        }
        if (newName.isEmpty() || newName.length() > 31) throw new RwException("Nome de textura: 1 a 31 caracteres.");
        boolean alpha = false;
        for (int i = 3; i < w * h * 4 && !alpha; i += 4) alpha = (rgba[i] & 0xFF) < 250;

        platform = D3D9;
        if (filter == 0) filter = 6;
        if (addressing == 0) addressing = 0x11;
        name = newName;
        format = alpha ? DXT5 : DXT1;
        width = w;
        height = h;
        depth = 16;
        rasterType = 4;
        flags = 8 | (alpha ? 1 : 0);
        palette = new byte[0];
        unsupported = null;
        mips.clear();
        byte[] level = rgba;
        int lw = w, lh = h;
        while (true) {
            mips.add(Dxt.encode(level, lw, lh, alpha));
            if (lw <= 4 || lh <= 4) break;
            level = halve(level, lw, lh);
            lw /= 2;
            lh /= 2;
        }
        levels = mips.size();
        raster = (alpha ? 0x0300 : 0x0200) | (levels > 1 ? 0x8000 : 0);
        encode();
    }

    private static byte[] halve(byte[] src, int w, int h) {
        byte[] out = new byte[w / 2 * (h / 2) * 4];
        for (int y = 0; y < h / 2; y++)
            for (int x = 0; x < w / 2; x++)
                for (int k = 0; k < 4; k++) {
                    int s = (y * 2 * w + x * 2) * 4 + k;
                    int sum = (src[s] & 0xFF) + (src[s + 4] & 0xFF)
                            + (src[s + w * 4] & 0xFF) + (src[s + w * 4 + 4] & 0xFF);
                    out[(y * (w / 2) + x) * 4 + k] = (byte) ((sum + 2) / 4);
                }
        return out;
    }

    private void encode() {
        Out out = new Out();
        out.i32(platform).u8(filter).u8(addressing).u16(0);
        out.text(name, 32).text(mask, 32);
        out.i32(raster).i32(format).u16(width).u16(height);
        out.u8(depth).u8(levels).u8(rasterType).u8(flags);
        out.bytes(palette);
        for (byte[] mip : mips) out.i32(mip.length).bytes(mip);
        chunk.require(Chunk.STRUCT).data = out.toByteArray();
    }
}
