package keiyoushi.firestore

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Builds a query over the collections named [collectionId] directly under the parent, for [Firestore.runQuery] and [ListenTarget.query].
 *
 * ```kotlin
 * val query = structuredQuery("chapters") {
 *     where(and(eq("public", true), ge("number", 1)))
 *     orderBy("number", descending = true)
 * }
 * val chapters = firestore.runQuery(query, parent = "manga/$id")
 * ```
 */
fun structuredQuery(collectionId: String, block: StructuredQueryBuilder.() -> Unit = {}): StructuredQuery = StructuredQueryBuilder(CollectionSelector(collectionId)).apply(block).build()

/** A Firestore structured query, built with [structuredQuery]. */
@Serializable
class StructuredQuery internal constructor(
    private val select: Projection?,
    private val from: List<CollectionSelector>,
    private val where: QueryFilter?,
    private val orderBy: List<Order>?,
    private val offset: Int?,
    private val limit: Int?,
)

/**
 * A query filter, made with the [StructuredQueryBuilder] functions.
 *
 * Filter values are `String`, `Int`, `Long`, `Double`, `Boolean`, `null`, or a `List` of those.
 */
@Serializable
class QueryFilter internal constructor(
    private val fieldFilter: FieldFilter?,
    private val unaryFilter: UnaryFilter?,
    private val compositeFilter: CompositeFilter?,
)

/**
 * Receiver of [structuredQuery]'s block. Field paths are dot-separated; a segment with characters other than
 * letters, digits and `_`, or starting with a digit, must be quoted in backticks.
 */
class StructuredQueryBuilder internal constructor(private val from: CollectionSelector) {
    private var select: Projection? = null
    private var where: QueryFilter? = null
    private val orderBy = mutableListOf<Order>()
    private var offset: Int? = null
    private var limit: Int? = null

    /** Returns only [fields] (`__name__` alone for just the document names); every field when not called. */
    fun select(vararg fields: String) {
        select = Projection(fields.map(::FieldReference))
    }

    /** Keeps only documents matching [filter]; a later call replaces it. */
    fun where(filter: QueryFilter) {
        where = filter
    }

    /** Orders by [field], after the orderings of earlier calls. */
    fun orderBy(field: String, descending: Boolean = false) {
        orderBy += Order(FieldReference(field), if (descending) "DESCENDING" else "ASCENDING")
    }

    /** Skips the first [offset] results. */
    fun offset(offset: Int) {
        this.offset = offset
    }

    /** Returns at most [limit] results. */
    fun limit(limit: Int) {
        this.limit = limit
    }

    /** [field] equals [value]. */
    fun eq(field: String, value: Any?) = fieldFilter(field, "EQUAL", value)

    /** [field] doesn't equal [value]; documents without the field don't match. */
    fun ne(field: String, value: Any?) = fieldFilter(field, "NOT_EQUAL", value)

    /** [field] is less than [value]. */
    fun lt(field: String, value: Any?) = fieldFilter(field, "LESS_THAN", value)

    /** [field] is less than or equal to [value]. */
    fun le(field: String, value: Any?) = fieldFilter(field, "LESS_THAN_OR_EQUAL", value)

    /** [field] is greater than [value]. */
    fun gt(field: String, value: Any?) = fieldFilter(field, "GREATER_THAN", value)

    /** [field] is greater than or equal to [value]. */
    fun ge(field: String, value: Any?) = fieldFilter(field, "GREATER_THAN_OR_EQUAL", value)

    /** The array [field] contains [value]. */
    fun arrayContains(field: String, value: Any?) = fieldFilter(field, "ARRAY_CONTAINS", value)

    /** The array [field] contains at least one of [values]. */
    fun arrayContainsAny(field: String, values: List<Any?>) = fieldFilter(field, "ARRAY_CONTAINS_ANY", values)

    /** [field] equals one of [values]. */
    fun isIn(field: String, values: List<Any?>) = fieldFilter(field, "IN", values)

    /** [field] equals none of [values]; documents without the field don't match. */
    fun notIn(field: String, values: List<Any?>) = fieldFilter(field, "NOT_IN", values)

    /** [field] is null. */
    fun isNull(field: String) = unaryFilter(field, "IS_NULL")

    /** [field] is set and not null. */
    fun isNotNull(field: String) = unaryFilter(field, "IS_NOT_NULL")

    /** [field] is NaN. */
    fun isNaN(field: String) = unaryFilter(field, "IS_NAN")

    /** [field] is set and not NaN. */
    fun isNotNaN(field: String) = unaryFilter(field, "IS_NOT_NAN")

    /** Every one of [filters] matches. */
    fun and(vararg filters: QueryFilter) = compositeFilter("AND", filters)

    /** At least one of [filters] matches. */
    fun or(vararg filters: QueryFilter) = compositeFilter("OR", filters)

    private fun fieldFilter(field: String, op: String, value: Any?) = QueryFilter(fieldFilter = FieldFilter(FieldReference(field), op, firestoreValue(value)), unaryFilter = null, compositeFilter = null)

    private fun unaryFilter(field: String, op: String) = QueryFilter(fieldFilter = null, unaryFilter = UnaryFilter(op, FieldReference(field)), compositeFilter = null)

    private fun compositeFilter(op: String, filters: Array<out QueryFilter>) = QueryFilter(fieldFilter = null, unaryFilter = null, compositeFilter = CompositeFilter(op, filters.toList()))

    internal fun build() = StructuredQuery(select, listOf(from), where, orderBy.ifEmpty { null }, offset, limit)
}

@Serializable
internal class Projection(private val fields: List<FieldReference>)

@Serializable
internal class CollectionSelector(private val collectionId: String)

@Serializable
internal class FieldReference(private val fieldPath: String)

@Serializable
internal class Order(private val field: FieldReference, private val direction: String)

@Serializable
internal class FieldFilter(private val field: FieldReference, private val op: String, private val value: JsonObject)

@Serializable
internal class UnaryFilter(private val op: String, private val field: FieldReference)

@Serializable
internal class CompositeFilter(private val op: String, private val filters: List<QueryFilter>)

@Serializable
internal class RunQueryRequest(private val structuredQuery: StructuredQuery)
