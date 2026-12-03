package io.quassar.legio.domain;

import io.quassar.legio.model.PomFile;
import io.quassar.legio.model.PomLegioSyncResult;
import io.quassar.legio.model.PomLegioTranslationException;
import io.quassar.legio.ports.PomLegioFiles;
import io.quassar.legio.ports.PomLegioTranslator;

import java.io.IOException;
import java.time.Instant;

public final class PomLegioSynchronizer {
    private final PomLegioFiles files;
    private final PomLegioTranslator translator;

    public PomLegioSynchronizer(PomLegioFiles files, PomLegioTranslator translator) {
        this.files = files;
        this.translator = translator;
    }

    public PomLegioSyncResult synchronize() throws IOException, PomLegioTranslationException {
        SyncPlan plan = syncPlan();
        if (plan == null) return PomLegioSyncResult.UP_TO_DATE;

        String sourceContent = files.read(plan.source());
        String targetContent = files.exists(plan.target()) ? files.read(plan.target()) : null;
        String translatedContent = translator.translate(plan.source(), sourceContent, targetContent);
        files.write(plan.target(), translatedContent, plan.modified());
        return resultFor(plan.source());
    }

    private SyncPlan syncPlan() throws IOException {
        PomFile source = newestFile();
        if (source == null) return null;

        PomFile target = source.other();
        Instant sourceTimestamp = files.modified(source);
        return new SyncPlan(source, target, sourceTimestamp);
    }

    private PomFile newestFile() throws IOException {
        boolean hasPom = files.exists(PomFile.POM_XML);
        boolean hasLegio = files.exists(PomFile.POM_LEGIO);
        if (!hasPom && !hasLegio) throw new IOException("Neither pom.xml nor pom.legio exists");
        if (!hasLegio) return PomFile.POM_XML;
        if (!hasPom) return PomFile.POM_LEGIO;

        Instant pomTimestamp = files.modified(PomFile.POM_XML);
        Instant legioTimestamp = files.modified(PomFile.POM_LEGIO);
        int comparison = pomTimestamp.compareTo(legioTimestamp);
        if (comparison == 0) return null;
        return comparison > 0 ? PomFile.POM_XML : PomFile.POM_LEGIO;
    }

    private PomLegioSyncResult resultFor(PomFile source) {
        return source == PomFile.POM_XML
            ? PomLegioSyncResult.XML_TO_LEGIO
            : PomLegioSyncResult.LEGIO_TO_XML;
    }

    private record SyncPlan(PomFile source, PomFile target, Instant modified) { }
}
