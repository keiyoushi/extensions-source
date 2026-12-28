package eu.kanade.tachiyomi.extension.id.holotoon

import keiyoushi.utils.parseAs
import keiyoushi.utils.readLongBigEndian
import keiyoushi.utils.runWebView
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonString

internal fun proofOfWork(seed: String, difficulty: Int): String = generateSequence(0L) { it + 1 }
    .first { nonce -> "$seed$nonce".sha256().readLongBigEndian(0).countLeadingZeroBits() >= difficulty }
    .toString()

internal suspend fun readPuzzle(puzzle: Puzzle, baseUrl: String): String = runWebView {
    onPageFinished {
        evaluateJs(
            $$"""
                (({ html, css, mark, prop }) => {
                    document.body.innerHTML = `<style>${css}</style>${html}`;
                    const answer = [];
                    for (const element of document.querySelectorAll(`[data-${mark}]`)) {
                        answer[element.getAttribute(`data-${mark}`)] = getComputedStyle(element).getPropertyValue(`--${prop}`).trim();
                    }
                    return answer.join('.');
                })($${puzzle.toJsonString()})
            """.trimIndent(),
        ) { resolve(it.parseAs<String>()) }
    }
    loadData(baseUrl, "<body></body>")
}
