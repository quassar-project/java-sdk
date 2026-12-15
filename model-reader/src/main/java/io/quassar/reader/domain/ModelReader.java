package io.quassar.reader.domain;

import io.quassar.reader.model.Model;
import io.quassar.reader.model.Property;
import io.quassar.reader.model.Value;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.LineNumberReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class ModelReader {
	public Model read(InputStream input) throws IOException {
		return readTree(linesOf(input)).build();
	}

	static Value value(String text) {
		return new LineReader(ModelTokenizer.readLine(text)).readValue();
	}

	private static LineNumberReader linesOf(InputStream input) {
		return new LineNumberReader(new InputStreamReader(input, UTF_8));
	}

	private MogramTree readTree(LineNumberReader lines) throws IOException {
		MogramTree tree = new MogramTree();
		for (String line = lines.readLine(); line != null; line = lines.readLine())
			tree.readLine(ModelTokenizer.readLine(line), lines.getLineNumber());
		return tree;
	}

	static final class LineReader {
		private final ModelTokenizer.Line line;
		private final List<String> tokens;
		private int position;

		LineReader(ModelTokenizer.Line line) {
			this.line = line;
			this.tokens = line.tokens();
		}

		private String currentToken() {
			return position < tokens.size() ? tokens.get(position) : "";
		}

		private String nextToken() {
			return tokens.get(position++);
		}

		boolean hasNext() {
			return !currentToken().isEmpty();
		}

		boolean take(String token) {
			if (!currentToken().equals(token)) return false;
			position++;
			return true;
		}

		boolean isProperty() {
			return position + 1 < tokens.size() && tokens.get(position + 1).equals("=");
		}

		private boolean isValueEnd() {
			return currentToken().isEmpty() || List.of(",", ")", ">", ";").contains(currentToken());
		}

		Property readProperty() {
			String name = nextToken();
			nextToken();
			return readPropertyValue(name, "", -1);
		}

		MogramBuilder readMogram() {
			String type = nextToken();
			List<Property> properties = readProperties(type);
			String identifier = readIdentifier();
			List<String> facets = readFacets(properties);
			return new MogramBuilder(type, identifier, properties, facets);
		}

		private List<String> readFacets(List<Property> properties) {
			List<String> facets = new ArrayList<>();
			if (take("is")) {
				while (!currentToken().isEmpty() && !currentToken().equals(">") && !currentToken().equals(";")) {
					String name = nextToken();
					facets.add(name);
					properties.addAll(readProperties(name));
				}
			}
			return facets;
		}

		private String readIdentifier() {
			if (currentToken().isEmpty() || currentToken().equals("is") || currentToken().equals(">") || currentToken().equals(";")) return "";
			return nextToken();
		}

		private List<Property> readProperties(String type) {
			List<Property> result = new ArrayList<>();
			if (!take("(")) return result;
			int index = 0;
			while (!take(")")) {
				if (!hasNext()) throw new IllegalArgumentException("Unclosed property list");
				String name = null;
				if (isProperty()) {
					name = nextToken();
					nextToken();
				}
				result.add(readPropertyValue(name, name == null ? type : "", name == null ? index : -1));
				index++;
				take(",");
			}
			return result;
		}

		private Property readPropertyValue(String name, String type, int index) {
			int start = position;
			Value value = readValue();
			return new Property(name, value, Property.Origin.EXPLICIT, type, index, line.source(start, position));
		}

		private int groupedExpressionEnd() {
			int depth = 0;
			boolean grouped = false;
			int end = position;
			for (; end < tokens.size(); end++) {
				String token = tokens.get(end);
				if (depth == 0 && List.of(",", ")", ">", ";").contains(token)) break;
				if (token.equals("(")) { depth++; grouped = true; }
				if (token.equals(")")) depth--;
			}
			return grouped ? end : position;
		}

		private Value readValue() {
			int end = groupedExpressionEnd();
			if (end > position) {
				Value expression = LambdaParser.implicit(line.source(position, end));
				position = end;
				return expression;
			}
			List<Value> values = new ArrayList<>();
			while (true) {
				if (isValueEnd()) {
					if (currentToken().equals(";") && !values.isEmpty() && values.get(values.size() - 1).isLambda() &&
							position + 1 < tokens.size() && tokens.get(position + 1).startsWith("(")) position++;
					else break;
				}
				values.add(readAtom(nextToken()));
			}
			if (values.isEmpty()) return new Value.Empty();
			return values.size() == 1 ? values.get(0) : new Value.Sequence(values);
		}

		private Value readAtom(String text) {
			if (text.startsWith("(")) return LambdaParser.parse(text);
			if (text.startsWith("'") || text.startsWith("--")) throw new IllegalArgumentException("Native expressions are not supported");
            if (text.startsWith("@")) throw new IllegalArgumentException("Unsupported value syntax");
			if (text.equals("empty")) return new Value.Empty();
			if (text.startsWith("\"")) return new Value.Text(unquote(text));
			if (text.equals("true") || text.equals("false")) return new Value.Bool(Boolean.parseBoolean(text));
			try {
				return new Value.Number(new BigDecimal(text));
			} catch (NumberFormatException ignored) {
				return new Value.Reference(text);
			}
		}

		private String unquote(String text) {
			StringBuilder result = new StringBuilder();
			for (int i = 1; i < text.length() - 1; i++) {
				char c = text.charAt(i);
				if (c == '\\' && i + 1 < text.length() - 1) {
					char escaped = text.charAt(++i);
					switch (escaped) {
						case 'n':
							result.append('\n');
							break;
						case 'r':
							result.append('\r');
							break;
						case 't':
							result.append('\t');
							break;
						case '\'':
						case '"':
						case '\\':
							result.append(escaped);
							break;
						default:
							result.append('\\').append(escaped);
							break;
					}
				} else result.append(c);
			}
			return result.toString();
		}
	}
}
