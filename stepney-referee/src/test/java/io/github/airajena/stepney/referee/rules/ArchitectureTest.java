package io.github.airajena.stepney.referee.rules;

import io.github.airajena.stepney.permit.PureRules;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

    @Test
    void rulesArePlainJavaWithoutAClock() {
        PureRules.check("io.github.airajena.stepney.referee.rules");
    }
}
