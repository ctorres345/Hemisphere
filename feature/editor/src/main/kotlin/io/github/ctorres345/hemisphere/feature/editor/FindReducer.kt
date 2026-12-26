package io.github.ctorres345.hemisphere.feature.editor

internal fun reduceFind(
    state: EditorUiState,
    result: FindResult,
): FindState? {
    val find = state.find
    return when (result) {
        is FindResult.Opened -> find ?: FindState(anchor = result.cursor)
        is FindResult.Typed -> find?.copy(query = result.query, searched = false)
        is FindResult.Found -> find?.found(result, state.document?.text)
        is FindResult.Moved -> find?.moved(result.by)
        FindResult.Closed -> null
    }
}

private fun FindState.found(
    result: FindResult.Found,
    text: String?,
): FindState {
    if (result.query != query || result.text != text) return this
    val starts = result.matches.starts
    val next = starts.binarySearch(anchor).let { if (it >= 0) it else -it - 1 }
    return copy(
        matches = result.matches,
        current = if (next < starts.size) next else 0,
        searched = true,
        jumps = if (result.jump && starts.isNotEmpty()) jumps + 1 else jumps,
    )
}

private fun FindState.moved(by: Int): FindState {
    if (matches.starts.isEmpty()) return this
    val next = (current + by).mod(matches.starts.size)
    return copy(current = next, anchor = matches.starts[next], jumps = jumps + 1)
}
