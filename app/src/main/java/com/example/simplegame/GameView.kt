package com.example.simplegame

import android.content.Context
import android.graphics.*
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.hypot
import kotlin.random.Random
import android.content.Intent
import android.content.SharedPreferences

class GameView(context: Context) : SurfaceView(context), Runnable, SurfaceHolder.Callback {

    // --- Hilo y control del bucle ---
    @Volatile private var isPlaying = false
    private var gameThread: Thread? = null
    private val targetFps = 60
    private val frameTimeMs = 1000L / targetFps

    // --- Pinturas ---
    private val bgPaint = Paint()
    private val playerPaint = Paint()
    private val coinPaint = Paint()
    private val enemyPaint = Paint()
    private val textPaint = Paint()
    private val overlayPaint = Paint()

    // --- Jugador y entidades ---
    private var playerX = 0f
    private var playerY = 0f
    private var playerR = 48f

    private data class Coin(var x: Float, var y: Float, var r: Float, var vy: Float)
    private data class Enemy(var x: Float, var y: Float, var r: Float, var vy: Float)

    private val coins = mutableListOf<Coin>()
    private val enemies = mutableListOf<Enemy>()

    // --- HUD y juego ---
    private var score = 0
    private var level = 1
    private var lives = 3
    private var gameOver = false

    // --- Spawn ---
    private var coinSpawnTimer = 0L
    private var enemySpawnTimer = 0L

    // --- Toque ---
    private var touchX = -1f
    private var touchY = -1f

    // --- Sonido ---
    private var soundPool: SoundPool
    private var sndCoin = 0
    private var sndHit = 0
    private var bgm: MediaPlayer? = null
    private var playerBitmap: Bitmap? = null
    private var coinBitmap: Bitmap? = null
    private var enemyBitmap: Bitmap? = null
    init {
        holder.addCallback(this)

        // Colores
        bgPaint.color = Color.BLACK
        playerPaint.color = Color.CYAN
        coinPaint.color = Color.YELLOW
        enemyPaint.color = Color.RED
        textPaint.apply {
            color = Color.WHITE
            isAntiAlias = true
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        overlayPaint.apply {
            color = Color.argb(180, 0, 0, 0)
        }

        // Sonidos
        val attrs = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_GAME)
            .build()

        soundPool = SoundPool.Builder()
            .setAudioAttributes(attrs)
            .setMaxStreams(4)
            .build()

        sndCoin = soundPool.load(context, R.raw.coin, 1)
        sndHit = soundPool.load(context, R.raw.hit, 1)

        // Música de fondo
        bgm = MediaPlayer.create(context, R.raw.bg_music)
        bgm?.isLooping = true
        bgm?.setVolume(0.6f, 0.6f)
    }

    // -------- Bucle principal --------
    override fun run() {
        var lastTime = System.currentTimeMillis()

        while (isPlaying) {
            val now = System.currentTimeMillis()
            val dt = (now - lastTime).coerceAtMost(100).toFloat() / 1000f // segundos
            lastTime = now

            update(dt)
            drawFrame()

            // Cerrar a ~60 FPS
            val elapsed = System.currentTimeMillis() - now
            val sleep = frameTimeMs - elapsed
            if (sleep > 0) try { Thread.sleep(sleep) } catch (_: InterruptedException) {}
        }
    }

    private fun update(dt: Float) {
        if (gameOver) return

        // --- FIX: Evitar cálculos antes de que la vista tenga tamaño ---
        if (width <= 0 || height <= 0) return

        // Mover jugador suavemente hacia el toque
        if (touchX >= 0 && touchY >= 0) {
            val speed = 600f + 50f * level // px/s
            val dx = touchX - playerX
            val dy = touchY - playerY
            val dist = hypot(dx, dy)
            if (dist > 5f) {
                playerX += (dx / dist) * speed * dt
                playerY += (dy / dist) * speed * dt
            }
        }

        // Limites de pantalla
        val w = width.toFloat()
        val h = height.toFloat()
        playerX = playerX.coerceIn(playerR, w - playerR)
        playerY = playerY.coerceIn(playerR, h - playerR)

        // Spawns (ajustados por nivel)
        val now = System.currentTimeMillis()
        val coinInterval = (800L - (level - 1) * 40L).coerceAtLeast(300L)
        val enemyInterval = (1200L - (level - 1) * 50L).coerceAtLeast(400L)

        if (now - coinSpawnTimer > coinInterval) {
            spawnCoin()
            coinSpawnTimer = now
        }
        if (now - enemySpawnTimer > enemyInterval) {
            spawnEnemy()
            enemySpawnTimer = now
        }

        // Actualizar entidades
        val removeCoins = mutableListOf<Coin>()
        for (c in coins) {
            c.y += c.vy * dt
            if (c.y - c.r > h) removeCoins.add(c)
            if (collide(playerX, playerY, playerR, c.x, c.y, c.r)) {
                score += 1
                soundPool.play(sndCoin, 0.025f, 0.025f, 1, 0, 1f)
                removeCoins.add(c)
                // Subir de nivel
                if (score % 10 == 0) level += 1
            }
        }
        coins.removeAll(removeCoins)

        val removeEnemies = mutableListOf<Enemy>()
        for (e in enemies) {
            e.y += e.vy * dt
            if (e.y - e.r > h) removeEnemies.add(e)
            if (collide(playerX, playerY, playerR, e.x, e.y, e.r)) {
                lives -= 1
                soundPool.play(sndHit, 1f, 1f, 1, 0, 1f)
                removeEnemies.add(e)
                if (lives <= 0) {
                    gameOver()
                }
            }
        }
        enemies.removeAll(removeEnemies)
    }

    private fun drawFrame() {
        val canvas = holder.lockCanvas() ?: return
        try {
            // Fondo
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // HUD
            canvas.drawText("Puntaje: $score", 24f, 64f, textPaint)
            canvas.drawText("Nivel: $level", 24f, 120f, textPaint)
            canvas.drawText("Vidas: $lives", 24f, 176f, textPaint)

            // Jugador
            playerBitmap?.let {
                canvas.drawBitmap(it, playerX - playerR, playerY - playerR, null)
            }
            // Monedas
            for (c in coins) {
                coinBitmap?.let { bmp ->
                    val size = (c.r * 2).toInt()
                    val scaled = Bitmap.createScaledBitmap(bmp, size, size, false)
                    canvas.drawBitmap(scaled, c.x - c.r, c.y - c.r, null)
                }
            }


            // Enemigos
            for (e in enemies) {
                enemyBitmap?.let { bmp ->
                    val size = (e.r * 2).toInt()
                    val scaled = Bitmap.createScaledBitmap(bmp, size, size, false)
                    canvas.drawBitmap(scaled, e.x - e.r, e.y - e.r, null)
                }
            }

            // Game Over
            if (gameOver) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
                canvas.drawText("GAME OVER", width / 2f - 160f, height / 2f - 20f, textPaint)
                canvas.drawText("Toca para reiniciar", width / 2f - 200f, height / 2f + 40f, textPaint)
            }
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    private fun collide(x1: Float, y1: Float, r1: Float, x2: Float, y2: Float, r2: Float): Boolean {
        val dx = x1 - x2
        val dy = y1 - y2
        val rr = r1 + r2
        return dx * dx + dy * dy <= rr * rr
    }

    private fun spawnCoin() {
        val r = Random.nextInt(16, 28).toFloat()
        val x = Random.nextInt(r.toInt(), (width - r).toInt()).toFloat()
        val y = -r
        val base = 120f + level * 20f
        val vy = base + Random.nextFloat() * 80f
        coins.add(Coin(x, y, r, vy))
    }

    private fun spawnEnemy() {
        val r = Random.nextInt(24, 42).toFloat()
        val x = Random.nextInt(r.toInt(), (width - r).toInt()).toFloat()
        val y = -r
        val base = 150f + level * 45f
        val vy = base + Random.nextFloat() * 120f
        enemies.add(Enemy(x, y, r, vy))
    }

    // ---- Input ----
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                touchX = event.x
                touchY = event.y
                if (gameOver && event.action == MotionEvent.ACTION_DOWN) {
                    restart()
                }
            }
        }
        return true
    }
    private fun gameOver() {
        gameOver = true
        isPlaying = false
        saveHighScore(score)

        // Lanzar ScoreboardActivity
        val intent = Intent(context, ScoreboardActivity::class.java)
        intent.putExtra("lastScore", score)
        context.startActivity(intent)
    }
    private fun saveHighScore(newScore: Int) {
        val prefs = context.getSharedPreferences("scoreboard", Context.MODE_PRIVATE)
        val scores = prefs.getStringSet("highScores", mutableSetOf())?.toMutableSet() ?: mutableSetOf()

        scores.add(newScore.toString())

        // Solo conservar top 5
        val topScores = scores.map { it.toInt() }.sortedDescending().take(5).map { it.toString() }.toSet()

        prefs.edit().putStringSet("highScores", topScores).apply()
    }

    private fun restart() {
        score = 0
        level = 1
        lives = 3
        gameOver = false
        coins.clear()
        enemies.clear()
        touchX = width / 2f
        touchY = height / 2f
        playerX = touchX
        playerY = touchY
    }

    // ---- Ciclo de vida del Surface ----
    override fun surfaceCreated(holder: SurfaceHolder) {
        playerX = width / 2f
        playerY = height * 0.8f

        // Cargar y escalar sprites
        playerBitmap = BitmapFactory.decodeResource(resources, R.drawable.player)
            ?.let { Bitmap.createScaledBitmap(it, (playerR * 2).toInt(), (playerR * 2).toInt(), false) }

        coinBitmap = BitmapFactory.decodeResource(resources, R.drawable.coin)
        enemyBitmap = BitmapFactory.decodeResource(resources, R.drawable.enemy)
    }


    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {}

    // ---- Control del hilo ----
    fun resume() {
        if (!isPlaying) {
            if (width > 0 && height > 0) {
                playerX = width / 2f
                playerY = height * 0.8f
            }
            isPlaying = true
            gameThread = Thread(this)
            gameThread?.start()
            bgm?.start()
        }
    }

    fun pause() {
        isPlaying = false
        try {
            gameThread?.join()
        } catch (_: InterruptedException) { }
        bgm?.pause()
    }

    // Liberar recursos cuando se quite la vista
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        isPlaying = false
        soundPool.release()
        bgm?.release()
        bgm = null
    }
}
