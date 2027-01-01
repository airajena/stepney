package io.github.airajena.stepney.permit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.time.Clock;
import java.time.Instant;
import java.util.random.RandomGenerator;

/** Rules are plain Java without a clock, a network, a framework or dice (NFR-12). */
public final class PureRules {

    private static final String SHARED = "io.github.airajena.stepney.permit";

    private PureRules() {}

    /** Checks all classes directly in this package. */
    public static void check(String rules) {
        JavaClasses found = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .withImportOption(location -> !location.contains("testFixtures") && !location.contains("test-fixtures"))
                .importPackages(rules);

        classes()
                .that()
                .resideInAPackage(rules)
                .should()
                .onlyDependOnClassesThat()
                .resideInAnyPackage(
                        rules,
                        SHARED,
                        "java.lang..",
                        "java.time..",
                        "java.util",
                        "java.util.function",
                        "java.util.stream",
                        "org.jspecify..")
                .check(found);
        noClasses()
                .that()
                .resideInAPackage(rules)
                .should()
                .callMethod(System.class, "nanoTime")
                .orShould()
                .callMethod(System.class, "currentTimeMillis")
                .orShould()
                .callMethod(Instant.class, "now")
                .orShould()
                .callMethod(Math.class, "random")
                .orShould()
                .dependOnClassesThat()
                .areAssignableTo(Clock.class)
                .orShould()
                .dependOnClassesThat()
                .areAssignableTo(RandomGenerator.class)
                .check(found);
    }
}
