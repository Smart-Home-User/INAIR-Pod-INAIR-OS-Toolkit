package app.inairos.toolkit;

import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Lossless PNG for the internally drawn, sRGB, 416-wide deck only. Its repeated dark
 * backgrounds compress better as unfiltered scanlines. Stream a few rows at a time
 * so no second full-size pixel array or persistent frame cache is needed.
 */
final class WidgetSheetPng extends ByteArrayOutputStream {
    private static final int WIDTH = WidgetPages.SIZE;
    private static final int HEIGHT = WidgetPages.SHEET_HEIGHT;
    private static final int ROWS = 32;
    private final CRC32 crc = new CRC32();

    private WidgetSheetPng() { super(800_000); }

    static byte[] encode(Bitmap sheet) {
        if (sheet.getWidth()!=WIDTH || sheet.getHeight()!=HEIGHT
                || sheet.getConfig()!=Bitmap.Config.ARGB_8888 || sheet.getColorSpace()==null
                || !sheet.getColorSpace().isSrgb()) {
            return platform(sheet);
        }
        try {
            return new WidgetSheetPng().writeSheet(sheet);
        } catch (IOException failed) {
            return platform(sheet);
        }
    }

    private static byte[] platform(Bitmap sheet) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(800_000);
        sheet.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private byte[] writeSheet(Bitmap sheet) throws IOException {
        word(0x89504e47);
        word(0x0d0a1a0a);
        int header = begin(0x49484452); // IHDR
        word(WIDTH);
        word(HEIGHT);
        write(8); write(6); // Eight bits per channel, straight RGBA
        write(0); write(0); write(0);
        end(header);
        int color = begin(0x73524742); // sRGB
        write(0);
        end(color);
        int data = begin(0x49444154); // IDAT
        int[] argb = new int[WIDTH * ROWS];
        byte[] lines = new byte[(WIDTH * 4 + 1) * ROWS];
        // Build the row views once. Leave each leading filter byte zero.
        IntBuffer[] pixels = new IntBuffer[ROWS];
        for (int row=0; row<ROWS; row++) {
            int offset = row*(WIDTH*4+1) + 1;
            pixels[row] = ByteBuffer.wrap(lines, offset, WIDTH*4).asIntBuffer();
        }
        Deflater deflater = new Deflater(5);
        try {
            DeflaterOutputStream stream = new DeflaterOutputStream(this, deflater, 16384);
            for (int y=0; y<HEIGHT; y+=ROWS) {
                int rows = Math.min(ROWS, HEIGHT-y);
                sheet.getPixels(argb, 0, WIDTH, 0, y, WIDTH, rows);
                for (int i=0; i<rows*WIDTH; i++) argb[i] = Integer.rotateLeft(argb[i], 8);
                for (int row=0; row<rows; row++) {
                    pixels[row].rewind();
                    pixels[row].put(argb, row*WIDTH, WIDTH);
                }
                stream.write(lines, 0, rows*(WIDTH*4+1));
            }
            stream.finish();
        } finally {
            deflater.end();
        }
        end(data);
        end(begin(0x49454e44)); // IEND
        return toByteArray();
    }

    private int begin(int tag) {
        int pos = count;
        word(0);
        word(tag);
        return pos;
    }

    private void end(int pos) {
        int length = count-pos-8;
        ByteBuffer.wrap(buf).putInt(pos, length);
        crc.reset();
        crc.update(buf, pos+4, length+4);
        word((int)crc.getValue());
    }

    private void word(int value) {
        write(value >>> 24); write(value >>> 16); write(value >>> 8); write(value);
    }
}
