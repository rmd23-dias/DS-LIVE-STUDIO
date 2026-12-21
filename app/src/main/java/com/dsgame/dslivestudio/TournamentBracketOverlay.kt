package com.dsgame.dslivestudio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Broadcast-only bracket graphic. The studio controls remain outside this View. */
class TournamentBracketOverlay(context: Context) : View(context) {
    var visibleBracket = false
        set(value) { field = value; visibility = if (value) VISIBLE else GONE; invalidate() }
    var compact = false
        set(value) { field = value; invalidate() }
    var titleText = "DS GAME • TURNAMEN"
    var players = arrayOf("PLAYER 1","PLAYER 2","PLAYER 3","PLAYER 4","PLAYER 5","PLAYER 6","PLAYER 7","PLAYER 8")
    var quarterWinners = arrayOf("P1","P3","P5","P7")
    var semifinalWinners = arrayOf("P1","P5")
    var champion = "JUARA 1"
    var runnerUp = "MENUNGGU FINAL"
    var thirdPlace = "MENUNGGU JUARA 3"
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private fun panel(c: Canvas, l: Float,t: Float,r: Float,b: Float,color:Int, radius:Float=8f) {
        p.color=color; c.drawRoundRect(RectF(l,t,r,b),radius,radius,p)
    }
    private fun label(c:Canvas,s:String,x:Float,y:Float,size:Float,color:Int,align:Paint.Align=Paint.Align.LEFT) {
        p.color=color;p.textSize=size;p.textAlign=align;c.drawText(s.take(22),x,y,p)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sx=width/1280f; val sy=height/720f
        val save=canvas.save();canvas.scale(sx,sy)
        panel(canvas,22f,24f,1258f,696f,0xD9091428.toInt(),18f)
        panel(canvas,36f,38f,1244f,48f,0xFF00B7FF.toInt(),4f)
        label(canvas,titleText.uppercase(),640f,91f,28f,Color.WHITE,Paint.Align.CENTER)
        val cyan=0xFF39D8FF.toInt();val white=Color.WHITE
        val boxW=210f;val boxH=48f
        val x1=58f;val x2=350f;val x3=650f;val x4=950f
        val yQ=floatArrayOf(145f,215f,355f,425f)
        for(i in 0..3){
            for(j in 0..1){
                val y=yQ[i]+j*25f
                panel(canvas,x1,y,x1+boxW,y+boxH,0xCC123B65.toInt(),7f)
                label(canvas,players[i*2+j],x1+12f,y+30f,19f,white)
            }
            panel(canvas,x2,yQ[i]+18f,x2+boxW,yQ[i]+18f+boxH,0xCC073D7A.toInt(),7f)
            label(canvas,quarterWinners[i],x2+12f,yQ[i]+48f,20f,cyan)
        }
        label(canvas,"QUARTER FINAL",x1+boxW/2,128f,17f,cyan,Paint.Align.CENTER)
        label(canvas,"SEMI FINAL",x2+boxW/2,128f,17f,cyan,Paint.Align.CENTER)
        for(i in 0..1){
            val y=240f+i*190f
            panel(canvas,x3,y,x3+boxW,y+boxH,0xCC8B2038.toInt(),7f)
            label(canvas,semifinalWinners[i],x3+12f,y+30f,20f,white)
        }
        label(canvas,"FINAL",x3+boxW/2,205f,17f,cyan,Paint.Align.CENTER)
        panel(canvas,x4,315f,x4+boxW,385f,0xEEB68118.toInt(),9f)
        label(canvas,champion.uppercase(),x4+boxW/2,343f,19f,white,Paint.Align.CENTER)
        label(canvas,"JUARA 1",x4+boxW/2,369f,15f,0xFFFFD45A.toInt(),Paint.Align.CENTER)
        panel(canvas,950f,410f,1160f,452f,0xCC8B2038.toInt(),7f)
        label(canvas,"JUARA 2",1055f,430f,14f,cyan,Paint.Align.CENTER)
        label(canvas,runnerUp,1055f,447f,13f,white,Paint.Align.CENTER)
        panel(canvas,950f,465f,1160f,507f,0xCC126047.toInt(),7f)
        label(canvas,"JUARA 3",1055f,485f,14f,0xFF7CFFB5.toInt(),Paint.Align.CENTER)
        label(canvas,thirdPlace,1055f,502f,13f,white,Paint.Align.CENTER)
        p.color=cyan;p.strokeWidth=4f;p.style=Paint.Style.STROKE
        canvas.drawLine(x1+boxW,190f,x2,260f,p);canvas.drawLine(x1+boxW,260f,x2,260f,p)
        canvas.drawLine(x2+boxW,260f,x3,265f,p);canvas.drawLine(x3+boxW,265f,x4,350f,p)
        p.style=Paint.Style.FILL
        label(canvas,"EDIT DATA DI DS TOURNAMENT • GRAFIK SIARAN SAJA",640f,655f,17f,0xFFBBD9F5.toInt(),Paint.Align.CENTER)
        canvas.restoreToCount(save)
    }
}
