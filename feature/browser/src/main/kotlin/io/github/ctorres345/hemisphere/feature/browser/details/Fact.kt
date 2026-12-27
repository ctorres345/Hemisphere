package io.github.ctorres345.hemisphere.feature.browser.details

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.placeText

/** One line of the details: what it is, and its [value] in words, with a [note] below it if any. */
internal data class Fact(
    @StringRes val label: Int,
    val value: String,
    val note: String? = null,
)

/** The lines that are known by now, from top to bottom. */
@Composable
internal fun factsOf(
    details: Details,
    volumes: List<Volume>,
): List<Fact> {
    val single = details.items.singleOrNull()
    // Search results can come from several folders, of which none is named. Looked up once: there can be very many.
    val folder =
        remember(details.items) {
            val first = details.items.first().folder
            first.takeIf { details.items.all { it.folder === first || it.folder.key == first.key } }
        }
    return buildList {
        single?.let { add(Fact(R.string.details_name, it.entry.name)) }
        folder?.let { add(Fact(R.string.details_place, it.placeText(volumes))) }
        single?.let { add(Fact(R.string.details_type, it.entry.typeText())) }
        details.file
            ?.entry
            ?.size
            ?.let { add(Fact(R.string.details_size, sizeText(it), exactSizeText(it))) }
        addAll(totalFacts(details))
        addAll(details.facts?.let { insideFacts(it) }.orEmpty())
        single
            ?.entry
            ?.modified
            ?.dateAndTimeText()
            ?.let { add(Fact(R.string.details_modified, it)) }
    }
}

@Composable
private fun totalFacts(details: Details): List<Fact> {
    val total = details.total ?: return emptyList()
    val exact = exactSizeText(total.bytes)
    val private = if (total.leavesOutPrivate) stringResource(R.string.details_private_left_out) else null
    val unread = if (total.leavesOutUnread) stringResource(R.string.details_unread_left_out) else null
    val note = listOfNotNull(exact, private, unread).joinToString("\n").ifEmpty { null }
    return listOf(
        Fact(R.string.details_size, sizeText(total.bytes), note),
        Fact(R.string.details_contains, total.containsText()),
    )
}

@Composable
private fun insideFacts(facts: FileFacts): List<Fact> =
    when (facts) {
        is FileFacts.Picture -> {
            listOf(Fact(R.string.details_pixels, pixelsText(facts.width, facts.height)))
        }

        is FileFacts.Video -> {
            val (width, height) = facts.width to facts.height
            val pixels = if (width != null && height != null) pixelsText(width, height) else null
            listOfNotNull(
                pixels?.let { Fact(R.string.details_pixels, it) },
                facts.length?.let { Fact(R.string.details_length, it.text()) },
            )
        }

        is FileFacts.App -> {
            listOfNotNull(
                Fact(R.string.details_app, facts.name),
                facts.version?.let { Fact(R.string.details_version, it) },
            )
        }
    }

@Composable
private fun pixelsText(
    width: Int,
    height: Int,
) = stringResource(R.string.details_pixels_value, width, height)
