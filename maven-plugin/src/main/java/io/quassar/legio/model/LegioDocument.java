package io.quassar.legio.model;

import java.util.List;

public record LegioDocument(List<Statement> statements) {
    public LegioDocument { statements = List.copyOf(statements); }

    public record Statement(int line, int indentation, List<String> parts, List<Statement> children) {
        public Statement {
            parts = List.copyOf(parts);
            children = List.copyOf(children);
        }

        public String text() {
            StringBuilder result = new StringBuilder();
            String previous = "";
            for (int index = 0; index < parts.size(); index++) {
                String part = parts.get(index);
                if (part.equals("=")) result.append(" = ");
                else if (part.equals(">")) result.append(" > ");
                else if (part.equals(";")) result.append(" ; ");
                else if (part.equals("@")) {
                    boolean buildVariant = index > 0 && index + 1 < parts.size()
                        && parts.get(index - 1).equals("jar") && parts.get(index + 1).equals("uber");
                    result.append(buildVariant ? "@" : " @");
                }
                else {
                    if (!previous.isEmpty() && !previous.equals("@") && !previous.equals("=")
                        && !previous.equals(">") && !previous.equals(";")) result.append(' ');
                    result.append(part);
                }
                previous = part;
            }
            return result.toString().trim();
        }
    }
}
