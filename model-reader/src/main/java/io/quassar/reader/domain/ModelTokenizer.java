package io.quassar.reader.domain;

import java.util.ArrayList;
import java.util.List;

final class ModelTokenizer {
	private static final int TAB_WIDTH = 4;
	private static final String DELIMITERS = "()=,>;";

	private final String text;
	private int position;
	private final List<Integer> starts = new ArrayList<>();

	private ModelTokenizer(String text) {
		this.text = text;
	}

	static Line readLine(String text) {
		ModelTokenizer tokenizer = new ModelTokenizer(text);
		return new Line(indentation(text), tokenizer.readTokens(), text, List.copyOf(tokenizer.starts));
	}

	private List<String> readTokens() {
		List<String> tokens = new ArrayList<>();
		while (position < text.length()) {
			if (Character.isWhitespace(text.charAt(position))) {
				position++;
			} else if (text.startsWith("//", position)) {
				break;
			} else {
				starts.add(position);
				tokens.add(readToken());
			}
		}
		return tokens;
	}

	private String readToken() {
		int start = position;
		if (text.charAt(position) == '(' && readLambda()) return text.substring(start, position).stripTrailing();
		char first = text.charAt(position++);
		if (first == '"' || first == '\'') {
			skipQuotedText(first);
		} else if (!isDelimiter(first)) skipUnquotedText();
		return text.substring(start, position);
	}

	/** Keep a lambda together so its commas and parentheses do not delimit model properties. */
	private boolean readLambda() {
		int closing = position;
		int nesting = 0;
		char quote = 0;
		for (; closing < text.length(); closing++) {
			char c = text.charAt(closing);
			if (quote != 0) {
				if (c == '\\') closing++;
				else if (c == quote) quote = 0;
			} else if (c == '\'' || c == '"') quote = c;
			else if (c == '(') nesting++;
			else if (c == ')' && --nesting == 0) break;
		}
		if (closing >= text.length()) return false;
		int arrow = closing + 1;
		while (arrow < text.length() && Character.isWhitespace(text.charAt(arrow))) arrow++;
		if (!text.startsWith("->", arrow)) return false;
		int depth = 0;
		position = arrow + 2;
		while (position < text.length()) {
			char c = text.charAt(position);
			if (text.startsWith("//", position)) break;
			if (depth == 0 && (c == ',' || c == ')' || c == '>' || c == ';')) break;
			if (c == '(') depth++;
			if (c == ')') depth--;
			position++;
		}
		return true;
	}

	private void skipQuotedText(char quote) {
		while (position < text.length()) {
			char character = text.charAt(position++);
			if (character == '\\' && position < text.length()) {
				position++;
			} else if (character == quote) return;
		}
	}

	private void skipUnquotedText() {
		while (position < text.length()) {
			char character = text.charAt(position);
			if (Character.isWhitespace(character) || isDelimiter(character)
					|| text.startsWith("//", position)) {
				return;
			}
			position++;
		}
	}

	private static boolean isDelimiter(char character) {
		return DELIMITERS.indexOf(character) >= 0;
	}

	private static int indentation(String text) {
		int column = 0;
		for (char character : text.toCharArray()) {
			if (character == ' ') {
				column++;
			} else if (character == '\t') {
				column += TAB_WIDTH - column % TAB_WIDTH;
			} else break;
		}
		return column;
	}

	record Line(int indentation, List<String> tokens, String text, List<Integer> starts) {
		String source(int first, int end) {
			if (first == end) return "";
			return text.substring(starts.get(first), starts.get(end - 1) + tokens.get(end - 1).length());
		}

		Line {
			tokens = List.copyOf(tokens);
		}
	}
}
