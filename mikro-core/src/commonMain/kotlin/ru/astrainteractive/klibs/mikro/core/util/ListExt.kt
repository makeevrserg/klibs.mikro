package ru.astrainteractive.klibs.mikro.core.util

/**
 * Returns the element adjacent to [current] in this list, wrapping around the ends.
 *
 * @param backwards when `true`, steps toward the start of the list instead of the end
 * @return `null` if this list is empty, [first] if [current] is not present, or the wrapped neighbor
 */
fun <T> List<T>.nextAfter(current: T, backwards: Boolean = false): T? {
    if (isEmpty()) return null
    val index = indexOf(current)
    if (index == -1) return first()
    val step = if (backwards) -1 else 1
    return this[(index + step).mod(size)]
}
