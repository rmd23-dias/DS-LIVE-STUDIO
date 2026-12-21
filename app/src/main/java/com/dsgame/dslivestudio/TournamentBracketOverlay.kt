package com.dsgame.dslivestudio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Broadcast-only bracket overview. Match data is supplied by the tournament library. */
class TournamentBracketOverlay(context: Context) : View(context) {
    var visibleBracket = false
        set(value) { field = value; visibility = if (value) VISIBLE else GONE; invalidate() }
    var compact = false
        set(value) { field = value; invalidate() }
    var titleText = "DS GAME • TURNAMEN"
    /** Round data already contains resolved display names, never hardcoded 8-player slots. */
    var bracketRounds: List<List<String>> = emptyList()
    var champion = "FINAL BELUM"
    var runnerUp = "MENUNGGU FINAL"
    var thirdPlace = "MENUNGGU JUARA 3"
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private fun panel(c: Canvas, l: Float,t: Float,r: Float,b: Float,color:Int, radius:Float=8f) {
        p.color=color; c.drawRoundRect(RectF(l,t,r,b),radius,radius,p)
    }
    private fun label(c:Canvas,s:String,x:Float,y:Float,size:Float,color:Int,align:Paint.Align=Paint.Align.LEFT) {
        p.color=color;p.textSize=size;p.textAlign=align;c.drawText(s,x,y,p)
    }
    private fun fitLabel(c: Canvas, value: String, x: Float, y: Float, maxWidth: Float,
                          size: Float, minSize: Float, color: Int) {
        p.color = color
        p.textAlign = Paint.Align.LEFT
        var text = value
        p.textSize = size
        while (text.length > 2 && p.measureText(text) > maxWidth && p.textSize > minSize) {
            p.textSize -= 1f
        }
        while (text.length > 2 && p.measureText(text) > maxWidth) {
            text = text.dropLast(2) + "…"
        }
        c.drawText(text, x, y, p)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sx=width/1280f; val sy=height/720f
        val save=canvas.save();canvas.scale(sx,sy)
        panel(canvas,22f,24f,1258f,696f,0xD9091428.toInt(),18f)
        panel(canvas,36f,38f,1244f,48f,0xFF00B7FF.toInt(),4f)
        label(canvas,titleText.uppercase(),640f,96f,40f,Color.WHITE,Paint.Align.CENTER)
        val cyan=0xFF39D8FF.toInt(); val white=Color.WHITE
        val rounds=bracketRounds
        if(rounds.isEmpty()) {
            label(canvas,"BELUM ADA BAGAN TURNAMEN",640f,350f,25f,cyan,Paint.Align.CENTER)
        } else {
            val count=rounds.size.coerceAtMost(7)
            val colW=1160f/count
            val top=145f
            val rowsMax=20
            for(r in 0 until count) {
                val x=60f+r*colW
                val roundName=when {
                    r==count-1 -> "FINAL"
                    r==count-2 -> "SEMI FINAL"
                    else -> "BABAK ${r+1}"
                }
                label(canvas,roundName,x+colW/2,top,23f,cyan,Paint.Align.CENTER)
                val entries=rounds[r]
                val shown=entries.take(rowsMax)
                // Compact dense rounds while keeping every rendered match inside the column.
                val availableHeight = 370f
                val rowH=if(shown.isEmpty()) 34f else (availableHeight/shown.size).coerceIn(17f,50f)
                shown.forEachIndexed { i, text ->
                    val y=top+18f+i*rowH
                    panel(canvas,x,y,x+colW-8f,y+rowH-3f,
                        if(text.contains("→") && !text.endsWith("MENUNGGU")) 0xCC126047.toInt() else 0xCC123B65.toInt(),5f)
                    val fontSize = (rowH*0.58f).coerceIn(12f,29f)
                    fitLabel(canvas,text,x+9f,y+rowH*0.68f,colW-28f,fontSize,10f,white)
                }
                if(entries.size>rowsMax) {
                    label(canvas,"+ ${entries.size-rowsMax} LAGI",x+colW/2,top+18f+rowsMax*rowH+14f,16f,cyan,Paint.Align.CENTER)
                    label(canvas,"TAMPIL ${rowsMax}/${entries.size}",x+colW/2,top+18f+rowsMax*rowH+32f,12f,white,Paint.Align.CENTER)
                }
                if(entries.isEmpty()) label(canvas,"MENUNGGU",x+colW/2,top+65f,20f,white,Paint.Align.CENTER)
            }
        }
        panel(canvas,930f,575f,1210f,615f,0xEEB68118.toInt(),7f)
        label(canvas,"JUARA 1  ${champion}",1070f,601f,19f,white,Paint.Align.CENTER)
        panel(canvas,930f,620f,1210f,657f,0xCC8B2038.toInt(),7f)
        label(canvas,"JUARA 2  ${runnerUp}",1070f,646f,17f,white,Paint.Align.CENTER)
        label(canvas,"JUARA 3  ${thirdPlace}",640f,681f,18f,0xFF7CFFB5.toInt(),Paint.Align.CENTER)
        canvas.restoreToCount(save)
    }
}
