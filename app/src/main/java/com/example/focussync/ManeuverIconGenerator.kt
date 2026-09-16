package com.example.focussync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import java.io.File
import java.io.FileOutputStream

object ManeuverIconGenerator {
    private const val SIZE = 100

    fun generateIcons(context: Context): List<Pair<String, File>> {
        val cacheDir = context.cacheDir
        val icons = mutableListOf<Pair<String, File>>()

        val maneuvers = listOf(
            "Вперед" to { canvas: Canvas, paint: Paint -> drawArrowStraight(canvas, paint) },
            "Направо" to { canvas: Canvas, paint: Paint -> drawArrowRight(canvas, paint) },
            "Налево" to { canvas: Canvas, paint: Paint -> drawArrowLeft(canvas, paint) },
            "Правее" to { canvas: Canvas, paint: Paint -> drawArrowSlightRight(canvas, paint) },
            "Левее" to { canvas: Canvas, paint: Paint -> drawArrowSlightLeft(canvas, paint) },
            "Разворот" to { canvas: Canvas, paint: Paint -> drawArrowUTurn(canvas, paint) },
            "Съезд" to { canvas: Canvas, paint: Paint -> drawArrowSlightRight(canvas, paint) },
            "Круговое" to { canvas: Canvas, paint: Paint -> drawArrowCircle(canvas, paint) }
        )

        val uniqueManeuvers = maneuvers.distinctBy { it.first }

        for ((name, drawAction) in uniqueManeuvers) {
            val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)

            val paint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 10f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                isAntiAlias = true
            }

            drawAction(canvas, paint)

            val file = File(cacheDir, "icon_${name}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            icons.add(name to file)
        }

        return icons
    }

    private fun drawArrowStraight(canvas: Canvas, paint: Paint) {
        val path = Path()
        path.moveTo(50f, 90f)
        path.lineTo(50f, 10f)
        path.moveTo(20f, 40f)
        path.lineTo(50f, 10f)
        path.lineTo(80f, 40f)
        canvas.drawPath(path, paint)
    }

    private fun drawArrowRight(canvas: Canvas, paint: Paint) {
        val path = Path()
        path.moveTo(10f, 90f)
        path.lineTo(10f, 50f)
        path.lineTo(90f, 50f)
        path.moveTo(60f, 20f)
        path.lineTo(90f, 50f)
        path.lineTo(60f, 80f)
        canvas.drawPath(path, paint)
    }

    private fun drawArrowLeft(canvas: Canvas, paint: Paint) {
        val path = Path()
        path.moveTo(90f, 90f)
        path.lineTo(90f, 50f)
        path.lineTo(10f, 50f)
        path.moveTo(40f, 20f)
        path.lineTo(10f, 50f)
        path.lineTo(40f, 80f)
        canvas.drawPath(path, paint)
    }

    private fun drawArrowSlightRight(canvas: Canvas, paint: Paint) {
        val path = Path()
        path.moveTo(20f, 90f)
        path.lineTo(40f, 60f)
        path.lineTo(80f, 20f)
        path.moveTo(50f, 20f)
        path.lineTo(80f, 20f)
        path.lineTo(80f, 50f)
        canvas.drawPath(path, paint)
    }

    private fun drawArrowSlightLeft(canvas: Canvas, paint: Paint) {
        val path = Path()
        path.moveTo(80f, 90f)
        path.lineTo(60f, 60f)
        path.lineTo(20f, 20f)
        path.moveTo(50f, 20f)
        path.lineTo(20f, 20f)
        path.lineTo(20f, 50f)
        canvas.drawPath(path, paint)
    }

    private fun drawArrowUTurn(canvas: Canvas, paint: Paint) {
        val path = Path()
        path.moveTo(80f, 90f)
        path.lineTo(80f, 40f)
        path.addArc(20f, 10f, 80f, 70f, 0f, -180f)
        path.moveTo(20f, 40f)
        path.lineTo(20f, 90f)
        path.moveTo(5f, 70f)
        path.lineTo(20f, 90f)
        path.lineTo(35f, 70f)
        canvas.drawPath(path, paint)
    }

    private fun drawArrowCircle(canvas: Canvas, paint: Paint) {
        canvas.drawCircle(50f, 50f, 30f, paint)
    }
}
