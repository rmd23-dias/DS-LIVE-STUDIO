package com.dsgame.dslivestudio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

class SceneGraphicsView(context: Context) : View(context) {
    var scene: String = "MULAI"
        set(value) { field = value; invalidate() }
    var headline: String = "DS GAME"
        set(value) { field = value; invalidate() }
    var subtitle: String = "SIARAN SEGERA DIMULAI"
        set(value) { field = value; invalidate() }
    var teamA: String = "PLAYER 1"
        set(value) { field = value; invalidate() }
    var teamB: String = "PLAYER 2"
        set(value) { field = value; invalidate() }
    var scoreA: Int = 0
        set(value) { field = value.coerceIn(0, 99); invalidate() }
    var scoreB: Int = 0
        set(value) { field = value.coerceIn(0, 99); invalidate() }
    var playerAImage: Bitmap? = null
        set(value) { field = value; invalidate() }
    var playerBImage: Bitmap? = null
        set(value) { field = value; invalidate() }
    var podiumFirst: String = "JUARA 1"
        set(value) { field = value; invalidate() }
    var podiumSecond: String = "JUARA 2"
        set(value) { field = value; invalidate() }
    var podiumThird: String = "JUARA 3"
        set(value) { field = value; invalidate() }
    var podiumFirstImage: Bitmap? = null
        set(value) { field = value; invalidate() }
    var podiumSecondImage: Bitmap? = null
        set(value) { field = value; invalidate() }
    var podiumThirdImage: Bitmap? = null
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private val white = Color.WHITE
    private val blue = Color.rgb(0, 112, 255)
    private val cyan = Color.rgb(0, 210, 255)
    private val red = Color.rgb(235, 45, 65)
    private val dark = Color.rgb(5, 12, 28)

    private fun panel(c: Canvas, rect: RectF, color: Int, radius: Float = 12f) {
        paint.color = color
        c.drawRoundRect(rect, radius, radius, paint)
    }
    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = white, align: Paint.Align = Paint.Align.LEFT) {
        paint.color = color
        paint.textSize = size
        paint.textAlign = align
        paint.setShadowLayer(2f, 1f, 2f, Color.BLACK)
        c.drawText(value, x, y, paint)
        paint.clearShadowLayer()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 2f || h < 2f) return
        val sx = w / 1280f
        val sy = h / 720f
        val save = canvas.save()
        canvas.scale(sx, sy)
        when (scene) {
            "HOST" -> {
                panel(canvas, RectF(35f, 565f, 610f, 685f), 0xE6001028.toInt(), 18f)
                text(canvas, "DS GAME • LIVE HOST", 65f, 615f, 30f, cyan)
                text(canvas, headline.uppercase().take(34), 65f, 655f, 25f, white)
            }
            "ARENA" -> {
                panel(canvas, RectF(35f, 625f, 560f, 690f), 0xE6001028.toInt(), 14f)
                text(canvas, "DS GAME • ARENA MATCH", 65f, 666f, 27f, cyan)
            }
            "VS" -> {
                panel(canvas, RectF(100f, 120f, 1180f, 600f), 0xE9001028.toInt(), 28f)
                panel(canvas, RectF(130f, 150f, 565f, 555f), 0xCC063B83.toInt(), 20f)
                panel(canvas, RectF(715f, 150f, 1150f, 555f), 0xCC8A1728.toInt(), 20f)
                playerAImage?.let { canvas.drawBitmap(it, null, RectF(210f, 180f, 485f, 420f), paint) }
                playerBImage?.let { canvas.drawBitmap(it, null, RectF(795f, 180f, 1070f, 420f), paint) }
                text(canvas, teamA.uppercase().take(20), 347f, 480f, 32f, white, Paint.Align.CENTER)
                text(canvas, "VS", 640f, 365f, 78f, 0xFFFFD45A.toInt(), Paint.Align.CENTER)
                text(canvas, teamB.uppercase().take(20), 932f, 480f, 32f, white, Paint.Align.CENTER)
                text(canvas, headline.uppercase().take(35), 640f, 535f, 22f, cyan, Paint.Align.CENTER)
            }
            "MULAI" -> {
                panel(canvas, RectF(250f, 48f, 1030f, 168f), 0xD9001028.toInt(), 20f)
                panel(canvas, RectF(278f, 65f, 1002f, 74f), blue, 5f)
                text(canvas, headline.uppercase(), 640f, 112f, 38f, cyan, Paint.Align.CENTER)
                text(canvas, subtitle.uppercase(), 640f, 148f, 24f, white, Paint.Align.CENTER)
                panel(canvas, RectF(420f, 635f, 860f, 690f), 0xD9001028.toInt(), 14f)
                text(canvas, "DS GAME  •  LIVE BROADCAST", 640f, 671f, 22f, white, Paint.Align.CENTER)
            }
            "MATCH" -> {
                panel(canvas, RectF(250f, 8f, 1030f, 112f), 0xE6001028.toInt(), 18f)
                panel(canvas, RectF(270f, 20f, 365f, 58f), red, 9f)
                text(canvas, "● LIVE", 317f, 46f, 21f, white, Paint.Align.CENTER)
                text(canvas, teamA.uppercase().take(18), 400f, 48f, 25f, white)
                text(canvas, "$scoreA  -  $scoreB", 640f, 94f, 40f, cyan, Paint.Align.CENTER)
                text(canvas, teamB.uppercase().take(18), 880f, 48f, 25f, white, Paint.Align.RIGHT)
                panel(canvas, RectF(350f, 635f, 930f, 690f), 0xD9001028.toInt(), 12f)
                text(canvas, "MATCH BERLANGSUNG  •  DS GAME", 640f, 670f, 23f, white, Paint.Align.CENTER)
            }
            "ISTIRAHAT" -> {
                panel(canvas, RectF(260f, 230f, 1020f, 485f), 0xE6001028.toInt(), 24f)
                panel(canvas, RectF(470f, 258f, 810f, 270f), blue, 6f)
                text(canvas, "ISTIRAHAT", 640f, 350f, 58f, cyan, Paint.Align.CENTER)
                text(canvas, subtitle.uppercase(), 640f, 405f, 27f, white, Paint.Align.CENTER)
                text(canvas, "DS GAME  •  LIVE AKAN SEGERA KEMBALI", 640f, 455f, 20f, white, Paint.Align.CENTER)
            }
            "PODIUM" -> {
                panel(canvas, RectF(100f, 65f, 1180f, 655f), 0xF0001028.toInt(), 30f)
                panel(canvas, RectF(150f, 95f, 1130f, 112f), blue, 7f)
                text(canvas, "DS GAME • PEMENANG TURNAMEN", 640f, 165f, 43f, cyan, Paint.Align.CENTER)
                text(canvas, headline.uppercase().take(48), 640f, 205f, 22f, white, Paint.Align.CENTER)
                val gold = 0xFFFFD45A.toInt()
                val silver = 0xFFC9D3E0.toInt()
                val bronze = 0xFFCD8B55.toInt()
                panel(canvas, RectF(430f, 275f, 850f, 585f), 0xCC59420A.toInt(), 24f)
                panel(canvas, RectF(135f, 350f, 465f, 585f), 0xCC26364D.toInt(), 22f)
                panel(canvas, RectF(815f, 385f, 1145f, 585f), 0xCC57351F.toInt(), 22f)
                text(canvas, "1", 640f, 355f, 88f, gold, Paint.Align.CENTER)
                text(canvas, "JUARA 1", 640f, 405f, 30f, gold, Paint.Align.CENTER)
                podiumFirstImage?.let { canvas.drawBitmap(it, null, RectF(535f, 420f, 745f, 520f), paint) }
                text(canvas, podiumFirst.uppercase().take(22), 640f, 555f, 27f, white, Paint.Align.CENTER)
                text(canvas, "2", 300f, 420f, 68f, silver, Paint.Align.CENTER)
                text(canvas, "JUARA 2", 300f, 465f, 25f, silver, Paint.Align.CENTER)
                podiumSecondImage?.let { canvas.drawBitmap(it, null, RectF(220f, 475f, 380f, 535f), paint) }
                text(canvas, podiumSecond.uppercase().take(20), 300f, 565f, 22f, white, Paint.Align.CENTER)
                text(canvas, "3", 980f, 450f, 62f, bronze, Paint.Align.CENTER)
                text(canvas, "JUARA 3", 980f, 490f, 25f, bronze, Paint.Align.CENTER)
                podiumThirdImage?.let { canvas.drawBitmap(it, null, RectF(900f, 500f, 1060f, 555f), paint) }
                text(canvas, podiumThird.uppercase().take(20), 980f, 580f, 22f, white, Paint.Align.CENTER)
                text(canvas, "TERIMA KASIH • DS GAME TOURNAMENT", 640f, 625f, 21f, cyan, Paint.Align.CENTER)
            }
            "HASIL" -> {
                panel(canvas, RectF(160f, 105f, 1120f, 615f), 0xF0001028.toInt(), 28f)
                text(canvas, "FULL TIME  •  HASIL PERTANDINGAN", 640f, 175f, 36f, cyan, Paint.Align.CENTER)
                val aWon = scoreA > scoreB
                val bWon = scoreB > scoreA
                val tie = scoreA == scoreB
                val gold = 0xFFFFD45A.toInt()
                val winnerColor = 0xFF16D98A.toInt()
                panel(canvas, RectF(245f, 220f, 510f, 485f), if (aWon) 0xCC075A46.toInt() else 0xCC063B83.toInt(), 22f)
                panel(canvas, RectF(770f, 220f, 1035f, 485f), if (bWon) 0xCC075A46.toInt() else 0xCC8A1728.toInt(), 22f)
                playerAImage?.let { canvas.drawBitmap(it, null, RectF(300f, 238f, 455f, 370f), paint) }
                playerBImage?.let { canvas.drawBitmap(it, null, RectF(825f, 238f, 980f, 370f), paint) }
                text(canvas, teamA.uppercase().take(18), 377f, 410f, 27f, white, Paint.Align.CENTER)
                text(canvas, teamB.uppercase().take(18), 902f, 410f, 27f, white, Paint.Align.CENTER)
                if (aWon) text(canvas, "PEMENANG", 377f, 455f, 22f, gold, Paint.Align.CENTER)
                if (bWon) text(canvas, "PEMENANG", 902f, 455f, 22f, gold, Paint.Align.CENTER)
                text(canvas, "$scoreA  -  $scoreB", 640f, 365f, 58f, cyan, Paint.Align.CENTER)
                text(canvas, "VS", 640f, 415f, 24f, white, Paint.Align.CENTER)
                val winner = when { aWon -> teamA; bWon -> teamB; else -> "HASIL SERI" }
                text(canvas, if (tie) "PERTANDINGAN SERI" else "JUARA: ${winner.uppercase().take(22)}", 640f, 535f, 34f, if (tie) white else winnerColor, Paint.Align.CENTER)
                text(canvas, subtitle.uppercase().take(55), 640f, 575f, 20f, white, Paint.Align.CENTER)
            }
        }
        canvas.restoreToCount(save)
    }
}
