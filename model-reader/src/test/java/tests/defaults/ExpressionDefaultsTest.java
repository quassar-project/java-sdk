package tests.defaults;

import io.quassar.reader.model.Value;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpressionDefaultsTest {
    @Test void nativeDefaultRetainsSpacesOperatorsAndStrings() throws Exception {
        String code = "self.count > 0 ? \"as private\" : \"empty\"";
        assertEquals(new Value.Expression(code), DefaultsContract.settings("\tdef object action = '" + code + "'\n", "").get("first").property("action"));
    }
    @Test void explicitExpressionReplacesDefaultExpression() throws Exception {
        assertEquals(new Value.Expression("other.run(1, 2)"), DefaultsContract.settings("\tdef object action = 'self.run()'\n", "\taction = 'other.run(1, 2)'\n").get("first").property("action"));
    }
    @Test void objectExpressionIsPreservedWithoutExecutingIt() throws Exception {
        assertEquals(new Value.Expression("new Object()"), DefaultsContract.settings("\tdef object:java.lang.Object data = 'new Object()'\n", "").get("first").property("data"));
    }
    @Test void concreteWordCanOverrideAnExpressionDefault() throws Exception {
        assertEquals(new Value.Reference("Closed"), DefaultsContract.settings("\tdef word:{Open Closed} state = 'chooseState()'\n", "\tstate = Closed\n").get("first").property("state"));
    }
    @Test void quotedAnnotationsAndCommentsRemainStringContent() throws Exception {
        assertEquals(new Value.Text("x // keep"), DefaultsContract.settings("\tdef string text = \"x // keep\"\n", "").get("first").property("text"));
    }
}
