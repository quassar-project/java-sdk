package io.quassar.legio.adapters.filesystem;

import io.quassar.legio.model.PomFile;
import io.quassar.legio.ports.PomLegioFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;

public final class FilePomLegioFiles implements PomLegioFiles {
    private final Path directory;

    public FilePomLegioFiles(Path directory) { this.directory = directory; }

    private Path path(PomFile file) { return directory.resolve(file.fileName()); }
    @Override public boolean exists(PomFile file) { return Files.isRegularFile(path(file)); }
    @Override public Instant modified(PomFile file) throws IOException { return Files.getLastModifiedTime(path(file)).toInstant(); }
    @Override public String read(PomFile file) throws IOException { return Files.readString(path(file), StandardCharsets.UTF_8); }

    @Override
    public void write(PomFile file, String content, Instant modified) throws IOException {
        Path target = path(file);
        Path temporary = Files.createTempFile(directory, file.fileName(), ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.setLastModifiedTime(target, java.nio.file.attribute.FileTime.from(modified));
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
