package io.github.airajena.stepney.permit;

import org.junit.jupiter.api.Test;

class ArchitectureTest {

    @Test
    void rulesArePlainJavaWithoutAClock() {
        PureRules.check("io.github.airajena.stepney.permit");
    }
}
