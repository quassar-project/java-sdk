package io.quassar.legio.ports;

import io.quassar.legio.model.PomFile;
import io.quassar.legio.model.PomLegioTranslationException;

public interface PomLegioTranslator {
    String translate(PomFile source, String content, String existingTarget) throws PomLegioTranslationException;
}
