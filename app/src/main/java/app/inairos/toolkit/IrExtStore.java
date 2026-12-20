package app.inairos.toolkit;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;

/** A single user-requested, pinned IRext snapshot. No identifiers or recordings in the requests. */
final class IrExtStore {
    private IrExtStore() {}
    static final String REV = "fb3b471d73e118463cf609e096188f837fa8d684";
    private static final String ROOT = "https://media.githubusercontent.com/media/irext/database/" + REV;
    private static final String DB = ROOT + "/db/irext_db_20260929_sqlite3.db";
    private static final String ZIP = ROOT + "/binaries/irext-binaries_20260929.zip";
    static final int BRANDS = 159744, INDEX = 1515520, SIZE = BRANDS + INDEX + 1931043;
    static final String DISPLAY_SIZE = "3.61 MB";
    private static final String HASH = "7986e1585b02046295903620efa12ac9015b0c30316c215f26e8041f71ffa632";
    private static long generation;

    private static File target(File dir) { return new File(dir, "irext.dat"); }
    static boolean cached(File dir) { return target(dir).length() == SIZE; }

    static synchronized boolean clear(File dir) {
        generation++;
        File f = target(dir);
        return !f.exists() || f.delete();
    }

    private static synchronized long version() { return generation; }

    interface Fetch {
        void copy(String url, int start, int size, OutputStream to, BooleanSupplier live) throws IOException;
    }

    static void fetch(String url, int start, int size, OutputStream to, BooleanSupplier live) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(7000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept-Encoding", "identity");
            String range = start + "-" + (start + size - 1);
            if (start >= 0) c.setRequestProperty("Range", "bytes=" + range);
            if (c.getResponseCode() != (start >= 0 ? 206 : 200)
                    || start >= 0 && !("bytes " + range + "/113475584").equals(c.getHeaderField("Content-Range"))
                    || c.getContentLengthLong() > size) throw new IOException();
            try (InputStream in = c.getInputStream()) {
                byte[] block = new byte[16384];
                int remaining = size;
                while (remaining > 0) {
                    check(live);
                    int n = in.read(block, 0, Math.min(remaining, block.length));
                    if (n == -1) break;
                    to.write(block, 0, n);
                    remaining -= n;
                }
                if (in.read() != -1 || remaining != 0 && start != -2) throw new IOException();
            }
        } finally { c.disconnect(); }
    }

    // Only check for upstream changes. Never run a decoder against unreviewed data.
    static boolean current(BooleanSupplier live) throws IOException {
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        fetch("https://api.github.com/repos/irext/database/git/ref/heads/master", -2, 4096, response, live);
        String text = response.toString(StandardCharsets.UTF_8.name());
        if (!text.contains("refs/heads/master") || !text.contains("\"sha\"")) throw new IOException();
        return text.contains(REV);
    }

    static void check(BooleanSupplier live) throws IOException {
        if (!live.getAsBoolean()) throw new InterruptedIOException();
    }

    static void verify(byte[] data) throws IOException {
        if (data.length != SIZE) throw new IOException();
        try {
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(data);
            for (int i = 0; i < sha.length; i++)
                if ((sha[i] & 255) != Integer.parseInt(HASH.substring(2*i, 2*i+2), 16)) throw new IOException();
        } catch (NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    static byte[] load(File dir, boolean download, Fetch fetch, BooleanSupplier owner) throws IOException {
        long ticket = version(), started = System.nanoTime();
        BooleanSupplier live = () -> owner.getAsBoolean() && version() == ticket
                && System.nanoTime() - started < 90000000000L;
        check(live);
        File f = target(dir);
        if (!download) {
            byte[] data = new byte[SIZE];
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
                in.readFully(data);
                if (in.read() != -1) throw new IOException();
            }
            verify(data);
            check(live);
            return data;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(SIZE);
        fetch.copy(DB, 12288, BRANDS, bytes, live);
        check(live);
        fetch.copy(DB, 109785088, INDEX, bytes, live);
        check(live);
        fetch.copy(ZIP, -1, SIZE-BRANDS-INDEX, bytes, live);
        byte[] data = bytes.toByteArray();
        verify(data);
        check(live);
        File tmp = File.createTempFile("irext-", ".tmp", dir);
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
            }
            synchronized (IrExtStore.class) {
                check(live);
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                generation++;
            }
        } finally { if (tmp.exists()) tmp.delete(); }
        return data;
    }
}
