package com.iptvplayer.feature.multiview

/** One tile of the mosaic, in normalized 0..1 coordinates. */
data class MultiviewCell(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

/**
 * A mosaic layout. The presets cover what the big IPTV players offer (equal
 * splits, one large tile plus small ones, and 2x2/3x2/2x3/3x3 grids); the last
 * two are the "fully custom" end of the scale, up to nine simultaneous streams.
 */
enum class MultiviewLayout(
    val id: String,
    val label: String,
    val cells: List<MultiviewCell>,
) {
    Single("1x1", "1", listOf(mvCell(0f, 0f, 1f, 1f))),

    TwoHorizontal(
        "1x2",
        "1×2",
        listOf(
            mvCell(0f, 0f, 0.5f, 1f),
            mvCell(0.5f, 0f, 0.5f, 1f),
        ),
    ),

    TwoVertical(
        "2x1",
        "2×1",
        listOf(
            mvCell(0f, 0f, 1f, 0.5f),
            mvCell(0f, 0.5f, 1f, 0.5f),
        ),
    ),

    OnePlusTwo(
        "1+2",
        "1+2",
        listOf(
            mvCell(0f, 0f, 0.66f, 1f),
            mvCell(0.66f, 0f, 0.34f, 0.5f),
            mvCell(0.66f, 0.5f, 0.34f, 0.5f),
        ),
    ),

    OnePlusThree(
        "1+3",
        "1+3",
        listOf(
            mvCell(0f, 0f, 0.66f, 1f),
            mvCell(0.66f, 0f, 0.34f, 0.333f),
            mvCell(0.66f, 0.333f, 0.34f, 0.333f),
            mvCell(0.66f, 0.666f, 0.34f, 0.334f),
        ),
    ),

    Grid2x2(
        "2x2",
        "2×2",
        mvGrid(columns = 2, rows = 2),
    ),

    Grid3x2(
        "3x2",
        "3×2",
        mvGrid(columns = 3, rows = 2),
    ),

    Grid2x3(
        "2x3",
        "2×3",
        mvGrid(columns = 2, rows = 3),
    ),

    Grid3x3(
        "3x3",
        "3×3",
        mvGrid(columns = 3, rows = 3),
    ),
    ;

    val tileCount: Int get() = cells.size

    companion object {
        fun fromId(id: String?): MultiviewLayout =
            entries.firstOrNull { it.id == id } ?: Grid2x2
    }
}

private fun mvCell(x: Float, y: Float, width: Float, height: Float) =
    MultiviewCell(x, y, width, height)

private fun mvGrid(columns: Int, rows: Int): List<MultiviewCell> {
    val cells = ArrayList<MultiviewCell>(columns * rows)
    for (row in 0 until rows) {
        for (column in 0 until columns) {
            cells += MultiviewCell(
                x = column.toFloat() / columns,
                y = row.toFloat() / rows,
                width = 1f / columns,
                height = 1f / rows,
            )
        }
    }
    return cells
}
