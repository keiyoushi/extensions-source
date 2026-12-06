package keiyoushi.source.model

/** Whether library updates refresh a manga. See the lib's `UpdateStrategy`. */
enum class UpdateStrategy {
    ALWAYS_UPDATE,
    ONLY_FETCH_ONCE,
}
