package com.seeker_lens_mobile.domain

import java.math.BigInteger

/**
 * Exact arbitrary-precision rational number p/q in Q (q > 0, gcd(|p|, q) == 1).
 * Eliminates IEEE-754 binary float drift when calculating on-device Constant-Product AMM slippage.
 */
class ExactRational private constructor(
    val num: BigInteger,
    val den: BigInteger,
) : Comparable<ExactRational> {

    operator fun plus(other: ExactRational): ExactRational =
        of(num.multiply(other.den).add(other.num.multiply(den)), den.multiply(other.den))

    operator fun minus(other: ExactRational): ExactRational =
        of(num.multiply(other.den).subtract(other.num.multiply(den)), den.multiply(other.den))

    operator fun times(other: ExactRational): ExactRational =
        of(num.multiply(other.num), den.multiply(other.den))

    operator fun div(other: ExactRational): ExactRational {
        require(other.num != BigInteger.ZERO) { "Division by zero in ExactRational" }
        return of(num.multiply(other.den), den.multiply(other.num))
    }

    override fun compareTo(other: ExactRational): Int =
        num.multiply(other.den).compareTo(other.num.multiply(den))

    fun isPositive(): Boolean = num > BigInteger.ZERO

    fun formatDecimal(places: Int = 2): String {
        if (places <= 0) return num.divide(den).toString()
        val neg = num < BigInteger.ZERO
        val absNum = num.abs()
        val scale = BigInteger.TEN.pow(places)
        val two = BigInteger.valueOf(2L)
        val scaled = absNum.multiply(scale).multiply(two).add(den).divide(two.multiply(den))
        val whole = scaled.divide(scale)
        val frac = scaled.remainder(scale).toString().padStart(places, '0')
        val sign = if (neg && (whole > BigInteger.ZERO || scaled > BigInteger.ZERO)) "-" else ""
        return "$sign$whole.$frac"
    }

    override fun equals(other: Any?): Boolean =
        other is ExactRational && num == other.num && den == other.den

    override fun hashCode(): Int = 31 * num.hashCode() + den.hashCode()

    override fun toString(): String = "$num/$den"

    companion object {
        val ZERO: ExactRational = ExactRational(BigInteger.ZERO, BigInteger.ONE)
        val ONE: ExactRational = ExactRational(BigInteger.ONE, BigInteger.ONE)

        fun of(numerator: Long, denominator: Long = 1L): ExactRational =
            of(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator))

        fun of(numerator: BigInteger, denominator: BigInteger): ExactRational {
            require(denominator != BigInteger.ZERO) { "Zero denominator" }
            if (numerator == BigInteger.ZERO) return ZERO
            val signNeg = (numerator < BigInteger.ZERO) xor (denominator < BigInteger.ZERO)
            val a = numerator.abs()
            val b = denominator.abs()
            val g = a.gcd(b)
            val rn = a.divide(g).let { if (signNeg) it.negate() else it }
            val rd = b.divide(g)
            return ExactRational(rn, rd)
        }

        fun parse(decimalStr: String?): ExactRational {
            val clean = decimalStr?.trim()?.replace(",", "")?.removePrefix("$") ?: return ZERO
            if (clean.isEmpty()) return ZERO
            if (clean.contains("/")) {
                val parts = clean.split("/", limit = 2)
                return runCatching {
                    of(BigInteger(parts[0].trim()), BigInteger(parts[1].trim()))
                }.getOrDefault(ZERO)
            }
            val neg = clean.startsWith("-")
            val unsigned = clean.removePrefix("-").removePrefix("+")
            val dotIdx = unsigned.indexOf('.')
            return runCatching {
                if (dotIdx < 0) {
                    val n = BigInteger(unsigned)
                    of(if (neg) n.negate() else n, BigInteger.ONE)
                } else {
                    val wholePart = unsigned.substring(0, dotIdx).ifEmpty { "0" }
                    val fracPart = unsigned.substring(dotIdx + 1)
                    val scale = BigInteger.TEN.pow(fracPart.length)
                    val combined = BigInteger(wholePart + fracPart)
                    of(if (neg) combined.negate() else combined, scale)
                }
            }.getOrDefault(ZERO)
        }

        /**
         * Constant-Product AMM (x * y = k) pocket swap slippage + LP fee in exact basis points (bps).
         * Symmetric 50/50 reserve => quoteReserve = reserveUsd / 2; impact = dx / (quoteReserve + dx).
         */
        fun computeAmmImpactBps(
            reserveUsd: ExactRational,
            tradeUsd: ExactRational,
            lpFeeBps: Long = 30L,
        ): ExactRational {
            if (!reserveUsd.isPositive() || !tradeUsd.isPositive()) {
                return of(10_000L, 1L)
            }
            val quoteSide = reserveUsd / of(2L, 1L)
            val impactRatio = tradeUsd / (quoteSide + tradeUsd)
            return (impactRatio * of(10_000L, 1L)) + of(lpFeeBps, 1L)
        }
    }
}
