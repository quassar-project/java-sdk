package io.quassar.reader.model;

import java.io.Serializable;
import java.util.*;

/** Immutable, unevaluated expression tree consumed independently of the Tara parser. */
public sealed interface LambdaExpression extends Serializable {
	enum Kind { NUMBER, BOOLEAN, PARAMETER, CONSTANT, SELF, REFERENCE, UNARY, BINARY, CALL }

	enum UnaryOperator {
		POSITIVE("+"), NEGATIVE("-"), FACTORIAL("!"), NOT("!");
		private final String symbol;
		UnaryOperator(String symbol) { this.symbol = symbol; }
		public String symbol() { return symbol; }
	}

	enum BinaryOperator {
		ADD("+"), SUBTRACT("-"), MULTIPLY("*"), DIVIDE("/"), REMAINDER("%"),
		POWER("^"), CROSS_PRODUCT("×"), MATRIX_PRODUCT("@"), COMPOSE("::"),
		EQUAL("=="), NOT_EQUAL("!="), AND("&&"), OR("||"),
		GREATER_THAN("gt"), LESS_THAN("lt"), GREATER_OR_EQUAL("get"), LESS_OR_EQUAL("let");
		private final String symbol;
		BinaryOperator(String symbol) { this.symbol = symbol; }
		public String symbol() { return symbol; }
		public static BinaryOperator of(String symbol) {
			if (symbol.equals(":")) return DIVIDE;
			if (symbol.equals(":=")) return EQUAL;
			return Arrays.stream(values()).filter(operator -> operator.symbol.equals(symbol)).findFirst()
					.orElseThrow(() -> new IllegalArgumentException("Unknown operator " + symbol));
		}
	}

	Kind kind();

	default List<LambdaExpression> children() {
        if (this instanceof Unary unary) return List.of(unary.operand());
        if (this instanceof Binary binary) return List.of(binary.left(), binary.right());
        if (this instanceof Call call) return call.arguments();
        return List.of();
    }

	record NumberLiteral(String value) implements LambdaExpression {
		public NumberLiteral { Objects.requireNonNull(value); }
		@Override public Kind kind() { return Kind.NUMBER; }
	}

	record BooleanLiteral(boolean value) implements LambdaExpression {
		@Override public Kind kind() { return Kind.BOOLEAN; }
	}

	record Parameter(String name, int index) implements LambdaExpression {
		public Parameter { Objects.requireNonNull(name); if (index < 0) throw new IllegalArgumentException("Unknown parameter " + name); }
		@Override public Kind kind() { return Kind.PARAMETER; }
	}

	record Constant(String name) implements LambdaExpression {
		public Constant { Objects.requireNonNull(name); }
		@Override public Kind kind() { return Kind.CONSTANT; }
	}

	record Self(String property) implements LambdaExpression {
		public Self { Objects.requireNonNull(property); }
		@Override public Kind kind() { return Kind.SELF; }
	}

	/** A symbolic path to a model element or one of its members. */
	record Reference(String path) implements LambdaExpression {
		public Reference { Objects.requireNonNull(path); }
		@Override public Kind kind() { return Kind.REFERENCE; }
	}

	record Unary(UnaryOperator operator, LambdaExpression operand) implements LambdaExpression {
		public Unary { Objects.requireNonNull(operator); Objects.requireNonNull(operand); }
		@Override public Kind kind() { return Kind.UNARY; }
	}

	record Binary(BinaryOperator operator, LambdaExpression left, LambdaExpression right) implements LambdaExpression {
		public Binary { Objects.requireNonNull(operator); Objects.requireNonNull(left); Objects.requireNonNull(right); }
		@Override public Kind kind() { return Kind.BINARY; }
	}

	/** Function is a built-in name or a complete property path such as self.operations.square. */
	record Call(String function, List<LambdaExpression> arguments) implements LambdaExpression {
		public Call { Objects.requireNonNull(function); arguments = List.copyOf(arguments); }
		@Override public Kind kind() { return Kind.CALL; }
	}
}
