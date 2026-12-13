package io.quassar.reader.domain;

import io.quassar.reader.domain.ModelReader.LineReader;
import io.quassar.reader.model.Model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

final class MogramTree {
	private static final int INLINE_INDENT = 4;
	private final List<MogramBuilder> roots = new ArrayList<>();
	private final Deque<Ancestor> ancestors = new ArrayDeque<>();

	void readLine(ModelTokenizer.Line line, int lineNumber) {
		if (line.tokens().isEmpty()) return;
		MogramBuilder parent = findParent(line.indentation());
		LineReader reader = new LineReader(line.tokens());
		do {
			if (reader.isProperty()) readProperty(reader, parent, lineNumber);
			else readMogram(reader, parent, line.indentation());
		} while (reader.take(";") && reader.hasNext());
	}

	Model build() {
		return new Model(MogramBuilder.build(roots));
	}

	private MogramBuilder findParent(int indentation) {
		while (!ancestors.isEmpty() && ancestors.peek().indentation() >= indentation) ancestors.pop();
		return ancestors.isEmpty() ? null : ancestors.peek().mogram();
	}

	private void readProperty(LineReader reader, MogramBuilder parent, int lineNumber) {
		if (parent == null) throw new IllegalArgumentException("Line " + lineNumber + ": root property");
		parent.addProperty(reader.readProperty());
	}

	private void readMogram(LineReader reader, MogramBuilder parent, int indentation) {
		MogramBuilder mogram = reader.readMogram();
		if (parent == null) {
			roots.add(mogram);
		} else parent.addChild(mogram);
		while (!ancestors.isEmpty() && ancestors.peek().indentation() >= indentation) ancestors.pop();
		ancestors.push(new Ancestor(indentation, mogram));
		readInlineMembers(reader, mogram, indentation);
	}

	private void readInlineMembers(LineReader reader, MogramBuilder mogram, int indentation) {
		if (!reader.take(">")) return;
		do {
			if (reader.isProperty()) mogram.addProperty(reader.readProperty());
			else readMogram(reader, mogram, indentation + INLINE_INDENT);
		} while ((reader.take(";") || reader.take(">")) && reader.hasNext());
	}

	private record Ancestor(int indentation, MogramBuilder mogram) {
	}
}
