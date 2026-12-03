package io.quassar.legio;

import io.quassar.legio.adapters.filesystem.FilePomLegioFiles;
import io.quassar.legio.adapters.antlr.AntlrLegioParser;
import io.quassar.legio.adapters.maven.MavenPomLegioCodec;
import io.quassar.legio.domain.PomLegioSynchronizer;
import io.quassar.legio.model.PomLegioSyncResult;
import io.quassar.legio.model.PomLegioTranslationException;

import java.io.IOException;
import java.nio.file.Path;

/** Application facade for synchronizing a project's Maven and Legio descriptors. */
public final class PomLegio {
    public PomLegioSyncResult synchronize(Path projectDirectory) throws IOException, PomLegioTranslationException {
        var files = new FilePomLegioFiles(projectDirectory);
        var translator = new MavenPomLegioCodec(new AntlrLegioParser());
        return new PomLegioSynchronizer(files, translator).synchronize();
    }
}
