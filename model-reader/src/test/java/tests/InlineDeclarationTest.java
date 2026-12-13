package tests;

import io.quassar.reader.Models;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InlineDeclarationTest {
	@Test void inlineStatementsProduceTheSameModelAsIndentedDeclarations() throws Exception {
		for (String[] pair : new String[][]{
				{"A a; B b; C c\n", "A a\nB b\nC c\n"},
				{"Container parent\n    A a; B b; C c\n", "Container parent\n    A a\n    B b\n    C c\n"},
				{"Container parent > A a; B b; C c\n", "Container parent\n    A a\n    B b\n    C c\n"},
				{"Container parent > A(value=1) a; B(value=2) b; C(value=3) c\n", "Container parent\n    A(value=1) a\n    B(value=2) b\n    C(value=3) c\n"},
				{"Container parent > Group group > A a; B b; C c\n", "Container parent\n    Group group\n        A a\n        B b\n        C c\n"},
				{"Container parent\n    Group group > A a; B b\n    C c\n", "Container parent\n    Group group\n        A a\n        B b\n    C c\n"},
				{"Container parent > Group group > A a; B b\n        C c\n            D d\n    E e\n", "Container parent\n    Group group\n        A a\n        B b\n        C c\n            D d\n    E e\n"},
				{"Container parent > A a > value = 1; B b\n", "Container parent\n    A a\n        value = 1\n        B b\n"},
				{"Container parent > A(functions=(x)->x; (y)->y) a; B b\n", "Container parent\n    A(functions=(x)->x; (y)->y) a\n    B b\n"}
		}) assertEquals(Models.create(pair[1]).mograms(), Models.create(pair[0]).mograms(), pair[0]);
	}
}
