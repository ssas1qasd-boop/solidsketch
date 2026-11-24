package com.solidsketchapp.app

/** M9 item 8: where the reference image's corners sit on its plane (u, v in mm): [size] mm wide, its height by the
 *  picture's shape, centred at (du, dv); strip order bottom-left, bottom-right, top-left, top-right. */
object RefImageRules {
    fun cornersUv(width: Int, height: Int, size: Double, du: Double, dv: Double): List<DoubleArray> {
        val w = size; val h = size * height / width
        return listOf(-w / 2 to -h / 2, w / 2 to -h / 2, -w / 2 to h / 2, w / 2 to h / 2).map { doubleArrayOf(du + it.first, dv + it.second) }
    }
}
