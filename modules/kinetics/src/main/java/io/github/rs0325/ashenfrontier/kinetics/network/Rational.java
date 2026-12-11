package io.github.rs0325.ashenfrontier.kinetics.network;

/**
 * 変速比の厳密な既約有理数表現（分母は常に正）。
 * 閉路の幾何拘束矛盾（JAMMED）判定を浮動小数誤差なしで行う。
 */
public record Rational(long num, long den) {
    public static final Rational ZERO = new Rational(0, 1);
    public static final Rational ONE = new Rational(1, 1);
    public static final Rational NEG_ONE = new Rational(-1, 1);
    public static final Rational HALF = new Rational(1, 2);
    public static final Rational NEG_HALF = new Rational(-1, 2);
    public static final Rational TWO = new Rational(2, 1);
    public static final Rational NEG_TWO = new Rational(-2, 1);

    public Rational {
        if (den == 0) throw new IllegalArgumentException("分母は0にできません");
        if (den < 0) {
            num = Math.negateExact(num);
            den = Math.negateExact(den);
        }
        if (num == 0) {
            den = 1;
        } else {
            long g = gcd(Math.abs(num), den);
            num /= g;
            den /= g;
        }
    }

    public static Rational of(long num, long den) {
        return new Rational(num, den);
    }

    public Rational multiply(Rational other) {
        long g1 = gcd(Math.abs(this.num), other.den);
        long g2 = gcd(Math.abs(other.num), this.den);
        long n = Math.multiplyExact(this.num / g1, other.num / g2);
        long d = Math.multiplyExact(this.den / g2, other.den / g1);
        return new Rational(n, d);
    }

    public Rational inverse() {
        if (num == 0) throw new ArithmeticException("0の逆数は定義できません");
        return new Rational(den, num);
    }

    public Rational negate() {
        return new Rational(Math.negateExact(num), den);
    }

    public int signum() {
        return Long.compare(num, 0);
    }

    public double toDouble() {
        return (double) num / (double) den;
    }

    public double absDouble() {
        return Math.abs(toDouble());
    }

    /** 許容変速比範囲 |r| ∈ [1/maxRatio, maxRatio] に収まるか判定する。 */
    public boolean isWithinMagnitude(long maxRatio) {
        if (num == 0) return false;
        long absNum = Math.abs(num);
        return absNum * maxRatio >= den && absNum <= den * maxRatio;
    }

    private static long gcd(long a, long b) {
        while (b != 0) {
            long t = a % b;
            a = b;
            b = t;
        }
        return a == 0 ? 1 : a;
    }

    @Override
    public String toString() {
        return den == 1 ? Long.toString(num) : num + "/" + den;
    }
}
