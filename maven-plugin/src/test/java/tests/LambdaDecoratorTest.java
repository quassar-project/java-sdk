package tests;

import io.quassar.metamodel.domain.MetamodelReader;
import io.quassar.reader.Models;
import io.quassar.reader.model.LambdaExpression;
import io.quassar.reader.model.Value;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tests.fixtures.GeneratedDecorators;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LambdaDecoratorTest {
	@TempDir Path directory;

	@Test void generatedJavaExposesLambdaTreesFromTextAndMetamodelDefaults() throws Exception {
		String schema = """
			dsl metta
			Concept Operations
			    def lambda square = (x) -> x * x
			Concept Calculation
			    def lambda function = (x, y = 2) -> x * y
			    def lambda[] alternatives = () -> 1; () -> pi
			    def lambda missing
			""";
		var metamodel = new MetamodelReader().read(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8)));
		var model = Models.create("Calculation inherited\nCalculation explicit\n    function = (n) -> Operations.square(n!)\n", schema);
		try (var generated = GeneratedDecorators.compile(model, metamodel, directory)) {
			Object inherited = generated.wrap("Calculation", generated.model().get("inherited"));
			var function = inherited.getClass().getMethod("function");
			assertEquals(Value.Lambda.class, function.getReturnType());
			var lambda = (Value.Lambda) function.invoke(inherited);
			assertEquals(2, lambda.parameters().size());
			assertInstanceOf(LambdaExpression.Binary.class, lambda.expression());
			assertNull(inherited.getClass().getMethod("missing").invoke(inherited));
			var alternatives = (List<?>) inherited.getClass().getMethod("alternatives").invoke(inherited);
			assertEquals(2, alternatives.size());
			assertInstanceOf(Value.Lambda.class, alternatives.get(0));
			Object explicit = generated.wrap("Calculation", generated.model().get("explicit"));
			var call = assertInstanceOf(LambdaExpression.Call.class, ((Value.Lambda) function.invoke(explicit)).expression());
			assertEquals("Operations.square", call.function());
			assertInstanceOf(LambdaExpression.Unary.class, call.arguments().get(0));
		}
	}
}
