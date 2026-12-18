package com.kljj04.snowsalt.analysis

import android.graphics.Bitmap
import android.graphics.Color

/** 격자 한 칸의 판정 결과. */
enum class SurfaceClass(val label: String, val argb: Int) {
    SPREAD("뿌림", 0xFFE53935.toInt()),        // 눈·얼음
    NO_NEED("안 뿌림", 0xFF43A047.toInt()),     // 건조·젖은 노면
    FORBIDDEN("뿌리면 안 됨", 0xFF757575.toInt()), // 잔디·흙·화단
}

/** 격자 한 칸(Bitmap)을 받아 판정하는 분류기. 나중에 티처블 머신 TFLite 모델로 바꿔 끼운다. */
fun interface TileClassifier {
    fun classify(tile: Bitmap): SurfaceClass
}

/**
 * 모델이 생기기 전까지 쓰는 임시 분류기.
 * 밝고 무채색이면 눈·얼음, 초록이 강하면 화단, 나머지는 노면으로 대충 본다.
 */
object FakeColorClassifier : TileClassifier {
    override fun classify(tile: Bitmap): SurfaceClass {
        val small = Bitmap.createScaledBitmap(tile, 16, 16, true)
        var r = 0L; var g = 0L; var b = 0L
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val p = small.getPixel(x, y)
            r += Color.red(p); g += Color.green(p); b += Color.blue(p)
        }
        if (small !== tile) small.recycle()
        val n = 16 * 16
        val ar = r / n; val ag = g / n; val ab = b / n
        val brightness = (ar + ag + ab) / 3
        val spread = maxOf(ar, ag, ab) - minOf(ar, ag, ab)
        return when {
            ag > ar + 15 && ag > ab + 15 -> SurfaceClass.FORBIDDEN
            brightness > 170 && spread < 40 -> SurfaceClass.SPREAD
            else -> SurfaceClass.NO_NEED
        }
    }
}

/** 사진을 rows × cols 격자로 잘라 칸마다 분류한다. 결과는 행 우선 순서. */
fun classifyGrid(
    photo: Bitmap,
    rows: Int,
    cols: Int,
    classifier: TileClassifier,
): List<SurfaceClass> {
    val cellW = photo.width / cols
    val cellH = photo.height / rows
    val result = ArrayList<SurfaceClass>(rows * cols)
    for (row in 0 until rows) for (col in 0 until cols) {
        val tile = Bitmap.createBitmap(photo, col * cellW, row * cellH, cellW, cellH)
        result += classifier.classify(tile)
        if (tile !== photo) tile.recycle()
    }
    return result
}
