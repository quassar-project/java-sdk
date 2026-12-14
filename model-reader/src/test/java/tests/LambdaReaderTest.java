package tests;

import io.quassar.reader.Models;
import io.quassar.metamodel.domain.MetamodelReader;
import io.quassar.reader.model.Value;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static io.quassar.reader.model.LambdaExpression.*;
import static org.junit.jupiter.api.Assertions.*;

class LambdaReaderTest {
	@TempDir Path directory;

	@Test void matchesTaraBooleanAndCompositionOperators() throws Exception {
		var value = assertInstanceOf(Binary.class, read("(n) -> n! != 0 && !false || n : 2 := 4").expression());
		assertEquals(BinaryOperator.OR, value.operator());
		assertEquals(value, read("(n) -> n! != 0 && !false || n / 2 == 4").expression());
		for (var comparison : List.of(BinaryOperator.GREATER_THAN, BinaryOperator.LESS_THAN,
				BinaryOperator.GREATER_OR_EQUAL, BinaryOperator.LESS_OR_EQUAL))
			assertEquals(new Binary(comparison, new NumberLiteral("2"), new NumberLiteral("3")),
					read("() -> 2 " + comparison.symbol() + " 3").expression());
		var model = Models.create("Calculation example\n    formula = first :: second\n",
				"Concept Calculation\n    def lambda formula\n");
		assertEquals(new Binary(BinaryOperator.COMPOSE, new Reference("first"), new Reference("second")),
				model.get("example").property("formula").asLambda().expression());
	}

	@Test void retainsInstanceCallsAndComponentCapturesInTheSymbolicTree() throws Exception {
		var call = assertInstanceOf(Call.class, read("(x) -> activation.forward(projection.forward(x))").expression());
		assertEquals("activation.forward", call.function());
		assertEquals(new Call("projection.forward", List.of(new Parameter("x", 0))), call.arguments().get(0));
		var product = assertInstanceOf(Binary.class, read("(x) -> x @ self.wx").expression());
		assertEquals(BinaryOperator.MATRIX_PRODUCT, product.operator());
		assertEquals(new Self("wx"), product.right());
	}

	@Test void readsLambdaListsAndKeepsStatementAndConstructorSeparatorsWorking() throws Exception {
		String source = """
			Calculation(functions=(x,y=1)->max(x,y); ()->pi, label="after") example
			Calculation second > functions = (x)->self.square(x); (y)->Operations.square(y); label = "still here"
			""";
		var model = Models.create(source);
		var values = model.get("example").property("functions").asSequence();
		assertEquals(2, values.size());
		assertInstanceOf(Call.class, values.get(0).asLambda().expression());
		assertEquals(new Constant("pi"), values.get(1).asLambda().expression());
		assertEquals("after", model.get("example").property("label").asString());
		assertEquals(2, model.get("second").property("functions").asSequence().size());
		assertEquals("still here", model.get("second").property("label").asString());
		var defaults = Models.create("Calculation sample\n", "Concept Calculation\n    def lambda[] functions = (x)->x; (x,y=1)->x+y; def string label = \"after\"\n");
		assertEquals(2, defaults.get("sample").property("functions").asSequence().size());
		assertEquals("after", defaults.get("sample").property("label").asString());
	}

	@Test void rejectsInlineLambdaContractsAndReadsUnrestrictedDeclarations() throws Exception {
		String schema = """
			Concept Calculation
			    def lambda bounded = (x, y) -> x + y
			    def lambda[] functions = (x)->x; ()->pi
			""";
		var model = Models.create("Calculation sample\n", schema);
		assertEquals(2, model.get("sample").property("bounded").asLambda().parameters().size());
		assertEquals(2, model.get("sample").property("functions").asSequence().size());
		for (String removed : List.of("2..4", "x y", "0", "4..2", "x,y", "(double) -> double"))
			assertThrows(IllegalArgumentException.class, () -> new MetamodelReader().read(new java.io.ByteArrayInputStream(
					("Concept Calculation\n    def lambda:{" + removed + "} function\n").getBytes(java.nio.charset.StandardCharsets.UTF_8))));
	}

	@Test void readsCallsToOtherLambdasThroughTheExistingTextReader() throws Exception {
		var lambda = read("(x, y = 2) -> self.operations.square(Operations.square(y), self.square(x))");
		var call = assertInstanceOf(Call.class, lambda.expression());
		assertEquals("self.operations.square", call.function());
		assertEquals(new Call("Operations.square", List.of(new Parameter("y", 1))), call.arguments().get(0));
		assertEquals(new Call("self.square", List.of(new Parameter("x", 0))), call.arguments().get(1));
		assertEquals(new Call("self.square", List.of()), read("() -> self.square()").expression());
	}

	@Test void readsParametersDefaultsAndCapturesFromTaraText() throws Exception {
		var lambda = read("(amount, rate, offset = 0, factor = 1) -> (amount * rate + offset) * factor + self.extra");
		assertEquals(List.of("amount", "rate", "offset", "factor"), lambda.parameters().stream().map(Value.LambdaParameter::name).toList());
		assertFalse(lambda.parameters().get(0).hasDefault());
		assertEquals(BigDecimal.ZERO, lambda.parameters().get(2).defaultValue().asNumber());
		assertEquals(new Binary(BinaryOperator.ADD,
				new Binary(BinaryOperator.MULTIPLY,
						new Binary(BinaryOperator.ADD,
								new Binary(BinaryOperator.MULTIPLY, new Parameter("amount", 0), new Parameter("rate", 1)),
								new Parameter("offset", 2)), new Parameter("factor", 3)), new Self("extra")), lambda.expression());
		assertEquals("(amount * rate + offset) * factor + self.extra", lambda.body());
	}

	@Test void preservesPrecedenceRightAssociativePowersAndPostfixFactorial() throws Exception {
		assertEquals(new Unary(UnaryOperator.NEGATIVE,
				new Binary(BinaryOperator.POWER,
						new Unary(UnaryOperator.FACTORIAL, new Parameter("n", 0)),
						new Binary(BinaryOperator.POWER, new NumberLiteral("2"), new NumberLiteral("3")))),
				read("(n) -> -n!^2^3").expression());
		assertEquals(new Binary(BinaryOperator.POWER, new NumberLiteral("2"),
				new Unary(UnaryOperator.NEGATIVE, new NumberLiteral("3"))), read("() -> 2^-3").expression());
	}

	@Test void retainsCallsConstantsExactNumbersAndDistinctProductsWithoutEvaluation() throws Exception {
		var expression = read("(x, y) -> binomial(x, 2) + sin(pi) * y × x @ self.weights").expression();
		var root = assertInstanceOf(Binary.class, expression);
		assertEquals(new Call("binomial", List.of(new Parameter("x", 0), new NumberLiteral("2"))), root.left());
		var matrix = assertInstanceOf(Binary.class, root.right());
		assertEquals(BinaryOperator.MATRIX_PRODUCT, matrix.operator());
		var cross = assertInstanceOf(Binary.class, matrix.left());
		assertEquals(BinaryOperator.CROSS_PRODUCT, cross.operator());
		assertEquals(BinaryOperator.MULTIPLY, assertInstanceOf(Binary.class, cross.left()).operator());
		assertEquals(new NumberLiteral("9007199254740993"), read("() -> 9007199254740993").expression());
		assertEquals(new NumberLiteral("1.234567890123456789e-10"), read("() -> 1.234567890123456789e-10").expression());
		assertInstanceOf(Binary.class, read("() -> 1 / 0").expression());
		assertInstanceOf(Unary.class, read("() -> (2 + 2)!").expression());
		assertEquals(new BooleanLiteral(true), read("() -> true").expression());
		assertEquals(BigDecimal.valueOf(Math.PI), read("(x = pi) -> x").parameters().get(0).defaultValue().asNumber());
		assertEquals(new Value.Bool(false), read("(x = false) -> x").parameters().get(0).defaultValue());
	}

	@Test void keepsLambdaCommasAndParenthesesSeparateFromModelAndFacetArguments() throws Exception {
		var model = Models.create("""
			Calculation(function=(x, y = 2)->max(x, y), label="kept") inline is Adjustable(other=()->self.rate @ self.weights)
			Calculation second > function = () -> (2 + 2)!; label = "after"
			""");
		assertInstanceOf(Call.class, model.get("inline").property("function").asLambda().expression());
		assertInstanceOf(Binary.class, model.get("inline").property("other").asLambda().expression());
		assertEquals("kept", model.get("inline").property("label").asString());
		assertEquals("after", model.get("second").property("label").asString());
		assertInstanceOf(Unary.class, model.get("second").property("function").asLambda().expression());
	}

	@Test void resolvesMetamodelLambdaDefaultsThroughTheExistingReader() throws Exception {
		String schema = """
			dsl metta
			Concept Calculation
			    def double offset = 2
			    def lambda function = (n = 3) -> n! + self.offset
			    def lambda product = () -> self.weights @ self.weights
			    facet Adjustable
			        def lambda other = (x) -> sqrt(x)
			    sub Specialized
			""";
		var model = Models.create("""
			Calculation inherited is Adjustable
			Calculation.Specialized explicit
			    function = (n) -> binomial(n, 2)
			""", schema);
		var inherited = model.get("inherited").property("function").asLambda();
		assertEquals(new BigDecimal("3"), inherited.parameters().get(0).defaultValue().asNumber());
		assertInstanceOf(Binary.class, inherited.expression());
		assertInstanceOf(Call.class, model.get("inherited").property("other").asLambda().expression());
		assertInstanceOf(Call.class, model.get("explicit").property("function").asLambda().expression());
		assertInstanceOf(Binary.class, model.get("explicit").property("product").asLambda().expression());
	}

	@Test void rejectsRemovedTypeSignaturesAndKeepsAnySelfCaptureSymbolic() throws Exception {
		assertThrows(IllegalArgumentException.class, () -> new MetamodelReader().read(
				new java.io.ByteArrayInputStream("Concept Calculation\n    def lambda:{ (double) -> double } function\n"
						.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
		var model = Models.create("Calculation sample\n", """
			Concept Calculation
			    def string label = "text"
			    def boolean enabled = true
			    def lambda function = () -> self.label
			    def lambda other = (x = false) -> x + self.enabled
			""");
		assertEquals(new Self("label"), model.get("sample").property("function").asLambda().expression());
		assertInstanceOf(Binary.class, model.get("sample").property("other").asLambda().expression());
	}

	@Test void loadsTheSameTaraValueFromAFileFolderAndReleaseZip() throws Exception {
		String text = "dsl calculations\nCalculation sample\n    function = (x) -> sqrt(x) // unchanged format\n";
		Path file = directory.resolve("model.tara");
		Files.writeString(file, text);
		Path zip = directory.resolve("release.zip");
		try (var output = new ZipOutputStream(Files.newOutputStream(zip))) {
			output.putNextEntry(new ZipEntry("model.tara"));
			output.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			output.closeEntry();
		}
		var expected = Models.create(text).get("sample").property("function");
		assertEquals(expected, Models.load(file).get("sample").property("function"));
		assertEquals(expected, Models.load(directory).get("sample").property("function"));
		assertEquals(expected, Models.load(zip).get("sample").property("function"));
	}

	@Test void keepsSymbolicModelReferencesAsOperands() throws Exception {
		assertEquals(new Binary(BinaryOperator.POWER, new Reference("ops"), new NumberLiteral("2")),
				read("() -> ops ^ 2").expression());
		assertEquals(new Reference("self.wx.size"), read("() -> self.wx.size").expression());
		assertEquals(new Reference("ops.amount"), read("() -> ops.amount").expression());
		assertEquals(new Reference("self"), read("() -> self").expression());
	}

	@Test void readsZeroArgumentFormulasUsingThePropertyDefinition() throws Exception {
		var model = Models.create("""
			Calculation inherited
			Calculation(formula=max(ops.amount, 2) ^ 2, count=3) inline
			Calculation explicit
			    formula = ops ^ 2
			Calculation constant
			    formula = 42
			""", """
			Concept Calculation
			    def lambda formula = 2 + 3
			    def integer count = 2
			""");
		for (String name : List.of("inherited", "inline", "explicit", "constant")) {
			var lambda = model.get(name).property("formula").asLambda();
			assertTrue(lambda.parameters().isEmpty());
			assertEquals(lambda.body(), lambda.source());
		}
		assertEquals("max(ops.amount, 2) ^ 2", model.get("inline").property("formula").asLambda().source());
		assertEquals(new BigDecimal("3"), model.get("inline").property("count").asNumber());
	}

	@Test void rejectsMalformedLambdasWithoutHanging() {
		for (String source : List.of("(x) ->", "(x) -> x +", "(x) -> (x + 2", "(x) -> x!!",
				"(x, x) -> x", "(x = 2, y) -> x", "(x) -> x · 2", "(x -> x"))
			assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
					assertThrows(IllegalArgumentException.class, () -> read(source), source));
	}

	@Test void anonymousIdentityIncludesTheLambdaButIgnoresExpressionSpacing() throws Exception {
		String compact = Models.create("Calculation(function=(x)->x+1)\n").mograms().get(0).identifier();
		String spaced = Models.create("Calculation(function=(x) -> (x + 1))\n").mograms().get(0).identifier();
		String changed = Models.create("Calculation(function=(x)->x+2)\n").mograms().get(0).identifier();
		assertEquals(compact, spaced);
		assertNotEquals(compact, changed);
	}

	private Value.Lambda read(String source) throws Exception {
		return Models.create("Calculation sample\n    function = " + source + "\n").get("sample").property("function").asLambda();
	}
}
