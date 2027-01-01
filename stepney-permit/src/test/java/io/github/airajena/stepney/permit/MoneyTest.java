package io.github.airajena.stepney.permit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MoneyTest {

    private static final Money LARGEST = Money.ofPaise(Long.MAX_VALUE);
    private static final Money SMALLEST = Money.ofPaise(Long.MIN_VALUE);
    private static final Money ONE = Money.ofPaise(1);

    @Test
    void addsAndSubtracts() {
        assertThat(Money.ofPaise(150).plus(Money.ofPaise(70))).isEqualTo(Money.ofPaise(220));
        assertThat(Money.ofPaise(150).minus(Money.ofPaise(220))).isEqualTo(Money.ofPaise(-70));
    }

    @Test
    void failsOnOverflowInsteadOfWrappingAround() {
        assertThatThrownBy(() -> LARGEST.plus(ONE)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> SMALLEST.minus(ONE)).isInstanceOf(ArithmeticException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1, false, true", "0, false, false", "1, true, false"})
    void knowsItsSign(long paise, boolean positive, boolean negative) {
        assertThat(Money.ofPaise(paise).isPositive()).isEqualTo(positive);
        assertThat(Money.ofPaise(paise).isNegative()).isEqualTo(negative);
    }

    @Test
    void sortsByAmount() {
        assertThat(ONE).isGreaterThan(Money.ZERO).isLessThan(LARGEST);
    }

    @Test
    void findsTheLargerOne() {
        assertThat(ONE.isAbove(Money.ZERO)).isTrue();
        assertThat(ONE.isAbove(ONE)).isFalse();
        assertThat(Money.larger(ONE, Money.ZERO)).isEqualTo(ONE);
        assertThat(Money.larger(Money.ZERO, ONE)).isEqualTo(ONE);
    }

    @ParameterizedTest
    @CsvSource({
        "200000, ₹2000.00",
        "5, ₹0.05",
        "110, ₹1.10",
        "-5, -₹0.05",
        "-12345, -₹123.45",
        "0, ₹0.00",
        "-9223372036854775808, -₹92233720368547758.08"
    })
    void readsLikeMoney(long paise, String text) {
        assertThat(Money.ofPaise(paise)).hasToString(text);
    }
}
