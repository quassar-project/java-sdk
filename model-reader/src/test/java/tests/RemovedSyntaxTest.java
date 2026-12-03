package tests;

import io.quassar.metamodel.domain.MetamodelReader;
import io.quassar.reader.domain.ModelReader;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RemovedSyntaxTest {
    @Test void rejectsUnsupportedDeclarationModifiers() {
        for (String name : List.of("feature", "final", "decorable", "reactive", "private", "required")) {
            assertThrows(IllegalArgumentException.class, () -> metamodel("Concept Item as " + name));
            assertThrows(IllegalArgumentException.class, () -> metamodel("Concept Item\n    def string value as " + name));
        }
    }

    @Test void rejectsCallableVariablesAndMethodReferences() {
        assertThrows(IllegalArgumentException.class, () -> metamodel("Concept Item\n    def function handler"));
        assertThrows(IllegalArgumentException.class, () -> metamodel("Concept Item\n    def object value = @run"));
        assertThrows(IllegalArgumentException.class, () -> new ModelReader().read(input("dsl sample\nItem(value=@run) item\n")));
    }

    @Test void keepsDocumentationAndQuotedText() {
        assertDoesNotThrow(() -> metamodel("!! May act as recurring\nConcept Item\n    def string value = \"mail@example.com\""));
    }

    private static void metamodel(String text) throws Exception {
        new MetamodelReader().read(input("dsl metta\n" + text + "\n"));
    }

    private static ByteArrayInputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
