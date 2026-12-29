package keiyoushi.firestore

import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.io.Reader

/** What [Firestore.listen] reads: one document, or the results of a query. */
class ListenTarget private constructor(
    private val documentPath: String? = null,
    private val parent: String = "",
    private val query: StructuredQuery? = null,
) {
    internal fun toAddTarget(database: String, targetId: Int) = AddTarget(
        targetId,
        query = query?.let { QueryTarget("$database/${documentsPath(parent)}", it) },
        documents = documentPath?.let { DocumentsTarget(listOf("$database/${documentsPath(it)}")) },
    )

    companion object {
        /** The document at [path]; a missing document reads as none. */
        fun document(path: String) = ListenTarget(documentPath = path)

        /**
         * The results of [query] over the collections under [parent].
         *
         * @param parent document whose subcollections are queried; the database root when empty.
         */
        fun query(parent: String, query: StructuredQuery) = ListenTarget(parent = parent, query = query)
    }
}

@Serializable
internal class ListenRequest(private val database: String, private val addTarget: AddTarget)

@Serializable
internal class AddTarget(
    private val targetId: Int,
    private val query: QueryTarget?,
    private val documents: DocumentsTarget?,
)

@Serializable
internal class QueryTarget(private val parent: String, private val structuredQuery: StructuredQuery)

@Serializable
internal class DocumentsTarget(private val documents: List<String>)

@Serializable
private class ListenEvent(
    val targetChange: TargetChange?,
    val documentChange: DocumentChange?,
)

@Serializable
private class TargetChange(
    val targetChangeType: String?,
    val targetIds: List<Int> = emptyList(),
    val cause: Status?,
)

@Serializable
private class Status(val code: Int = 0, val message: String = "")

@Serializable
private class DocumentChange(val document: DocumentDto)

/**
 * Reads the Listen backchannel: chunks of `<length>\n<JSON>`, the length in UTF-16 units, until every one of
 * [targetIds] is CURRENT.
 */
internal fun readListenStream(reader: Reader, targetIds: Iterable<Int>): List<FirestoreDocument> {
    val pending = targetIds.toMutableSet()
    val documents = mutableListOf<FirestoreDocument>()
    while (pending.isNotEmpty()) {
        val length = buildString {
            while (true) {
                val char = reader.read()
                if (char == -1 || char == '\n'.code) break
                append(char.toChar())
            }
        }.toIntOrNull() ?: throw IOException(STREAM_CLOSED)
        val chunk = CharArray(length)
        var read = 0
        while (read < length) {
            val count = reader.read(chunk, read, length - read)
            if (count == -1) throw IOException(STREAM_CLOSED)
            read += count
        }
        // [[<index>,[<event or "noop">]],...]
        for (event in chunk.concatToString().parseAs<List<JsonArray>>().flatMap { it[1] as JsonArray }) {
            if (event !is JsonObject) continue
            val change = event.parseAs<ListenEvent>()
            change.documentChange?.let { documents += it.document.toDocument() }
            val targetChange = change.targetChange ?: continue
            when (targetChange.targetChangeType) {
                "CURRENT" -> pending -= targetChange.targetIds.toSet()
                "REMOVE" -> {
                    val cause = targetChange.cause
                    throw FirestoreException(cause?.let { GRPC_STATUS.getOrNull(it.code) } ?: "UNKNOWN", cause?.message.orEmpty())
                }
            }
        }
    }
    return documents
}

private const val STREAM_CLOSED = "Firestore closed the Listen channel before every target was current"

// google.rpc.Code names, indexed by code
private val GRPC_STATUS = listOf(
    "OK", "CANCELLED", "UNKNOWN", "INVALID_ARGUMENT", "DEADLINE_EXCEEDED", "NOT_FOUND", "ALREADY_EXISTS", "PERMISSION_DENIED",
    "RESOURCE_EXHAUSTED", "FAILED_PRECONDITION", "ABORTED", "OUT_OF_RANGE", "UNIMPLEMENTED", "INTERNAL", "UNAVAILABLE", "DATA_LOSS",
    "UNAUTHENTICATED",
)
