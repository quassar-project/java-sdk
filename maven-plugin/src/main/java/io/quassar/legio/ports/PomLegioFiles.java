package io.quassar.legio.ports;

import io.quassar.legio.model.PomFile;

import java.io.IOException;
import java.time.Instant;

public interface PomLegioFiles {
    boolean exists(PomFile file);
    Instant modified(PomFile file) throws IOException;
    String read(PomFile file) throws IOException;
    void write(PomFile file, String content, Instant modified) throws IOException;
}
