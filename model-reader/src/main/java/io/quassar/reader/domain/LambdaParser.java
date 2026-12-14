package io.quassar.reader.domain;

import io.quassar.reader.model.LambdaExpression;
import io.quassar.reader.model.Value;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static io.quassar.reader.model.LambdaExpression.*;

final class LambdaParser {
	private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");
	private static final Map<String, Double> CONSTANTS = Map.of("pi", Math.PI, "e", Math.E,
			"tau", 2 * Math.PI, "phi", (1 + Math.sqrt(5)) / 2);
	private final String source;
	private final List<Value.LambdaParameter> parameters = new ArrayList<>();
	private int position;

	private LambdaParser(String source) { this.source = source; }

	static Value.Lambda parse(String source) { return new LambdaParser(source).read(); }

	static Value.Lambda implicit(String source) { return new LambdaParser(source).readBody(); }

	private Value.Lambda read() {
		require("(");
		boolean optional = false;
		if (!take(")")) {
			do {
				String name = identifier();
				if (name.equals("self") || CONSTANTS.containsKey(name) || name.equals("true") || name.equals("false") ||
						parameters.stream().anyMatch(parameter -> parameter.name().equals(name)))
					throw invalid("Invalid or duplicate parameter " + name);
				Value value = take("=") ? defaultValue() : new Value.Empty();
				if (optional && value.isEmpty()) throw invalid("Required parameter after a default parameter");
				optional |= !value.isEmpty();
				parameters.add(new Value.LambdaParameter(name, value));
			} while (take(","));
			require(")");
		}
		require("->");
		return readBody();
	}

	private Value.Lambda readBody() {
		space();
		int body = position;
		LambdaExpression expression = logicalOr();
		space();
		if (position != source.length()) throw invalid("Unexpected text");
		return new Value.Lambda(parameters, expression, source.substring(body).stripTrailing(), source);
	}

	private Value defaultValue() {
		boolean negative = take("-");
		boolean signed = negative || take("+");
		String number = number();
		if (number != null) return new Value.Number(new BigDecimal((negative ? "-" : "") + number));
		if (signed) throw invalid("Expected a numeric default");
		String name = identifier();
		if (CONSTANTS.containsKey(name)) return new Value.Number(BigDecimal.valueOf(CONSTANTS.get(name)));
		if (name.equals("true") || name.equals("false")) return new Value.Bool(Boolean.parseBoolean(name));
		throw invalid("Expected a literal or constant default");
	}

	private LambdaExpression logicalOr() {
		LambdaExpression value = logicalAnd();
		while (take("||")) value = new Binary(BinaryOperator.OR, value, logicalAnd());
		return value;
	}

	private LambdaExpression logicalAnd() {
		LambdaExpression value = equality();
		while (take("&&")) value = new Binary(BinaryOperator.AND, value, equality());
		return value;
	}

	private LambdaExpression equality() {
		LambdaExpression value = comparison();
		if (take("==") || take(":=")) return new Binary(BinaryOperator.EQUAL, value, comparison());
		if (take("!=")) return new Binary(BinaryOperator.NOT_EQUAL, value, comparison());
		return value;
	}

	private LambdaExpression comparison() {
		LambdaExpression value = composition();
		for (String operator : List.of("gt", "lt", "get", "let"))
			if (takeWord(operator)) return new Binary(BinaryOperator.of(operator), value, composition());
		return value;
	}

	private LambdaExpression composition() {
		LambdaExpression value = additive();
		while (take("::")) value = new Binary(BinaryOperator.COMPOSE, value, additive());
		return value;
	}

	private boolean takeWord(String word) {
		space();
		int end = position + word.length();
		if (!source.startsWith(word, position) || (end < source.length() &&
				(Character.isLetterOrDigit(source.charAt(end)) || source.charAt(end) == '_'))) return false;
		position = end;
		return true;
	}

	private LambdaExpression additive() {
		LambdaExpression value = multiplicative();
		while (true) {
			if (take("+")) value = new Binary(BinaryOperator.ADD, value, multiplicative());
			else if (take("-")) value = new Binary(BinaryOperator.SUBTRACT, value, multiplicative());
			else return value;
		}
	}

	private LambdaExpression multiplicative() {
		LambdaExpression value = unary();
		while (true) {
			space();
			if (position == source.length() || "*×@/%:".indexOf(source.charAt(position)) < 0
					|| source.startsWith("::", position) || source.startsWith(":=", position)) return value;
			String operator = String.valueOf(source.charAt(position++));
			value = new Binary(BinaryOperator.of(operator), value, unary());
		}
	}

	private LambdaExpression unary() {
		if (take("+")) return new Unary(UnaryOperator.POSITIVE, unary());
		if (take("-")) return new Unary(UnaryOperator.NEGATIVE, unary());
		if (takeBang()) return new Unary(UnaryOperator.NOT, unary());
		LambdaExpression value = atom();
		if (takeBang()) value = new Unary(UnaryOperator.FACTORIAL, value);
		return take("^") ? new Binary(BinaryOperator.POWER, value, unary()) : value;
	}

	private LambdaExpression atom() {
		if (take("(")) {
			LambdaExpression value = logicalOr();
			require(")");
			return value;
		}
		String number = number();
		if (number != null) return new NumberLiteral(number);
		String name = identifier();
		List<String> path = new ArrayList<>();
		path.add(name);
		while (take(".")) path.add(identifier());
		String function = String.join(".", path);
		if (take("(")) {
			if (name.equals("self") && path.size() == 1) throw invalid("Expected a lambda property after self");
			List<LambdaExpression> arguments = new ArrayList<>();
			if (!take(")")) {
				do { arguments.add(logicalOr()); } while (take(","));
				require(")");
			}
			return new Call(function, arguments);
		}
		if (name.equals("self") && path.size() == 2) return new Self(path.get(1));
		if (path.size() == 1) {
			if (CONSTANTS.containsKey(name)) return new Constant(name);
			if (name.equals("true") || name.equals("false")) return new BooleanLiteral(Boolean.parseBoolean(name));
			for (int i = 0; i < parameters.size(); i++)
				if (parameters.get(i).name().equals(name)) return new Parameter(name, i);
		}
		return new Reference(function);
	}

	private String number() {
		space();
		var matcher = NUMBER.matcher(source).region(position, source.length());
		if (!matcher.lookingAt()) return null;
		position = matcher.end();
		return matcher.group();
	}

	private String identifier() {
		space();
		int start = position;
		if (position == source.length() || !(Character.isLetter(source.charAt(position)) || source.charAt(position) == '_'))
			throw invalid("Expected an identifier or expression");
		position++;
		while (position < source.length() && (Character.isLetterOrDigit(source.charAt(position)) || source.charAt(position) == '_')) position++;
		return source.substring(start, position);
	}

	private boolean takeBang() {
		space();
		return !source.startsWith("!=", position) && take("!");
	}

	private boolean take(String token) {
		space();
		if (!source.startsWith(token, position)) return false;
		position += token.length();
		return true;
	}

	private void require(String token) { if (!take(token)) throw invalid("Expected " + token); }
	private void space() { while (position < source.length() && Character.isWhitespace(source.charAt(position))) position++; }
	private IllegalArgumentException invalid(String message) {
		return new IllegalArgumentException("Invalid lambda at column " + (position + 1) + ": " + message);
	}
}
