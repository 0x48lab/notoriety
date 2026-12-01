package com.hacklab.minecraft.notoriety.relay

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import org.slf4j.Logger
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Notoriety クロスサーバーチャット中継プラグイン (Velocity)
 *
 * Paper サーバー間のギルドチャット・ウィスパーを中継する。
 * ステートレス設計 — ギルドDBへのアクセスは行わない。
 */
@Plugin(
    id = "notoriety-relay",
    name = "NotorietyRelay",
    version = "1.0.0",
    description = "Cross-server chat relay for Notoriety plugin",
    authors = ["hacklab"]
)
class NotorietyRelay @Inject constructor(
    private val server: ProxyServer,
    private val logger: Logger
) {

    companion object {
        val CHANNEL: MinecraftChannelIdentifier = MinecraftChannelIdentifier.from("notoriety:chat")

        const val TYPE_GUILD_CHAT = "GUILD_CHAT"
        const val TYPE_GOV_GUILD_CHAT = "GOV_GUILD_CHAT"
        const val TYPE_WHISPER = "WHISPER"
        const val TYPE_WHISPER_RESPONSE = "WHISPER_RESPONSE"

        const val STATUS_DELIVERED = "DELIVERED"
        const val STATUS_NOT_FOUND = "NOT_FOUND"
    }

    @Subscribe
    fun onProxyInitialize(event: ProxyInitializeEvent) {
        server.channelRegistrar.register(CHANNEL)
        logger.info("NotorietyRelay registered channel: ${CHANNEL.id}")
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != CHANNEL) return

        // イベントを消費（他のプラグインに伝搬させない）
        event.result = PluginMessageEvent.ForwardResult.handled()

        val source = event.source
        if (source !is com.velocitypowered.api.proxy.ServerConnection) return

        val sourceServer = source.server
        val data = event.data

        try {
            val type = readType(data)
            when (type) {
                TYPE_GUILD_CHAT, TYPE_GOV_GUILD_CHAT -> handleGuildChat(sourceServer, data)
                TYPE_WHISPER -> handleWhisper(sourceServer, data)
                else -> logger.warn("Unknown message type: $type")
            }
        } catch (e: Exception) {
            logger.error("Failed to handle plugin message: ${e.message}", e)
        }
    }

    /**
     * ギルドチャット: 送信元以外の全サーバーにbroadcast
     */
    private fun handleGuildChat(
        sourceServer: com.velocitypowered.api.proxy.server.RegisteredServer,
        data: ByteArray
    ) {
        server.allServers
            .filter { it != sourceServer }
            .forEach { targetServer ->
                if (targetServer.playersConnected.isNotEmpty()) {
                    targetServer.sendPluginMessage(CHANNEL, data)
                }
            }
    }

    /**
     * ウィスパー: ターゲットプレイヤーのサーバーに転送
     */
    private fun handleWhisper(
        sourceServer: com.velocitypowered.api.proxy.server.RegisteredServer,
        data: ByteArray
    ) {
        val msg = readWhisper(data)

        val targetPlayer = server.getPlayer(msg.targetName).orElse(null)

        if (targetPlayer != null && targetPlayer.currentServer.isPresent) {
            val targetServer = targetPlayer.currentServer.get().server
            // ウィスパーメッセージをターゲットサーバーに転送
            targetServer.sendPluginMessage(CHANNEL, data)

            // DELIVERED レスポンスを送信元に返す
            val response = encodeWhisperResponse(msg.senderUuid, msg.targetName, STATUS_DELIVERED)
            sourceServer.sendPluginMessage(CHANNEL, response)

            logger.info("[Whisper] ${msg.senderName} -> ${msg.targetName} (delivered)")
        } else {
            // NOT_FOUND レスポンスを送信元に返す
            val response = encodeWhisperResponse(msg.senderUuid, msg.targetName, STATUS_NOT_FOUND)
            sourceServer.sendPluginMessage(CHANNEL, response)

            logger.info("[Whisper] ${msg.senderName} -> ${msg.targetName} (not found)")
        }
    }

    // === バイナリ読み書き ===

    private fun readType(data: ByteArray): String {
        return DataInputStream(ByteArrayInputStream(data)).use { it.readUTF() }
    }

    private fun readWhisper(data: ByteArray): WhisperData {
        return DataInputStream(ByteArrayInputStream(data)).use { inp ->
            inp.readUTF() // skip type
            WhisperData(
                senderUuid = inp.readUTF(),
                senderName = inp.readUTF(),
                targetName = inp.readUTF(),
                message = inp.readUTF()
            )
        }
    }

    private fun encodeWhisperResponse(
        senderUuid: String,
        targetName: String,
        status: String
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeUTF(TYPE_WHISPER_RESPONSE)
            out.writeUTF(senderUuid)
            out.writeUTF(targetName)
            out.writeUTF(status)
        }
        return baos.toByteArray()
    }

    private data class WhisperData(
        val senderUuid: String,
        val senderName: String,
        val targetName: String,
        val message: String
    )
}
