package com.example.goldfishgame

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), Runnable {

    private var thread: Thread? = null
    private var isPlaying = false
    private val surfaceHolder: SurfaceHolder = holder
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var screenW = 0f
    private var screenH = 0f
    private var tankRect = RectF()

    private enum class GameState { PLAYING, GAME_OVER_HUNGER, VICTORY_SHATTERED }
    private var state = GameState.PLAYING

    // Золотая рыбка
    private var fishX = 0f
    private var fishY = 0f
    private var fishScale = 1.0f
    private val maxFishScale = 4.6f
    private var facingRight = true
    private var tailAngle = 0f

    // Шкала здоровья ("Голод")
    private var hunger = 100f
    private val maxHunger = 100f

    // Падающий корм
    private data class Food(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        val radius: Float = 16f,
        val color: Int
    )
    private val foods = mutableListOf<Food>()
    private var spawnTimer = 0f

    // Пузырьки
    private data class Bubble(var x: Float, var y: Float, var speed: Float, var r: Float)
    private val bubbles = mutableListOf<Bubble>()

    // Осколки стекла при разбитии аквариума
    private data class Shard(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var rot: Float,
        var vRot: Float,
        var size: Float
    )
    private val shards = mutableListOf<Shard>()

    // Левый стик: Вверх / Вниз
    private var leftStickBaseX = 0f
    private var leftStickBaseY = 0f
    private var leftStickKnobY = 0f
    private var leftPointerId = -1
    private var inputY = 0f

    // Правый стик: Влево / Вправо
    private var rightStickBaseX = 0f
    private var rightStickBaseY = 0f
    private var rightStickKnobX = 0f
    private var rightPointerId = -1
    private var inputX = 0f

    private val stickBaseRadius = 110f
    private val stickKnobRadius = 48f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        screenW = w.toFloat()
        screenH = h.toFloat()
        resetGame()
    }

    private fun resetGame() {
        val marginX = 280f
        val marginTop = 110f
        val marginBottom = 50f
        tankRect.set(marginX, marginTop, screenW - marginX, screenH - marginBottom)

        fishX = tankRect.centerX()
        fishY = tankRect.centerY()
        fishScale = 1.0f
        facingRight = true
        hunger = maxHunger
        foods.clear()
        shards.clear()
        bubbles.clear()
        state = GameState.PLAYING

        leftStickBaseX = marginX / 2f
        leftStickBaseY = screenH * 0.65f
        leftStickKnobY = leftStickBaseY

        rightStickBaseX = screenW - (marginX / 2f)
        rightStickBaseY = screenH * 0.65f
        rightStickKnobX = rightStickBaseX

        repeat(15) {
            bubbles.add(
                Bubble(
                    Random.nextFloat() * tankRect.width() + tankRect.left,
                    Random.nextFloat() * tankRect.height() + tankRect.top,
                    Random.nextFloat() * 2f + 1f,
                    Random.nextFloat() * 8f + 4f
                )
            )
        }
    }

    override fun run() {
        var lastTime = System.nanoTime()
        while (isPlaying) {
            val now = System.nanoTime()
            val dt = ((now - lastTime) / 1_000_000_000f).coerceAtMost(0.05f)
            lastTime = now

            update(dt)
            draw()
        }
    }

    private fun update(dt: Float) {
        if (screenW == 0f) return

        for (b in bubbles) {
            b.y -= b.speed
            b.x += sin(b.y * 0.05f) * 0.5f
            if (b.y < tankRect.top + 30f) {
                b.y = tankRect.bottom - 10f
                b.x = Random.nextFloat() * (tankRect.width() - 40f) + tankRect.left + 20f
            }
        }

        if (state == GameState.VICTORY_SHATTERED) {
            for (s in shards) {
                s.x += s.vx * dt
                s.y += s.vy * dt
                s.vy += 980f * dt
                s.rot += s.vRot * dt
            }
            return
        }

        if (state != GameState.PLAYING) return

        val speed = 460f
        fishX += inputX * speed * dt
        fishY += inputY * speed * dt

        if (inputX > 0.05f) facingRight = true
        if (inputX < -0.05f) facingRight = false

        val moveIntensity = hypot(inputX, inputY)
        tailAngle += (6f + moveIntensity * 14f) * dt

        val fishHalfW = 55f * fishScale
        val fishHalfH = 38f * fishScale
        fishX = fishX.coerceIn(tankRect.left + fishHalfW, tankRect.right - fishHalfW)
        fishY = fishY.coerceIn(tankRect.top + 40f + fishHalfH, tankRect.bottom - fishHalfH)

        hunger -= 2.2f * dt

        spawnTimer -= dt
        if (spawnTimer <= 0f) {
            spawnFood()
            spawnTimer = (1.6f - (fishScale - 1f) * 0.15f).coerceAtLeast(0.75f)
        }

        val iterator = foods.iterator()
        while (iterator.hasNext()) {
            val f = iterator.next()
            f.x += f.vx * dt
            f.y += f.vy * dt
            f.x += sin(f.y * 0.04f) * 45f * dt

            if (f.x - f.radius < tankRect.left + 10f) {
                f.x = tankRect.left + 10f + f.radius
                f.vx = abs(f.vx)
            } else if (f.x + f.radius > tankRect.right - 10f) {
                f.x = tankRect.right - 10f - f.radius
                f.vx = -abs(f.vx)
            }

            val dist = hypot(f.x - fishX, f.y - fishY)
            if (dist < fishHalfW * 0.85f + f.radius) {
                hunger = (hunger + 12f).coerceAtMost(maxHunger)
                fishScale += 0.16f
                iterator.remove()

                if (fishScale >= maxFishScale) {
                    shatterAquarium()
                    return
                }
                continue
            }

            if (f.y + f.radius >= tankRect.bottom - 10f) {
                hunger -= 14f
                iterator.remove()
            }
        }

        if (hunger <= 0f) {
            hunger = 0f
            state = GameState.GAME_OVER_HUNGER
        }
    }

    private fun spawnFood() {
        val startX = Random.nextFloat() * (tankRect.width() - 80f) + tankRect.left + 40f
        val startY = tankRect.top + 35f
        val vx = (Random.nextFloat() - 0.5f) * 260f
        val vy = Random.nextFloat() * 110f + 130f
        val colors = listOf(
            Color.rgb(255, 140, 0),
            Color.rgb(210, 105, 30),
            Color.rgb(255, 193, 7)
        )
        foods.add(Food(startX, startY, vx, vy, 15f, colors.random()))
    }

    private fun shatterAquarium() {
        state = GameState.VICTORY_SHATTERED
        repeat(45) {
            val sx = Random.nextFloat() * tankRect.width() + tankRect.left
            val sy = Random.nextFloat() * tankRect.height() + tankRect.top
            val angle = atan2(sy - tankRect.centerY(), sx - tankRect.centerX())
            val speed = Random.nextFloat() * 600f + 250f
            shards.add(
                Shard(
                    x = sx,
                    y = sy,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed - 200f,
                    rot = Random.nextFloat() * 360f,
                    vRot = (Random.nextFloat() - 0.5f) * 720f,
                    size = Random.nextFloat() * 45f + 20f
                )
            )
        }
    }

    private fun draw() {
        if (!surfaceHolder.surface.isValid) return
        val canvas = surfaceHolder.lockCanvas() ?: return

        canvas.drawColor(Color.rgb(42, 47, 79))

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(121, 85, 72)
        canvas.drawRect(0f, tankRect.bottom - 10f, screenW, screenH, paint)

        if (state != GameState.VICTORY_SHATTERED) {
            paint.color = Color.argb(190, 64, 196, 255)
            val waterRect = RectF(tankRect.left, tankRect.top + 35f, tankRect.right, tankRect.bottom)
            canvas.drawRoundRect(waterRect, 20f, 20f, paint)

            paint.color = Color.rgb(255, 224, 130)
            canvas.drawRect(
                tankRect.left + 8f,
                tankRect.bottom - 28f,
                tankRect.right - 8f,
                tankRect.bottom - 6f,
                paint
            )

            paint.color = Color.argb(140, 255, 255, 255)
            for (b in bubbles) {
                canvas.drawCircle(b.x, b.y, b.r, paint)
            }
        }

        for (f in foods) {
            paint.style = Paint.Style.FILL
            paint.color = f.color
            canvas.drawCircle(f.x, f.y, f.radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.rgb(93, 64, 55)
            canvas.drawCircle(f.x, f.y, f.radius, paint)
        }

        drawGoldfish(canvas)

        if (state != GameState.VICTORY_SHATTERED) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 12f
            paint.color = Color.argb(220, 224, 247, 250)
            canvas.drawRoundRect(tankRect, 24f, 24f, paint)

            paint.strokeWidth = 8f
            paint.color = Color.argb(100, 255, 255, 255)
            canvas.drawLine(tankRect.left + 25f, tankRect.top + 60f, tankRect.left + 25f, tankRect.bottom - 60f, paint)

            val progress = (fishScale - 1f) / (maxFishScale - 1f)
            if (progress > 0.55f) {
                drawCracks(canvas, progress)
            }
        } else {
            for (s in shards) {
                canvas.save()
                canvas.translate(s.x, s.y)
                canvas.rotate(s.rot)
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(180, 178, 235, 242)
                val path = Path().apply {
                    moveTo(0f, -s.size)
                    lineTo(s.size * 0.8f, s.size * 0.6f)
                    lineTo(-s.size * 0.7f, s.size * 0.4f)
                    close()
                }
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                paint.color = Color.WHITE
                canvas.drawPath(path, paint)
                canvas.restore()
            }
        }

        drawHUD(canvas)
        drawJoysticks(canvas)

        if (state == GameState.GAME_OVER_HUNGER) {
            drawOverlayMessage(
                canvas,
                "РЫБКА ПРОГОЛОДАЛАСЬ!",
                "Нажмите на экран, чтобы начать заново",
                Color.rgb(255, 82, 82)
            )
        } else if (state == GameState.VICTORY_SHATTERED) {
            drawOverlayMessage(
                canvas,
                "АКВАРИУМ РАЗБИТ! ПОБЕДА!",
                "Рыбка выросла слишком большой! Нажмите для рестарта",
                Color.rgb(255, 215, 64)
            )
        }

        surfaceHolder.unlockCanvasAndPost(canvas)
    }

    private fun drawGoldfish(canvas: Canvas) {
        canvas.save()
        canvas.translate(fishX, fishY)
        val dir = if (facingRight) 1f else -1f
        canvas.scale(dir * fishScale, fishScale)

        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.rgb(130, 45, 0)
        }

        val tailSwing = sin(tailAngle) * 14f
        val tailPath = Path().apply {
            moveTo(-42f, 0f)
            cubicTo(-75f, -38f + tailSwing, -90f, -15f + tailSwing, -72f, 0f)
            cubicTo(-90f, 15f + tailSwing, -75f, 38f + tailSwing, -42f, 0f)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(255, 111, 0)
        canvas.drawPath(tailPath, paint)
        canvas.drawPath(tailPath, outlinePaint)

        val topFin = Path().apply {
            moveTo(-15f, -30f)
            quadTo(0f, -55f, 20f, -28f)
            close()
        }
        canvas.drawPath(topFin, paint)
        canvas.drawPath(topFin, outlinePaint)

        val bodyRect = RectF(-50f, -34f, 50f, 34f)
        paint.color = Color.rgb(255, 160, 0)
        canvas.drawOval(bodyRect, paint)

        paint.color = Color.rgb(255, 213, 79)
        canvas.drawArc(bodyRect, 20f, 140f, false, paint)

        canvas.drawOval(bodyRect, outlinePaint)

        val sideFin = Path().apply {
            moveTo(0f, 8f)
            quadTo(-20f, 32f, -30f, 15f)
            close()
        }
        paint.color = Color.rgb(255, 111, 0)
        canvas.drawPath(sideFin, paint)
        canvas.drawPath(sideFin, outlinePaint)

        paint.color = Color.rgb(255, 87, 34)
        canvas.drawCircle(50f, 6f, 7f, paint)
        canvas.drawCircle(50f, 6f, 7f, outlinePaint)
        canvas.drawCircle(48f, 13f, 6f, paint)
        canvas.drawCircle(48f, 13f, 6f, outlinePaint)

        // Выпученные глаза
        paint.color = Color.WHITE
        canvas.drawCircle(32f, -20f, 14f, paint)
        canvas.drawCircle(32f, -20f, 14f, outlinePaint)

        canvas.drawCircle(22f, -12f, 17f, paint)
        canvas.drawCircle(22f, -12f, 17f, outlinePaint)

        var lookX = 5f
        var lookY = 0f
        val nearestFood = foods.minByOrNull { hypot(it.x - fishX, it.y - fishY) }
        if (nearestFood != null) {
            val dx = (nearestFood.x - fishX) * dir
            val dy = nearestFood.y - fishY
            val angle = atan2(dy, dx)
            lookX = cos(angle) * 6f
            lookY = sin(angle) * 6f
        }

        paint.color = Color.BLACK
        canvas.drawCircle(32f + lookX * 0.8f, -20f + lookY * 0.8f, 6f, paint)
        canvas.drawCircle(22f + lookX, -12f + lookY, 7.5f, paint)

        paint.color = Color.WHITE
        canvas.drawCircle(20f + lookX, -15f + lookY, 2.5f, paint)

        canvas.restore()
    }

    private fun drawCracks(canvas: Canvas, progress: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = Color.argb(210, 255, 255, 255)

        val p1 = Path().apply {
            moveTo(tankRect.left, tankRect.centerY() - 50f)
            lineTo(tankRect.left + 60f, tankRect.centerY() - 20f)
            lineTo(tankRect.left + 110f, tankRect.centerY() - 60f)
            moveTo(tankRect.left + 60f, tankRect.centerY() - 20f)
            lineTo(tankRect.left + 95f, tankRect.centerY() + 30f)
        }
        canvas.drawPath(p1, paint)

        if (progress > 0.8f) {
            val p2 = Path().apply {
                moveTo(tankRect.right, tankRect.centerY() + 40f)
                lineTo(tankRect.right - 70f, tankRect.centerY() + 10f)
                lineTo(tankRect.right - 130f, tankRect.centerY() + 50f)
                moveTo(tankRect.right - 70f, tankRect.centerY() + 10f)
                lineTo(tankRect.right - 110f, tankRect.centerY() - 40f)
            }
            canvas.drawPath(p2, paint)
        }
    }

    private fun drawHUD(canvas: Canvas) {
        val barWidth = 420f
        val barHeight = 36f
        val left = (screenW - barWidth) / 2f
        val top = 32f

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(30, 30, 30)
        canvas.drawRoundRect(RectF(left, top, left + barWidth, top + barHeight), 18f, 18f, paint)

        val ratio = (hunger / maxHunger).coerceIn(0f, 1f)
        paint.color = when {
            ratio > 0.5f -> Color.rgb(102, 187, 106)
            ratio > 0.25f -> Color.rgb(255, 167, 38)
            else -> Color.rgb(239, 83, 80)
        }
        canvas.drawRoundRect(
            RectF(left + 4f, top + 4f, left + 4f + (barWidth - 8f) * ratio, top + barHeight - 4f),
            14f, 14f, paint
        )

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.WHITE
        canvas.drawRoundRect(RectF(left, top, left + barWidth, top + barHeight), 18f, 18f, paint)

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textSize = 26f
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("ГОЛОД", screenW / 2f, top + barHeight - 8f, paint)
    }

    private fun drawJoysticks(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(
            RectF(
                leftStickBaseX - 35f,
                leftStickBaseY - stickBaseRadius,
                leftStickBaseX + 35f,
                leftStickBaseY + stickBaseRadius
            ), 35f, 35f, paint
        )
        paint.color = Color.argb(200, 255, 193, 7)
        canvas.drawCircle(leftStickBaseX, leftStickKnobY, stickKnobRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = Color.WHITE
        canvas.drawCircle(leftStickBaseX, leftStickKnobY, stickKnobRadius, paint)

        paint.style = Paint.Style.FILL
        paint.textSize = 22f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("ВВЕРХ / ВНИЗ", leftStickBaseX, leftStickBaseY + stickBaseRadius + 35f, paint)

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(
            RectF(
                rightStickBaseX - stickBaseRadius,
                rightStickBaseY - 35f,
                rightStickBaseX + stickBaseRadius,
                rightStickBaseY + 35f
            ), 35f, 35f, paint
        )
        paint.color = Color.argb(200, 64, 196, 255)
        canvas.drawCircle(rightStickKnobX, rightStickBaseY, stickKnobRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = Color.WHITE
        canvas.drawCircle(rightStickKnobX, rightStickBaseY, stickKnobRadius, paint)

        paint.style = Paint.Style.FILL
        paint.textSize = 22f
        canvas.drawText("ВЛЕВО / ВПРАВО", rightStickBaseX, rightStickBaseY + stickBaseRadius + 35f, paint)
    }

    private fun drawOverlayMessage(canvas: Canvas, title: String, subtitle: String, titleColor: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(175, 0, 0, 0)
        canvas.drawRect(0f, 0f, screenW, screenH, paint)

        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.color = titleColor
        paint.textSize = 64f
        canvas.drawText(title, screenW / 2f, screenH / 2f - 20f, paint)

        paint.color = Color.WHITE
        paint.textSize = 32f
        canvas.drawText(subtitle, screenW / 2f, screenH / 2f + 45f, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (state != GameState.PLAYING) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                resetGame()
            }
            return true
        }

        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)

                if (x < screenW / 2f && leftPointerId == -1) {
                    leftPointerId = pointerId
                    updateLeftStick(y)
                } else if (x >= screenW / 2f && rightPointerId == -1) {
                    rightPointerId = pointerId
                    updateRightStick(x)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    if (id == leftPointerId) {
                        updateLeftStick(event.getY(i))
                    } else if (id == rightPointerId) {
                        updateRightStick(event.getX(i))
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (pointerId == leftPointerId) {
                    leftPointerId = -1
                    leftStickKnobY = leftStickBaseY
                    inputY = 0f
                } else if (pointerId == rightPointerId) {
                    rightPointerId = -1
                    rightStickKnobX = rightStickBaseX
                    inputX = 0f
                }
            }
        }
        return true
    }

    private fun updateLeftStick(touchY: Float) {
        val dy = (touchY - leftStickBaseY).coerceIn(-stickBaseRadius, stickBaseRadius)
        leftStickKnobY = leftStickBaseY + dy
        inputY = dy / stickBaseRadius
    }

    private fun updateRightStick(touchX: Float) {
        val dx = (touchX - rightStickBaseX).coerceIn(-stickBaseRadius, stickBaseRadius)
        rightStickKnobX = rightStickBaseX + dx
        inputX = dx / stickBaseRadius
    }

    fun resume() {
        isPlaying = true
        thread = Thread(this)
        thread?.start()
    }

    fun pause() {
        isPlaying = false
        try {
            thread?.join()
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
    }
}
