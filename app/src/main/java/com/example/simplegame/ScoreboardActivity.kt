package com.example.simplegame

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.widget.TextView

class ScoreboardActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scoreboard)

        val prefs = getSharedPreferences("scoreboard", Context.MODE_PRIVATE)
        val scores = prefs.getStringSet("highScores", emptySet())!!.map { it.toInt() }.sortedDescending()

        val lastScore = intent.getIntExtra("lastScore", 0)

        val scoreboardText: TextView = findViewById(R.id.scoreboardText)
        val sb = StringBuilder("Última puntuación: $lastScore\n\nMejores puntuaciones:\n")
        scores.forEachIndexed { index, score ->
            sb.append("${index + 1}. $score\n")
        }
        scoreboardText.text = sb.toString()
    }
}
