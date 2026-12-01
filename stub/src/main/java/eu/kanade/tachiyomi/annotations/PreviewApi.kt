package eu.kanade.tachiyomi.annotations

/**
 * Marks a preview member or type: new API that apps implement on their own schedule.
 *
 * An app without a preview member doesn't have it at all: a direct use fails there with [NoSuchMethodError] or
 * [NoClassDefFoundError]. An extension therefore uses a preview member only through a guard that checks once whether
 * the app has it and otherwise falls back to the member's absent value; keiyoushi's core provides that guard. The
 * absent values:
 * * a setter or `Unit` function does nothing;
 * * a getter or function with a nullable type gives `null`, with a `List`, `Set` or `Map` type an empty one, with
 *   a `Boolean` or number type `false` or `0`, and with a non-null `String`, enum or sealed type the value named by
 *   [absent];
 * * a preview constructor falls back to the existing constructor matching its leading parameters, the extra
 *   arguments dropped;
 * * a function of a preview service the app lacks entirely (like `ImageDecoder`) throws the exception its
 *   documentation names, [java.io.IOException] for `ImageDecoder.decode`;
 * * an open method the extension overrides is never called;
 * * a preview value type (enum, data class, sealed type) has no class on such an app, so the guard holds the value
 *   in its own type;
 * * a preview interface, and a source implementing it, takes effect only on apps that have the interface.
 *
 * Each member's documentation states its absent value.
 *
 * An app supports a preview member by declaring it with the same name and JVM signature. An app that declares a
 * preview member presents its value to the user; sources may then leave that value out of other text, such as
 * the description.
 *
 * The annotation is kept in the class files, on the class, constructor, function, property accessor or constant
 * itself.
 *
 * @property since where the member comes from: the tachiyomix release it shipped in (`"1.7.0-pr1"`), the tachiyomix
 * version it is agreed for (`"tachiyomix 1.7"`), the open tachiyomix pull request that proposes it (`"tachiyomix#39"`),
 * or keiyoushi's own batch (`"keiyoushi 1"`). A batch label is for documentation and apps; whether an app has a member
 * is still checked per member.
 * @property absent for a getter with a non-null `String` type, the literal it gives on an app without it; for a
 * getter with a non-null enum type, the name of the constant it gives; for a getter with a non-null sealed type, the
 * simple name of the `object` case it gives (e.g. `"Open"` for `SChapter.ContentAccess.Open`). Unused on other
 * members.
 */
@Retention(AnnotationRetention.BINARY)
@MustBeDocumented
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.FIELD,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.PROPERTY_SETTER,
)
annotation class PreviewApi(val since: String, val absent: String = "")
