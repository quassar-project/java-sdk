package io.quassar.legio.ports;

import io.quassar.legio.model.LegioDocument;

public interface LegioSyntaxParser {
    LegioDocument parse(String source);
}
