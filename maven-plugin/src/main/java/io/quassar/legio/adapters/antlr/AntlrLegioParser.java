package io.quassar.legio.adapters.antlr;

import io.quassar.legio.model.LegioDocument;
import io.quassar.legio.ports.LegioSyntaxParser;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.misc.ParseCancellationException;

import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

public final class AntlrLegioParser implements LegioSyntaxParser {
    @Override
    public LegioDocument parse(String source) {
        var lexer = new LegioLexer(CharStreams.fromString(source));
        var parser = new LegioParser(new CommonTokenStream(lexer));
        var errors = new Errors();
        lexer.removeErrorListeners();
        parser.removeErrorListeners();
        lexer.addErrorListener(errors);
        parser.addErrorListener(errors);
        var tree = parser.document();
        if (!errors.messages.isEmpty()) throw new ParseCancellationException(String.join(System.lineSeparator(), errors.messages));

        var roots = new ArrayList<MutableStatement>();
        Deque<MutableStatement> parents = new LinkedList<>();
        for (var statement : tree.statement()) {
            var token = statement.getStart();
            int indentation = token.getCharPositionInLine();
            var parts = new ArrayList<String>();
            for (int i = 0; i < statement.getChildCount(); i++) parts.add(statement.getChild(i).getText());
            while (!parents.isEmpty() && parents.peek().indentation >= indentation) parents.pop();
            var node = new MutableStatement(token.getLine(), indentation, parts);
            if (parents.isEmpty()) {
                if (indentation != 0) throw new ParseCancellationException("line " + token.getLine() + ": top-level declaration is indented");
                roots.add(node);
            } else parents.peek().children.add(node);
            parents.push(node);
        }
        return new LegioDocument(roots.stream().map(MutableStatement::freeze).toList());
    }

    private static final class MutableStatement {
        final int line;
        final int indentation;
        final List<String> parts;
        final List<MutableStatement> children = new ArrayList<>();
        MutableStatement(int line, int indentation, List<String> parts) {
            this.line = line;
            this.indentation = indentation;
            this.parts = parts;
        }
        LegioDocument.Statement freeze() {
            return new LegioDocument.Statement(line, indentation, parts, children.stream().map(MutableStatement::freeze).toList());
        }
    }

    private static final class Errors extends BaseErrorListener {
        final List<String> messages = new ArrayList<>();
        @Override public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
                                          int charPositionInLine, String message, RecognitionException exception) {
            messages.add("line " + line + ":" + charPositionInLine + " " + message);
        }
    }
}
