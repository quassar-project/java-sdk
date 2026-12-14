package tests;

import io.quassar.metamodel.domain.MetamodelReader;
import io.quassar.metamodel.domain.MetamodelResolver;
import io.quassar.metamodel.domain.MetamodelScope;
import io.quassar.metamodel.model.Metamodel;
import io.quassar.metamodel.model.ResolvedMetamodel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetamodelPackageOwnershipTest {
    @Test
    void metamodelPackagesComeFromOneArtifactWhenDependenciesAreSigned() {
        var reader = MetamodelReader.class.getProtectionDomain().getCodeSource().getLocation();
        for (Class<?> type : new Class<?>[]{MetamodelResolver.class, MetamodelScope.class,
                Metamodel.class, ResolvedMetamodel.class}) {
            assertEquals(reader, type.getProtectionDomain().getCodeSource().getLocation(),
                    type.getName() + " must share its artifact with the reader to avoid signer conflicts");
        }
    }
}
