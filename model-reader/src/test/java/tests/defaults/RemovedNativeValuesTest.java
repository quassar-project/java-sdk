package tests.defaults;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RemovedNativeValuesTest {
    @Test void rejectsObjectPropertiesAndLists() {
        for (String type : new String[]{"object", "object[]", "object:{\"java.util.Map\"}"})
            assertThrows(IllegalArgumentException.class, () -> DefaultsContract.settings("\tdef " + type + " metadata = empty\n", ""));
    }
    @Test void rejectsQuotedNativeDefaultsAndAssignments() {
        assertThrows(IllegalArgumentException.class, () -> DefaultsContract.settings("\tdef integer amount = 'run()'\n", ""));
        assertThrows(IllegalArgumentException.class, () -> DefaultsContract.settings("\tdef integer amount = 1\n", "\tamount = 'run()'\n"));
    }
    @Test void rejectsMultilineNativeDefaults() {
        assertThrows(IllegalArgumentException.class, () -> DefaultsContract.settings("\tdef integer amount = --\nreturn 1;\n--\n", ""));
    }
}
