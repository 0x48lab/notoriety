package com.hacklab.minecraft.notoriety.chat.bridge

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * クロスサーバーチャットメッセージのバイナリエンコード/デコード
 */
object ChatMessageCodec {

    const val TYPE_GUILD_CHAT = "GUILD_CHAT"
    const val TYPE_GOV_GUILD_CHAT = "GOV_GUILD_CHAT"
    const val TYPE_WHISPER = "WHISPER"
    const val TYPE_WHISPER_RESPONSE = "WHISPER_RESPONSE"

    const val STATUS_DELIVERED = "DELIVERED"
    const val STATUS_NOT_FOUND = "NOT_FOUND"

    // === エンコード ===

    fun encodeGuildChat(
        guildId: Long,
        senderUuid: String,
        senderName: String,
        message: String,
        isGovernment: Boolean = false
    ): ByteArray {
        return encode { out ->
            out.writeUTF(if (isGovernment) TYPE_GOV_GUILD_CHAT else TYPE_GUILD_CHAT)
            out.writeLong(guildId)
            out.writeUTF(senderUuid)
            out.writeUTF(senderName)
            out.writeUTF(message)
        }
    }

    fun encodeWhisper(
        senderUuid: String,
        senderName: String,
        targetName: String,
        message: String
    ): ByteArray {
        return encode { out ->
            out.writeUTF(TYPE_WHISPER)
            out.writeUTF(senderUuid)
            out.writeUTF(senderName)
            out.writeUTF(targetName)
            out.writeUTF(message)
        }
    }

    fun encodeWhisperResponse(
        senderUuid: String,
        targetName: String,
        status: String
    ): ByteArray {
        return encode { out ->
            out.writeUTF(TYPE_WHISPER_RESPONSE)
            out.writeUTF(senderUuid)
            out.writeUTF(targetName)
            out.writeUTF(status)
        }
    }

    // === デコード ===

    fun decodeType(data: ByteArray): String {
        return DataInputStream(ByteArrayInputStream(data)).use { it.readUTF() }
    }

    fun decodeGuildChat(data: ByteArray): GuildChatMessage {
        return DataInputStream(ByteArrayInputStream(data)).use { inp ->
            val type = inp.readUTF()
            GuildChatMessage(
                isGovernment = type == TYPE_GOV_GUILD_CHAT,
                guildId = inp.readLong(),
                senderUuid = inp.readUTF(),
                senderName = inp.readUTF(),
                message = inp.readUTF()
            )
        }
    }

    fun decodeWhisper(data: ByteArray): WhisperMessage {
        return DataInputStream(ByteArrayInputStream(data)).use { inp ->
            inp.readUTF() // skip type
            WhisperMessage(
                senderUuid = inp.readUTF(),
                senderName = inp.readUTF(),
                targetName = inp.readUTF(),
                message = inp.readUTF()
            )
        }
    }

    fun decodeWhisperResponse(data: ByteArray): WhisperResponseMessage {
        return DataInputStream(ByteArrayInputStream(data)).use { inp ->
            inp.readUTF() // skip type
            WhisperResponseMessage(
                senderUuid = inp.readUTF(),
                targetName = inp.readUTF(),
                status = inp.readUTF()
            )
        }
    }

    private fun encode(writer: (DataOutputStream) -> Unit): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { writer(it) }
        return baos.toByteArray()
    }
}

data class GuildChatMessage(
    val isGovernment: Boolean,
    val guildId: Long,
    val senderUuid: String,
    val senderName: String,
    val message: String
)

data class WhisperMessage(
    val senderUuid: String,
    val senderName: String,
    val targetName: String,
    val message: String
)

data class WhisperResponseMessage(
    val senderUuid: String,
    val targetName: String,
    val status: String
)
