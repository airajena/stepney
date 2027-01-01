package io.github.airajena.stepney.sim;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

    /** A checker that used the rules of the banks could be wrong in the same way as they are. */
    @Test
    void theCheckerKnowsNoRule() {
        noClasses()
                .that()
                .haveSimpleName("Checker")
                .or()
                .haveSimpleName("AnswerKey")
                .or()
                .haveSimpleName("Scenario")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("..rules..")
                .check(new ClassFileImporter().importPackages("io.github.airajena.stepney.sim"));
    }
}
