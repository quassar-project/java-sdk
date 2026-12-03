package io.quassar.legio.adapters.maven;

import io.quassar.legio.model.PomFile;
import io.quassar.legio.model.PomLegioTranslationException;
import io.quassar.legio.ports.LegioSyntaxParser;
import io.quassar.legio.ports.PomLegioTranslator;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;

import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;

/** Reads and writes POM formats while delegating model conversion by direction. */
public final class MavenPomLegioCodec implements PomLegioTranslator {
    private final MavenModelToLegioTranslator mavenModelToLegio;
    private final LegioDocumentToMavenModelTranslator legioToMavenModel;

    public MavenPomLegioCodec(LegioSyntaxParser parser) {
        this(new MavenModelToLegioTranslator(), new LegioDocumentToMavenModelTranslator(parser));
    }

    MavenPomLegioCodec(MavenModelToLegioTranslator mavenModelToLegio,
                       LegioDocumentToMavenModelTranslator legioToMavenModel) {
        this.mavenModelToLegio = mavenModelToLegio;
        this.legioToMavenModel = legioToMavenModel;
    }

    @Override
    public String translate(PomFile source, String content, String existingTarget)
        throws PomLegioTranslationException {
        try {
            return switch (source) {
                case POM_XML -> mavenModelToLegio.translate(readPom(content));
                case POM_LEGIO -> writePom(legioToMavenModel.translate(content, readExistingPom(existingTarget)));
            };
        } catch (Exception exception) {
            throw new PomLegioTranslationException(
                "Could not translate " + source.fileName() + ": " + exception.getMessage(), exception);
        }
    }

    private Model readExistingPom(String content) throws Exception {
        return content == null ? null : readPom(content);
    }

    private Model readPom(String content) throws Exception {
        try (Reader reader = new StringReader(content)) {
            return new MavenXpp3Reader().read(reader);
        }
    }

    private String writePom(Model model) throws Exception {
        StringWriter writer = new StringWriter();
        new MavenXpp3Writer().write(writer, model);
        return writer.toString();
    }
}
