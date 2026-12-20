package app.inairos.toolkit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Atomic operations on one owned script. Never overwrite/remove an unrelated file. */
final class OwnedBootScriptFile {
    private OwnedBootScriptFile() {}

    static boolean owned(Path file) throws IOException {
        if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || Files.size(file) > 32768) return false;
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return content.startsWith("#!/system/bin/sh\n" + RootBootScript.MARKER);
    }

    static void replace(Path file, String content, java.util.function.Consumer<Path> permissions)
            throws IOException {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !owned(file)) {
            throw new IOException("Conflicting file");
        }
        Path temporary = Files.createTempFile(file.getParent(), ".inair-toolkit-boot-", ".tmp");
        try {
            Files.write(temporary, content.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.TRUNCATE_EXISTING);
            permissions.accept(temporary);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void remove(Path file) throws IOException {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return;
        if (!owned(file)) throw new IOException("Conflicting file");
        Files.delete(file);
    }
}
