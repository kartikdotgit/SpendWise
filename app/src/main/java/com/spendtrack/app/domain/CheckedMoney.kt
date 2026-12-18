package com.spendtrack.app.domain

internal inline fun <T> checkedOrNull(block: () -> T): T? = try {
    block()
} catch (_: ArithmeticException) {
    null
}

internal fun checkedAddOrNull(a: Long, b: Long): Long? = checkedOrNull { Math.addExact(a, b) }

internal fun checkedSubOrNull(a: Long, b: Long): Long? = checkedOrNull { Math.subtractExact(a, b) }

internal fun checkedNegateOrNull(a: Long): Long? = checkedOrNull { Math.negateExact(a) }

internal fun checkedAbsOrNull(a: Long): Long? = if (a >= 0L) a else checkedNegateOrNull(a)

internal inline fun <T> checkedSumOrNull(items: Iterable<T>, selector: (T) -> Long): Long? {
    var total = 0L
    for (item in items) {
        total = checkedAddOrNull(total, selector(item)) ?: return null
    }
    return total
}
