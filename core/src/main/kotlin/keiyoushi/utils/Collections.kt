package keiyoushi.utils

/**
 * Returns the first element that is an instances of specified type parameter T.
 * Replaces `filterIsInstance<T>().first()`; stops at the match.
 *
 * @throws [NoSuchElementException] if no such element is found.
 */
inline fun <reified T> Iterable<*>.firstInstance(): T = first { it is T } as T

/**
 * Returns the first element that is an instances of specified type parameter T, or `null` if element was not found.
 * Replaces `filterIsInstance<T>().firstOrNull()`; stops at the match.
 */
inline fun <reified T> Iterable<*>.firstInstanceOrNull(): T? = firstOrNull { it is T } as? T
