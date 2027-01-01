package io.github.airajena.stepney.main.rules;

import org.jspecify.annotations.Nullable;

public sealed interface MergeResult {

    /**
     * To be saved in one transaction.
     *
     * @param payment empty if the decision was not about a payment
     * @param openCase what a person should look at, if anything
     */
    record Applied(
            Account account,
            @Nullable Payment payment,
            @Nullable CaseKind openCase) implements MergeResult {}

    /** This decision is already in the books. */
    record AlreadyApplied() implements MergeResult {}

    /** A decision with a smaller number is missing. */
    record TooEarly() implements MergeResult {}

    enum CaseKind {
        /** Both banks know the payment ID, but with another account or amount. */
        CONTRADICTION,
        /** Both banks answered the same try differently. That should be impossible. */
        SAME_TRY_TWO_ANSWERS,
        /** The backup approved a payment because it did not know that the account was frozen. */
        PAID_WHILE_FROZEN
    }
}
