package io.github.airajena.stepney.permit;

/**
 * An amount in whole paise. It can be negative, because an account can be overspent after a merge.
 *
 * <p>Arithmetic fails on overflow instead of wrapping around.
 */
public record Money(long paise) implements Comparable<Money> {

    public static final Money ZERO = new Money(0);

    public static Money ofPaise(long paise) {
        return new Money(paise);
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(paise, other.paise));
    }

    public Money minus(Money other) {
        return new Money(Math.subtractExact(paise, other.paise));
    }

    public boolean isPositive() {
        return paise > 0;
    }

    public boolean isNegative() {
        return paise < 0;
    }

    public boolean isAbove(Money other) {
        return paise > other.paise;
    }

    public static Money larger(Money a, Money b) {
        return a.isAbove(b) ? a : b;
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(paise, other.paise);
    }

    /** For people and logs: {@code ₹2000.00}. */
    @Override
    public String toString() {
        long rupees = Math.abs(paise / 100);
        long rest = Math.abs(paise % 100);
        return (paise < 0 ? "-₹" : "₹") + rupees + (rest < 10 ? ".0" : ".") + rest;
    }
}
