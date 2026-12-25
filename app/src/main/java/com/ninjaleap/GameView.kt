package com.ninjaleap

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*
import kotlin.random.Random

private const val GROUND = 280f
private const val LEVELS = 5

enum class Kind(val h: Float, val hp: Int, val speed: Float, val points: Int) {
    CHICK(42f, 1, 60f, 50), CHAMELEON(50f, 2, 40f, 80), SHADOW(46f, 2, 30f, 120), LION(112f, 12, 55f, 500)
}
class Enemy(var x: Float, val min: Float, val max: Float, val kind: Kind) {
    var hp = kind.hp
    var dir = -1f
    var flash = 0f
    var y = GROUND
    var vy = 0f
    var timer = 1.5f
    var charge = 0f
    var tired = 0f
}
class Star(var x: Float, val y: Float, val vx: Float, var life: Float = 3f)
class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val color: Int)
enum class State { MENU, PLAY, PAUSE, WON, LOST }

class GameView(context: Context) : View(context) {
    val sound = Sound(context)
    private val prefs = context.getSharedPreferences("save", 0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var state = State.MENU
    private var level = prefs.getInt("level", 1)
    private var w = 640f
    private var s = 1f
    private var last = 0L

    private val ground = mutableListOf<Pair<Float, Float>>()
    private val spikes = mutableListOf<Float>()
    private val enemies = mutableListOf<Enemy>()
    private val coins = mutableListOf<PointF>()
    private val stars = mutableListOf<Star>()
    private val fx = mutableListOf<Particle>()
    private var end = 0f
    private fun img(id: Int) = BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
    private val backs by lazy { intArrayOf(R.drawable.bg1, R.drawable.bg2, R.drawable.bg3, R.drawable.bg4, R.drawable.bg5).map { img(it) } }
    private val hero by lazy { img(R.drawable.hero) }
    private val sprites by lazy { intArrayOf(R.drawable.chick, R.drawable.cham, R.drawable.shadow, R.drawable.lion).map { img(it) } }

    private var x = 60f
    private var y = GROUND
    private var vy = 0f
    private var face = 1f
    private var jumps = 0
    private var hp = 5
    private var score = 0
    private var coinCount = 0
    private var attack = 0f
    private var safe = 0f
    private var shake = 0f
    private var time = 0f
    private var left = false
    private var right = false

    fun resume() { last = 0L; sound.resume(); invalidate() }
    fun pause() { if (state == State.PLAY) state = State.PAUSE; left = false; right = false; sound.pause() }

    private fun load() {
        ground.clear(); spikes.clear(); enemies.clear(); coins.clear(); stars.clear(); fx.clear()
        val r = Random(level * 77)
        var gx = 0f
        for (i in 0 until 6 + level * 2) {
            val len = if (i == 0) 420f else 260f + r.nextInt(180)
            ground.add(gx to gx + len)
            if (i > 0) {
                if (r.nextBoolean()) spikes.add(gx + 70f)
                if (r.nextInt(6) < level + 1) {
                    // كل مرحلة تضيف نوعاً جديداً من الأعداء
                    val kind = Kind.values()[r.nextInt(min(level, 3))]
                    enemies.add(Enemy(gx + len - 60, gx + 130, gx + len - 30, kind))
                }
                for (k in 0..2) coins.add(PointF(gx + 100 + k * 30, GROUND - 80))
            }
            gx += len + 60 + level * 8
        }
        val start = gx
        ground.add(start to start + 600)
        if (level == LEVELS) enemies.add(Enemy(start + 420, start + 100, start + 520, Kind.LION))
        end = start + 540
        x = 60f; y = GROUND; vy = 0f; face = 1f; hp = 5; score = 0; coinCount = 0; attack = 0f; safe = 0f
        state = State.PLAY
    }

    private fun burst(bx: Float, by: Float, color: Int, n: Int = 12) = repeat(n) {
        val a = Random.nextFloat() * 6.28f
        val v = 40 + Random.nextFloat() * 160
        fx.add(Particle(bx, by, cos(a) * v, sin(a) * v, .5f, color))
    }

    private fun hurt() {
        if (safe > 0) return
        hp--; safe = 1.2f; shake = .3f
        sound.play(sound.hit); burst(x, y - 22, Color.RED)
        if (hp <= 0) state = State.LOST
    }

    private fun update(dt: Float) {
        time += dt
        attack = max(0f, attack - dt); safe = max(0f, safe - dt); shake = max(0f, shake - dt)
        val move = (if (right) 1f else 0f) - (if (left) 1f else 0f)
        if (move != 0f) face = move
        x = (x + move * 190 * dt).coerceIn(14f, end + 40)
        val oldY = y
        vy += 1400 * dt
        y += vy * dt
        val seg = ground.firstOrNull { x + 10 > it.first && x - 10 < it.second }
        if (seg != null && oldY <= GROUND && y >= GROUND) { y = GROUND; vy = 0f; jumps = 0 }
        if (y > 420) {
            safe = 0f; hurt()
            val back = ground.lastOrNull { it.first < x } ?: ground[0]
            x = back.first + 30; y = GROUND - 60; vy = 0f
        }
        if (spikes.any { abs(x - (it + 15)) < 22 && y > GROUND - 14 }) hurt()
        coins.removeAll {
            val got = abs(it.x - x) < 22 && abs(it.y - (y - 22)) < 30
            if (got) { score += 10; coinCount++; sound.play(sound.coin); burst(it.x, it.y, Color.YELLOW, 6) }
            got
        }
        for (e in enemies) updateEnemy(e, dt, oldY)
        stars.forEach {
            it.x += it.vx * dt; it.life -= dt
            if (abs(it.x - x) < 16 && it.y > y - 50 && it.y < y) { it.life = 0f; hurt() }
            // السيف يصد نجوم النينجا
            if (attack > 0 && (it.x - x) * face > 0 && abs(it.x - x) < 55 && abs(it.y - (y - 24)) < 36) {
                it.life = 0f; score += 20; burst(it.x, it.y, Color.WHITE, 6)
            }
        }
        stars.removeAll { it.life <= 0 }
        enemies.removeAll { it.hp <= 0 }
        fx.forEach { it.x += it.vx * dt; it.y += it.vy * dt; it.vy += 300 * dt; it.life -= dt }
        fx.removeAll { it.life <= 0 }
        if (state == State.PLAY && x >= end && enemies.none { it.kind == Kind.LION }) {
            state = State.WON; sound.play(sound.win)
            prefs.edit().putInt("level", if (level < LEVELS) level + 1 else 1).apply()
        }
    }

    private fun damage(e: Enemy) {
        e.hp--; e.flash = .4f; shake = .15f
        sound.play(sound.hit); burst(e.x, e.y - e.kind.h / 2, Color.WHITE)
        if (e.hp <= 0) { score += e.kind.points; burst(e.x, e.y - 20, 0xFFFFC928.toInt(), 30) }
    }

    private fun updateEnemy(e: Enemy, dt: Float, oldY: Float) {
        e.flash = max(0f, e.flash - dt); e.timer -= dt
        val dx = e.x - x
        var speed = e.kind.speed + level * 6
        when (e.kind) {
            Kind.CHICK -> if (abs(dx) < 150) speed *= 1.7f // يندفع عند رؤيتك
            Kind.CHAMELEON -> if (e.timer <= 0 && e.y >= GROUND) { e.vy = -430f; e.timer = 1.8f }
            Kind.SHADOW -> if (abs(dx) < 330) {
                speed = 0f; e.dir = if (dx > 0) -1f else 1f
                if (e.timer <= 0) { stars.add(Star(e.x, GROUND - 24, e.dir * 210)); e.timer = 2.2f; sound.play(sound.slash) }
            }
            Kind.LION -> {
                // ينذر ثم يهجم ثم يتعب
                if (e.tired > 0) { e.tired -= dt; speed = 0f }
                else if (e.charge > 0) {
                    e.charge -= dt; speed = 270f
                    if (e.charge <= 0) { e.tired = 1.6f; e.timer = 3.5f; shake = .3f }
                } else if (e.timer <= .7f) {
                    speed = 0f; e.dir = if (dx > 0) -1f else 1f
                    if (e.timer <= 0) e.charge = .9f
                }
            }
        }
        e.x += e.dir * speed * dt
        if (e.x < e.min) { e.x = e.min; e.dir = 1f }
        if (e.x > e.max) { e.x = e.max; e.dir = -1f }
        e.vy += 1400 * dt; e.y += e.vy * dt
        if (e.y >= GROUND) { e.y = GROUND; e.vy = 0f }
        if (e.hp <= 0 || e.flash > 0) return
        val h = e.kind.h
        val near = abs(e.x - x)
        val top = e.y - h
        if (near < h * .3f + 10 && vy > 0 && oldY <= top + 14 && y >= top) {
            // القفز على رأس العدو
            vy = -430f; jumps = 1; damage(e)
        } else if (attack > 0 && (e.x - x) * face > -10 && near < 40 + h * .3f && y > top && y - 50 < e.y) damage(e)
        else if (near < h * .3f + 8 && y > top + 8 && y - 44 < e.y && e.tired <= 0) hurt()
    }

    private fun sprite(c: Canvas, b: Bitmap, cx: Float, foot: Float, h: Float, dir: Float, squash: Float = 1f) {
        val half = h * b.width / b.height / 2
        c.save(); c.translate(cx, foot); c.scale(dir, squash)
        c.drawBitmap(b, null, RectF(-half, -h, half, 0f), p)
        c.restore()
    }

    private fun circle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) { p.color = color; c.drawCircle(cx, cy, r, p) }
    private fun box(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, round: Float = 0f) {
        p.color = color; c.drawRoundRect(l, t, r, b, round, round, p)
    }
    private fun text(c: Canvas, t: String, tx: Float, ty: Float, size: Float, color: Int = Color.WHITE) {
        p.color = color; p.textSize = size; p.textAlign = Paint.Align.CENTER; p.isFakeBoldText = true
        c.drawText(t, tx, ty, p)
    }
    private fun tri(c: Canvas, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, color: Int) {
        p.color = color
        c.drawPath(Path().apply { moveTo(ax, ay); lineTo(bx, by); lineTo(cx, cy); close() }, p)
    }

    private fun ninja(c: Canvas) {
        if (safe > 0 && (time * 14).toInt() % 2 == 0) return
        val running = (left || right) && vy == 0f
        p.color = Color.BLACK; p.alpha = 60; c.drawOval(x - 18, GROUND - 4, x + 18, GROUND + 4, p); p.alpha = 255
        c.save()
        if (vy != 0f) c.rotate(face * (vy / 60).coerceIn(-10f, 12f), x, y - 26)
        sprite(c, hero, x, y - if (running) abs(sin(time * 16)) * 4 else 0f, 58f, face)
        c.restore()
        if (attack > 0) {
            p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 6f
            val start = if (face > 0) -80f else 260f
            c.drawArc(x - 48, y - 74, x + 48, y + 22, start, face * 150f * (1 - attack / .25f), false, p)
            p.style = Paint.Style.FILL
        }
    }

    private fun world(c: Canvas) {
        val cam = (x - w * .35f).coerceIn(0f, max(0f, end + 60 - w))
        // لوحة المرحلة مكررة بانعكاس مع حركة بطيئة
        val art = backs[level - 1]
        val bw = 360f * art.width / art.height
        val off = cam * .25f
        var i = (off / bw).toInt()
        while (i * bw - off < w) {
            val bx = i * bw - off
            c.save()
            if (i % 2 != 0) c.scale(-1f, 1f, bx + bw / 2, 0f)
            c.drawBitmap(art, null, RectF(bx, 0f, bx + bw + 1, 360f), p)
            c.restore()
            i++
        }
        c.save()
        val jitter = if (shake > 0) Random.nextFloat()*5-2.5f else 0f
        c.translate(-cam+jitter,jitter)
        val edge = intArrayOf(0xFFD6A12E.toInt(), 0xFF2F8F83.toInt(), 0xFFD62828.toInt(), 0xFFE88BA0.toInt(), 0xFFD9AE4C.toInt())[level - 1]
        ground.forEach {
            box(c, it.first, GROUND + 5, it.second, 380f, 0x44000000, 14f)
            box(c, it.first, GROUND - 3, it.second, 380f, edge, 14f)
            box(c, it.first + 3, GROUND + 5, it.second - 3, 380f, 0xFFF4EFE6.toInt(), 12f)
            box(c, it.first + 14, GROUND + 26, it.second - 14, 380f, 0xFFE3DACB.toInt(), 22f)
            box(c, it.first + 30, GROUND + 52, it.second - 30, 380f, 0xFFD0C5B4.toInt(), 30f)
        }
        // hazards and shimmering coins
        spikes.forEach { for(k in 0..2) { tri(c,it+k*10,GROUND,it+k*10+5,GROUND-17,it+k*10+10,GROUND,0xFF3A3340.toInt()); tri(c,it+k*10+3,GROUND-3,it+k*10+5,GROUND-14,it+k*10+7,GROUND-3,Color.WHITE) } }
        coins.forEach {
            val cy=it.y+sin(time*4+it.x)*4
            circle(c,it.x,cy,10f,0x55FFF36A); circle(c,it.x,cy,7f,0xFFFFC928.toInt())
            p.color=0xFFFFF2A0.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=2f; c.drawCircle(it.x,cy,5f,p); p.style=Paint.Style.FILL
        }
        for (e in enemies) {
            val k = e.kind
            if (e.flash > 0 && (time * 20).toInt() % 2 == 0) continue
            p.color = Color.BLACK; p.alpha = 60; c.drawOval(e.x - k.h * .3f, GROUND - 4, e.x + k.h * .3f, GROUND + 4, p); p.alpha = 255
            val shiver = if (k == Kind.LION && e.charge <= 0 && e.tired <= 0 && e.timer <= .7f) sin(time * 60) * 3 else 0f
            val squash = if (e.tired > 0) .86f else 1f + sin(time * 8 + e.min) * .04f
            sprite(c, sprites[k.ordinal], e.x + shiver, e.y, k.h, if (e.dir > 0) 1f else -1f, squash)
            if (shiver != 0f) text(c, "!", e.x, e.y - k.h - 6, 30f, Color.RED)
            if (k == Kind.LION) {
                box(c, e.x - 38, e.y - k.h - 4, e.x + 38, e.y - k.h + 3, 0xFF2A1729.toInt(), 4f)
                box(c, e.x - 36, e.y - k.h - 2, e.x - 36 + 72f * e.hp / k.hp, e.y - k.h + 1, Color.RED, 3f)
            }
        }
        stars.forEach {
            c.save(); c.rotate(time * 900, it.x, it.y)
            box(c, it.x - 10, it.y - 2.5f, it.x + 10, it.y + 2.5f, 0xFF232946.toInt(), 2f)
            box(c, it.x - 2.5f, it.y - 10, it.x + 2.5f, it.y + 10, 0xFF232946.toInt(), 2f)
            circle(c, it.x, it.y, 2.5f, Color.WHITE); c.restore()
        }
        // finish marker
        box(c,end,GROUND-94,end+5,GROUND,0xFFFFE6B0.toInt()); tri(c,end+5,GROUND-92,end+48,GROUND-77,end+5,GROUND-62,0xFFE84D54.toInt())
        ninja(c)
        fx.forEach { circle(c,it.x,it.y,2+it.life*5,it.color) }
        c.restore()
    }

    // مراكز الأزرار: يسار، يمين، هجوم، قفز
    private fun buttons() = listOf(PointF(58f, 315f), PointF(145f, 315f), PointF(w - 145, 315f), PointF(w - 58, 315f))

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else min((now - last) / 1e9f, .033f)
        last = now
        s = height / 360f; w = width / s
        c.scale(s, s)
        if (state == State.PLAY) update(dt)
        if (state == State.MENU) {
            c.drawColor(Color.rgb(35, 41, 70))
            sprite(c, hero, w * .2f, 300f, 190f, 1f)
            sprite(c, sprites[2], w * .8f, 300f, 140f, 1f)
            text(c, "قفزة النينجا", w / 2, 150f, 52f, Color.rgb(242, 177, 52))
            text(c, "المس للبدء — المرحلة $level", w / 2, 230f, 22f)
        } else {
            world(c)
            // premium glass HUD
            box(c, 12f, 9f, 132f, 43f, 0x88301D2B.toInt(), 18f)
            for (i in 0 until 5) text(c, "♥", 27f+i*21f, 36f, 22f, if(i<hp) 0xFFFF334D.toInt() else 0xFF74545C.toInt())
            box(c, w/2-88, 7f, w/2+88, 45f, 0xAA301D2B.toInt(), 18f)
            text(c, "المرحلة $level  |  $score", w/2, 34f, 19f)
            circle(c,w-118,27f,17f,0xFFFFC52E.toInt()); text(c,"◆",w-118,33f,16f,0xFFFFF4B8.toInt()); text(c,"$coinCount",w-88,34f,18f)
            circle(c,w-28,27f,20f,0xAA172435.toInt()); text(c,"Ⅱ",w-28,36f,23f)
            buttons().forEachIndexed { i, b ->
                circle(c,b.x,b.y,38f,0x99202D43.toInt()); p.color=0xFF62DDF4.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=2.5f; c.drawCircle(b.x,b.y,38f,p); p.style=Paint.Style.FILL
                text(c,listOf("◀","▶","⚔","▲")[i],b.x,b.y+10,27f)
            }
            if (state != State.PLAY) {
                c.drawColor(0xAA000000.toInt())
                val msg = when (state) { State.WON -> "فزت!"; State.LOST -> "حاول مجدداً"; else -> "إيقاف مؤقت" }
                text(c, msg, w / 2, 170f, 44f)
                text(c, "المس للمتابعة", w / 2, 220f, 20f)
            }
        }
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val a = e.actionMasked
        val down = a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN
        if (state != State.PLAY) {
            if (a == MotionEvent.ACTION_DOWN) when (state) {
                State.PAUSE -> state = State.PLAY
                else -> { level = if (state == State.LOST) level else prefs.getInt("level", 1); load() }
            }
            return true
        }
        val b = buttons()
        fun on(i: Int, k: Int) = hypot(e.getX(i) / s - b[k].x, e.getY(i) / s - b[k].y) < 48
        left = false; right = false
        val up = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP || a == MotionEvent.ACTION_CANCEL
        for (i in 0 until e.pointerCount) {
            if (up && i == e.actionIndex) continue
            if (on(i, 0)) left = true
            if (on(i, 1)) right = true
        }
        if (down) {
            val i = e.actionIndex
            if (on(i, 2) && attack == 0f) { attack = .25f; sound.play(sound.slash) }
            if (on(i, 3) && jumps < 2) { vy = -520f; jumps++; sound.play(sound.jump); burst(x, y, Color.WHITE, 8) }
            if (e.getX(i) / s > w - 60 && e.getY(i) / s < 60) { state = State.PAUSE; left = false; right = false }
        }
        return true
    }
}
