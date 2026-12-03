package com.warraq.scanner.data

import com.warraq.scanner.core.PageFilter
import com.warraq.scanner.core.Placement
import com.warraq.scanner.core.Quad
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** A signature placed on a page. [image] is a PNG owned by the draft. */
data class Stamp(val id: String = newId(), val image: String, val placement: Placement)

/** Text burned into the rendered page and exported PDF. Position and size are normalized. */
data class TextOverlay(
    val id: String = newId(),
    val text: String,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val size: Float = 0.055f,
    val color: Int = android.graphics.Color.BLACK,
)

/** A page is the untouched source photo plus the edits applied at render time. */
data class DraftPage(
    val id: String = newId(),
    val source: String,
    val quad: Quad = Quad.FULL,
    val rotation: Int = 0,
    val filter: PageFilter = PageFilter.NATURAL,
    val stamps: List<Stamp> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
)

data class Draft(
    val name: String = "",
    val folder: String = "",
    val pages: List<DraftPage> = emptyList(),
)
