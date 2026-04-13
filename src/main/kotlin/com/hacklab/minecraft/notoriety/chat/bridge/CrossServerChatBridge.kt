package com.hacklab.minecraft.notoriety.chat.bridge

import com.hacklab.minecraft.notoriety.guild.service.GuildService
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.plugin.messaging.PluginMessageListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * クロスサーバーチャットブリッジ
 * Velocity Plugin Messaging Channel 経由でサーバー間のチャットを中継する
 */
class CrossServerChatBridge(
    private val plugin: JavaPlugin,
    private val guildService: GuildService
) : PluginMessageListener {

    companion object {
        const val CHANNEL = "notoriety:chat"
    }

    /** ウィスパーの返信先（UUID → 相手のUUID + 名前） */
    val lastWhisperFrom = ConcurrentHashMap<UUID, WhisperPartner>()

    /** ウィスパー送信の確認待ちコールバック */
    private val whisperCallbacks = ConcurrentHashMap<String, (Boolean, String) -> Unit>()

    fun register() {
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL)
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, this)
        plugin.logger.info("Cross-server chat bridge registered on channel: $CHANNEL")
    }

    fun unregister() {
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, CHANNEL)
        Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL)
    }

    // === 送信 ===

    fun sendGuildChat(guildId: Long, senderUuid: UUID, senderName: String, message: String) {
        val data = ChatMessageCodec.encodeGuildChat(guildId, senderUuid.toString(), senderName, message)
        sendPluginMessage(data)
    }

    fun sendGovGuildChat(guildId: Long, senderUuid: UUID, senderName: String, message: String) {
        val data = ChatMessageCodec.encodeGuildChat(guildId, senderUuid.toString(), senderName, message, isGovernment = true)
        sendPluginMessage(data)
    }

    /**
     * クロスサーバーウィスパーを送信
     * @param callback 配信結果コールバック (delivered: Boolean, targetName: String)
     */
    fun sendWhisper(
        sender: Player,
        targetName: String,
        message: String,
        callback: (Boolean, String) -> Unit
    ) {
        val data = ChatMessageCodec.encodeWhisper(
            sender.uniqueId.toString(),
            sender.name,
            targetName,
            message
        )

        // コールバックを登録（タイムアウト付き）
        val callbackKey = "${sender.uniqueId}:$targetName"
        whisperCallbacks[callbackKey] = callback

        // 3秒後にタイムアウト
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            whisperCallbacks.remove(callbackKey)?.invoke(false, targetName)
        }, 60L) // 3秒 = 60 ticks

        sendPluginMessage(data)
    }

    // === 受信 ===

    override fun onPluginMessageReceived(channel: String, player: Player, data: ByteArray) {
        if (channel != CHANNEL) return

        // メインスレッドで処理
        Bukkit.getScheduler().runTask(plugin, Runnable {
            try {
                val type = ChatMessageCodec.decodeType(data)
                when (type) {
                    ChatMessageCodec.TYPE_GUILD_CHAT,
                    ChatMessageCodec.TYPE_GOV_GUILD_CHAT -> handleGuildChatReceived(data)
                    ChatMessageCodec.TYPE_WHISPER -> handleWhisperReceived(data)
                    ChatMessageCodec.TYPE_WHISPER_RESPONSE -> handleWhisperResponseReceived(data)
                }
            } catch (e: Exception) {
                plugin.logger.warning("Failed to handle cross-server chat message: ${e.message}")
            }
        })
    }

    private fun handleGuildChatReceived(data: ByteArray) {
        val msg = ChatMessageCodec.decodeGuildChat(data)
        val senderUuid = UUID.fromString(msg.senderUuid)

        // 自分のサーバーで送信したメッセージは無視（送信元がローカルにいる場合）
        if (Bukkit.getPlayer(senderUuid) != null) return

        // ギルドのローカルメンバーを取得して配信
        val members = guildService.getMembers(msg.guildId, 0, 1000)
        val formattedMessage = Component.text(msg.message)

        members.forEach { member ->
            // 送信者自身は除外
            if (member.playerUuid != senderUuid) {
                Bukkit.getPlayer(member.playerUuid)?.sendMessage(formattedMessage)
            }
        }
    }

    private fun handleWhisperReceived(data: ByteArray) {
        val msg = ChatMessageCodec.decodeWhisper(data)
        val senderUuid = UUID.fromString(msg.senderUuid)
        val target = Bukkit.getPlayer(msg.targetName) ?: return

        // 受信者にメッセージを表示
        val fromMessage = Component.text("[From ")
            .color(NamedTextColor.LIGHT_PURPLE)
            .decoration(TextDecoration.ITALIC, true)
            .append(Component.text(msg.senderName).color(NamedTextColor.WHITE))
            .append(Component.text("] ").color(NamedTextColor.LIGHT_PURPLE))
            .append(Component.text(msg.message).color(NamedTextColor.WHITE)
                .decoration(TextDecoration.ITALIC, false))

        target.sendMessage(fromMessage)

        // 返信先を記録
        lastWhisperFrom[target.uniqueId] = WhisperPartner(senderUuid, msg.senderName)

        // コンソールログ
        plugin.logger.info("[Whisper/Cross] ${msg.senderName} -> ${target.name}: ${msg.message}")
    }

    private fun handleWhisperResponseReceived(data: ByteArray) {
        val msg = ChatMessageCodec.decodeWhisperResponse(data)
        val senderUuid = UUID.fromString(msg.senderUuid)
        val sender = Bukkit.getPlayer(senderUuid) ?: return

        val callbackKey = "${msg.senderUuid}:${msg.targetName}"
        val callback = whisperCallbacks.remove(callbackKey)

        if (callback != null) {
            callback(msg.status == ChatMessageCodec.STATUS_DELIVERED, msg.targetName)
        } else {
            // コールバックがなくても（タイムアウト済み等）レスポンスを処理
            if (msg.status == ChatMessageCodec.STATUS_NOT_FOUND) {
                sender.sendMessage(Component.text("Player '${msg.targetName}' is not online")
                    .color(NamedTextColor.RED))
            }
        }
    }

    private fun sendPluginMessage(data: ByteArray) {
        // Plugin Messaging は最低1人のプレイヤーが必要
        val player = Bukkit.getOnlinePlayers().firstOrNull() ?: return
        player.sendPluginMessage(plugin, CHANNEL, data)
    }

    fun onPlayerQuit(playerUuid: UUID) {
        lastWhisperFrom.remove(playerUuid)
    }
}

data class WhisperPartner(
    val uuid: UUID,
    val name: String
)
