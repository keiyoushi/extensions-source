# stub

The extensions-lib API extensions compile against (libVersion 1.6), with the preview API on top: members and types
marked `@PreviewApi`, which apps add on their own schedule. Extensions use them through core's models and copies
(CONTRIBUTING.md, "Preview API"); whether an app has a member is detected per member.

`@PreviewApi(since = ...)` names where a member comes from:

| Marker | Origin |
|---|---|
| `1.7.0-pr1` | released in tachiyomix 1.7.0-pr1 |
| `tachiyomix 1.7` | agreed for tachiyomix 1.7, not released yet |
| `tachiyomix#N` | proposed in the open tachiyomix pull request N |
| `keiyoushi 1` | keiyoushi's own, first batch |

keiyoushi versions are batch labels for docs and apps; detection stays per member and libVersion stays 1.6. A keiyoushi
member is proposed to tachiyomix once proven, and its KDoc then names both.

## keiyoushi 1

| Member | Marker |
|---|---|
| `Page.backgroundMusicUrl` | `keiyoushi 1` |

## From tachiyomix

| Member | Marker |
|---|---|
| `Source.language`, `SManga` altTitles/banner/language/sexualContent/score/genres/readingMode, `SChapter` number/volume/scanlators/language/contentAccess/note, `SMangaUpdate` callback constructors | `1.7.0-pr1` |
| `HttpSource.getFullChapter` | `tachiyomix#17` |
| `ResolvableSource` | `tachiyomix#18` |
| `Source.getMigrations`, `Migration` | `tachiyomix#31` |
| `SMangaUpdate.related` | `tachiyomix#37` |
| `SManga.DROPPED`, `SManga.UPCOMING` | `tachiyomix#38` |
| `ImageDecoder` | `tachiyomix#39` |
| `SManga` rating/Rating, originalLanguage, externalLinks/ExternalLink, trackers/Tracker; `SChapter` thumbnail/Thumbnail (`SManga.score` deprecated for `rating`) | `tachiyomix 1.7` |
