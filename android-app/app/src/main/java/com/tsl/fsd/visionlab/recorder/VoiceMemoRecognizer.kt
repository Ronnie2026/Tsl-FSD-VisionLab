package com.tsl.fsd.visionlab.recorder

import com.tsl.fsd.visionlab.model.CommandType

object VoiceMemoRecognizer {
    fun inferSuggestedCommand(text: String): CommandType {
        val clean = text.trim()
        return when {
            clean.contains("左转") || clean.contains("往左") || clean.contains("向左") -> CommandType.LEFT_TURN
            clean.contains("右转") || clean.contains("往右") || clean.contains("向右") -> CommandType.RIGHT_TURN
            clean.contains("直行") || clean.contains("直走") || clean.contains("往前") -> CommandType.STRAIGHT
            else -> CommandType.NONE
        }
    }
}
