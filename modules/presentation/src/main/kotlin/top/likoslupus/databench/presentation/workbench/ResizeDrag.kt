package top.likoslupus.databench.presentation.workbench

data class ResizeDrag(
    val startFraction: Double,
    val startPosition: Int,
    val span: Int,
    val direction: Double = 1.0,
) {

    fun fractionAt(position: Int): Double =
        startFraction + direction * (position - startPosition) / span.coerceAtLeast(1)

}
