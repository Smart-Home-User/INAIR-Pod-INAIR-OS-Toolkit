package app.inairos.toolkit;

import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Generated frames and an in-memory transport. Never enumerate or touch USB hardware. */
final class DepstechChecks {
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static byte[] packet(byte[] image, int offset, int id) {
        byte[] p = new byte[512];
        p[0] = (byte) 0xaa; p[1] = (byte) 0xbb; p[2] = 7; p[3] = (byte) 251; p[4] = 1; p[5] = (byte) id;
        System.arraycopy(image, offset, p, 12, Math.min(500, image.length - offset));
        return p;
    }

    private static final class Fake implements SupercameraPackets.Sink {
        final byte[] jpeg;
        int count;
        Fake(byte[] jpeg) { this.jpeg = jpeg; }

        public void frame(byte[] data, int size) {
            check(Arrays.equals(jpeg, Arrays.copyOf(data, size)), "Generated frame mismatch");
            count++;
        }
    }

    private static byte[] video(byte[] image, int id) {
        byte[] out = new byte[image.length + 12];
        byte[] header = {-86, -69, 10, -5, 1, (byte) id, (byte) (id & 1), 0, 7, 8, 9, 10};
        System.arraycopy(header, 0, out, 0, header.length);
        System.arraycopy(image, 0, out, header.length, image.length);
        return out;
    }

    private static void videoChecks(byte[] jpeg) {
        DepstechFrames parser = new DepstechFrames();
        Fake sink = new Fake(jpeg);
        byte[] first = video(jpeg, 255), next = video(jpeg, 0);
        byte[] pair = Arrays.copyOf(first, first.length + next.length);
        System.arraycopy(next, 0, pair, first.length, next.length);
        parser.accept(pair, pair.length, sink);
        parser.accept(next, next.length, sink);
        check(sink.count == 2, "Coalesced pictures, rollover and duplicate");
        for (int split = 1; split < first.length; split++) {
            first[5] = (byte) split;
            parser.accept(first, split, sink);
            byte[] tail = Arrays.copyOfRange(first, split, first.length);
            parser.accept(tail, tail.length, sink);
            check(sink.count == split + 2, "Split picture at " + split);
        }
        parser = new DepstechFrames();
        sink = new Fake(jpeg);
        parser.accept(first, first.length - 2, sink);
        parser.accept(video(new byte[]{-1,-39}, first[5]), 14, sink);
        parser.accept(jpeg, jpeg.length, sink);
        parser.accept(first, first.length + 1, sink);
        for (int index : new int[]{0,1,2,3,4,6,7,12,13}) {
            byte[] bad = first.clone();
            bad[index] = 42;
            parser.accept(bad, bad.length, sink);
        }
        check(sink.count == 0, "Splice, bad envelope, repeated counter or unframed JPEG");
        parser.accept(next, next.length - 1, sink);
        parser.accept(first, first.length, sink);
        check(sink.count == 1, "Stale tail or recovery at a fresh header");
        // A synthetic APP1 with an embedded SOI/EOI must not end the outer JPEG.
        byte[] nested = new byte[jpeg.length + 8];
        byte[] app = {-1,-40,-1,-31,0,6,-1,-40,-1,-39};
        System.arraycopy(app,0,nested,0,app.length);
        System.arraycopy(jpeg,2,nested,10,jpeg.length - 2);
        Fake nestedSink = new Fake(nested);
        parser.accept(video(nested, 7), nested.length + 12, nestedSink);
        check(nestedSink.count == 1, "Embedded EOI");
        byte[] entropy = {-1,-40,-1,-38,0,2,-86,-69,12,55,-1,0,-1,-39};
        byte[] splitPrefix = video(entropy, 19);
        Fake probe = new Fake(entropy);
        parser.accept(splitPrefix, 18, probe);
        parser.accept(new byte[]{-86}, 1, probe);
        parser.accept(Arrays.copyOfRange(splitPrefix, 19, splitPrefix.length), splitPrefix.length-19, probe);
        check(probe.count == 1, "AA and BB in split entropy");
        byte[] huge = new byte[2 * 1024 * 1024 + 8];
        byte[] scan = {-1,-40,-1,-38,0,2};
        System.arraycopy(scan,0,huge,0,6);
        huge[huge.length - 2] = -1;
        huge[huge.length - 1] = -39;
        parser.accept(video(huge, 8), huge.length + 12, sink);
        parser.accept(next, next.length, sink);
        check(sink.count == 2 && parser.complete == 4, "Bound and recover");
    }

    private static byte[] blocks(byte[] image, int id, boolean fixed) {
        byte[] data = new byte[image.length + 12 * ((image.length + 499) / 500)];
        for (int src = 0, dst = 0; src < image.length; src += 500, dst += 512) {
            int n = Math.min(500, image.length - src);
            int length = fixed ? 507 : n + 7;
            byte[] header = {-86,-69,10,(byte)length,(byte)(length >> 8),(byte)id,1,0,4,5,6,(byte)(src / 500)};
            System.arraycopy(header, 0, data, dst, 12);
            System.arraycopy(image, src, data, dst + 12, n);
        }
        return data;
    }

    private static void blockChecks(byte[] jpeg) {
        DepstechFrames reader = new DepstechFrames();
        Fake sink = new Fake(jpeg);
        byte[] first = blocks(jpeg, 255, false);
        byte[] next = blocks(jpeg, 0, true);
        reader.accept(first, first.length, sink);
        reader.accept(first, first.length, sink);
        reader.accept(next, next.length, sink);
        check(sink.count == 2 && reader.complete == 2 && reader.headers == 3 && reader.starts == 3,
                "Packetized short tail, duplicate and rollover");
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6, 7}) {
            byte[] corrupt = first.clone();
            corrupt[512 + k]++;
            reader.accept(corrupt, corrupt.length, sink);
        }
        for (int n = 512; n < first.length; n++) reader.accept(first, n, sink);
        reader.accept(new byte[]{-1,-39}, 2, sink);
        check(sink.count == 2, "Malformed continuation or stale final marker");
        reader.accept(first, first.length, sink);
        check(sink.count == 3, "Recovery after damaged blocks");

        // Put the outer EOI across a block boundary, with misleading SOI and EOI in a COM.
        byte[] padded = new byte[2001];
        System.arraycopy(jpeg, 0, padded, 0, 2);
        int gap = padded.length - jpeg.length;
        padded[2] = -1; padded[3] = -2;
        padded[4] = (byte)((gap - 2) >> 8); padded[5] = (byte)(gap - 2);
        padded[100] = -1; padded[101] = -40; padded[102] = -1; padded[103] = -39;
        System.arraycopy(jpeg, 2, padded, 2 + gap, jpeg.length - 2);
        byte[] packed = blocks(padded, 42, false);
        for (int at : new int[]{1024, 1029, 1030, 1031, 1539, 2051}) {
            byte[] bad = packed.clone();
            bad[at]++;
            reader.accept(bad, bad.length, sink);
        }
        check(sink.count == 3, "Invalid middle block or tail");
        // This SOI belongs to a length-delimited segment even at a block boundary.
        padded[1000] = -1; padded[1001] = -40;
        padded[1002] = -1; padded[1003] = -39;
        packed = blocks(padded, 42, false);
        byte[] restart = new byte[530];
        byte[] scan = {-1,-40,-1,-38,0,2};
        System.arraycopy(scan, 0, restart, 0, scan.length);
        restart[500] = -1; restart[501] = -40;
        restart[528] = -1; restart[529] = -39;
        byte[] splice = blocks(restart, 43, false);
        reader.accept(splice, splice.length, sink);
        check(sink.count == 3, "Unexpected restart during scan");
        int[] displayed = {0};
        reader.accept(packed, packed.length, (bytes, used) -> {
            check(Arrays.equals(padded, Arrays.copyOf(bytes, used)), "Packet bytes changed");
            Bitmap image = SupercameraPackets.decode(bytes, used);
            check(image != null && image.getWidth() == 32 && image.getHeight() == 24, "Packetized JFIF decode");
            image.recycle();
            displayed[0]++;
        });
        check(displayed[0] == 1, "Split EOI or embedded JPEG");
    }

    static void run() {
        Bitmap sample = Bitmap.createBitmap(32,24,Bitmap.Config.ARGB_8888);
        sample.eraseColor(0xff3366cc);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        check(sample.compress(Bitmap.CompressFormat.JPEG,90,out),"JPEG creation");
        sample.recycle();
        byte[] jpeg = out.toByteArray();
        check(jpeg.length > 500 && jpeg.length < 1000, "Unexpected synthetic frame size");
        Bitmap decoded = SupercameraPackets.decode(jpeg,jpeg.length);
        check(decoded != null && decoded.getWidth() == 32 && decoded.getHeight() == 24, "JPEG dimensions");
        decoded.recycle();
        check(SupercameraPackets.decode(jpeg,jpeg.length-1) == null && SupercameraPackets.decode(jpeg,4) == null
                && !SupercameraPackets.safeSize(4096,4096) && !SupercameraPackets.safeSize(0,1)
                && !SupercameraPackets.safeSize(Integer.MAX_VALUE, 512) && SupercameraPackets.safeSize(2560,1440), "Limits");
        SupercameraPackets parser = new SupercameraPackets();
        Fake sink = new Fake(jpeg);
        byte[] pair = new byte[1024];
        System.arraycopy(packet(jpeg,0,255),0,pair,0,512);
        System.arraycopy(packet(jpeg,500,255),0,pair,512,512);
        parser.accept(pair,1024,sink);
        parser.accept(pair,1024,sink);
        check(sink.count == 1,"Joined packets or duplicate frame");
        parser.accept(packet(jpeg,0,0),512,sink);
        parser.accept(packet(jpeg,500,0),jpeg.length-500+12,sink);
        check(sink.count == 2,"Counter rollover or short tail");
        parser.accept(packet(jpeg,0,1),512,sink);
        parser.accept(packet(jpeg,500,2),512,sink);
        byte[] invalid = packet(jpeg,0,3);
        invalid[2] = 11;
        parser.accept(invalid,512,sink);
        parser.accept(packet(jpeg,500,3),512,sink);
        for (int i=0;i<12;i++) parser.accept(pair,i,sink);
        parser.accept(pair,1025,sink);
        check(sink.count == 2,"Truncation, other command or frame splice");
        parser.accept(packet(jpeg,0,4),512,sink);
        byte[] extra = packet(new byte[500],0,4);
        for (int i=0;i<4200;i++) parser.accept(extra,512,sink);
        parser.accept(packet(jpeg,500,4),512,sink);
        check(sink.count == 2,"Oversized image");
        parser.accept(pair,1024,sink);
        check(sink.count == 3,"Recovery");
        videoChecks(jpeg);
        blockChecks(jpeg);
    }

    private DepstechChecks() {}
}
