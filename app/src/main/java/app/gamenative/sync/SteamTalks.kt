package app.gamenative.sync

import android.content.Context
import android.net.Uri
import app.gamenative.data.SteamFriend
import `in`.dragonbra.javasteam.enums.EChatEntryType
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesFriendmessagesSteamclient.CFriendMessages_AckMessage_Notification
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesFriendmessagesSteamclient.CFriendMessages_GetRecentMessages_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesFriendmessagesSteamclient.CFriendMessages_IncomingMessage_Notification
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesFriendmessagesSteamclient.CFriendMessages_SendMessage_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesFriendmessagesSteamclient.CFriendsMessages_GetActiveMessageSessions_Request
import `in`.dragonbra.javasteam.rpc.service.FriendMessages
import `in`.dragonbra.javasteam.rpc.service.FriendMessagesClient
import `in`.dragonbra.javasteam.steam.handlers.steamunifiedmessages.SteamUnifiedMessages
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * What the user and their friends on Steam write to each other, for the home screen they let in (see FriendSharing).
 * Messages go through as Steam has them, with its markup. Nothing of them is kept on the device.
 */
object SteamTalks {
    /** A message: who wrote it, when, and its number among those of the same second. */
    class Line(val time: Long, val ordinal: Int, val mine: Boolean, val text: String, val signs: List<Sign> = emptyList())
    class Sign(val sign: String, val count: Int, val mine: Boolean)
    /** A talk with one friend. What was written until [seen] the user has read. */
    private class Talk(val time: Long, val seen: Long, val unread: Int, val last: Line? = null) {
        fun but(time: Long = this.time, seen: Long = this.seen, unread: Int = this.unread, last: Line? = this.last) = Talk(time, seen, unread, last)
    }

    private const val FIRST = 76561197960265728L // the SteamID of the account with the number 0
    private const val SHOWN = 25
    private const val LIST_MS = 5 * 60_000L
    private const val WRITES_MS = 10_000L

    @Volatile private var service: FriendMessages? = null
    private val talks = ConcurrentHashMap<Long, Talk>()
    private val writing = ConcurrentHashMap<Long, Long>()
    @Volatile private var listedAt = 0L

    fun address(context: Context): Uri = Uri.parse("content://${context.packageName}.steam-friends/talks")

    /** Listens on a new connection. Whoever shows the talks is told that there is something new, not what. */
    fun attach(messages: SteamUnifiedMessages, callbacks: CallbackManager, context: Context): List<Closeable> {
        clear()
        service = messages.createService(FriendMessages::class.java)
        messages.createService(FriendMessagesClient::class.java)
        val app = context.applicationContext
        fun told() = app.contentResolver.notifyChange(address(app), null)
        return listOf(
            callbacks.subscribeServiceNotification<FriendMessagesClient, CFriendMessages_IncomingMessage_Notification.Builder> { news ->
                news.body.run { if (heard(steamidFriend, chatEntryType, message, rtime32ServerTimestamp.toUInt().toLong(), ordinal, localEcho)) told() }
            },
            callbacks.subscribeServiceNotification<FriendMessagesClient, CFriendMessages_AckMessage_Notification.Builder> { news ->
                news.body.run { read(steamidPartner, timestamp.toUInt().toLong()) }
                told()
            },
        )
    }
    fun clear() {
        service = null
        talks.clear()
        writing.clear()
        listedAt = 0
    }

    /** False for what nobody shows. */
    internal fun heard(friend: Long, kind: Int, text: String, time: Long, ordinal: Int, mine: Boolean, now: Long = System.currentTimeMillis()): Boolean = when (kind) {
        EChatEntryType.Typing.code() -> { if (!mine) writing[friend] = now; !mine }
        EChatEntryType.ChatMsg.code() -> {
            writing.remove(friend)
            val line = Line(time, ordinal, mine, text)
            talks.compute(friend) { _, talk ->
                // An answer from another device: then all before it was read there.
                (talk ?: Talk(0, 0, 0)).run { but(time = maxOf(this.time, time), seen = if (mine) time else seen, unread = if (mine) 0 else unread + 1, last = line) }
            }
            true
        }
        else -> false
    }
    internal fun read(friend: Long, until: Long) { talks.computeIfPresent(friend) { _, talk -> if (until >= talk.time) talk.but(seen = until, unread = 0) else talk.but(seen = maxOf(talk.seen, until)) } }
    /** Steam's own list of the talks. The words of the last message aren't in it. */
    internal fun listed(friend: Long, time: Long, seen: Long, unread: Int) {
        talks.compute(friend) { _, talk -> Talk(time, seen, unread, talk?.last?.takeIf { it.time >= time }) }
    }
    internal fun last(friend: Long, line: Line) { talks.computeIfPresent(friend) { _, talk -> if ((talk.last?.time ?: 0) <= line.time) talk.but(last = line) else talk } }

    /** The talks with [friends], the newest first. */
    internal fun json(friends: Map<Long, SteamFriend>, now: Long = System.currentTimeMillis()): String = JSONObject().put("talks", JSONArray(shown(friends).map { (id, talk) ->
        JSONObject(FriendSharing.json(id, friends.getValue(id)).toString()).put("time", talk.time).put("seen", talk.seen).put("unread", talk.unread)
            .put("writes", now - (writing[id] ?: 0) < WRITES_MS).put("last", talk.last?.let(::json))
    })).put("friends", JSONArray(friends.filterKeys { !talks.containsKey(it) }.map { (id, friend) -> FriendSharing.json(id, friend) })).toString()
    private fun shown(friends: Map<Long, SteamFriend>) = talks.entries.filter { it.key in friends && it.value.time > 0 }.sortedByDescending { it.value.time }.take(SHOWN).map { it.key to it.value }
    internal fun json(line: Line): JSONObject = JSONObject().put("time", line.time).put("ordinal", line.ordinal).put("mine", line.mine).put("text", line.text)
        .put("signs", JSONArray(line.signs.map { JSONObject().put("sign", it.sign).put("count", it.count).put("mine", it.mine) }))

    // ---- asked by the home screen

    suspend fun all(me: Long, friends: Map<Long, SteamFriend>): String {
        val service = service ?: return json(friends)
        val now = System.currentTimeMillis()
        if (now - listedAt > LIST_MS) {
            val answer = service.getActiveMessageSessions(CFriendsMessages_GetActiveMessageSessions_Request.newBuilder().setLastmessageSince(0).setOnlySessionsWithMessages(true).build()).await()
            if (answer.result == EResult.OK) {
                listedAt = now
                answer.body.messageSessionsList.forEach { listed(FIRST + it.accountidFriend.toUInt().toLong(), it.lastMessage.toUInt().toLong(), it.lastView.toUInt().toLong(), it.unreadMessageCount) }
            }
        }
        coroutineScope {
            shown(friends).filter { it.second.last == null }.map { (id, _) -> async { runCatching { lines(service, me, id, 1).first.lastOrNull()?.let { last(id, it) } }.onFailure { Timber.w(it, "No last message") } } }.awaitAll()
        }
        return json(friends)
    }

    /** What was written before [time], the newest last, and whether there is more. */
    suspend fun one(me: Long, friend: Long, time: Long, ordinal: Int): String? = service?.let { lines(it, me, friend, 50, time, ordinal) }
        ?.let { (lines, more) -> JSONObject().put("lines", JSONArray(lines.map(::json))).put("more", more).toString() }
    private suspend fun lines(service: FriendMessages, me: Long, friend: Long, count: Int, time: Long = 0, ordinal: Int = 0): Pair<List<Line>, Boolean> {
        val answer = service.getRecentMessages(
            CFriendMessages_GetRecentMessages_Request.newBuilder().setSteamid1(friend).setSteamid2(me).setCount(count).setMostRecentConversation(false).setRtime32StartTime(0).setBbcodeFormat(true)
                .setStartOrdinal(0).setTimeLast(if (time > 0) time.toInt() else Int.MAX_VALUE).setOrdinalLast(ordinal).build(),
        ).await()
        check(answer.result == EResult.OK) { "Steam says ${answer.result}" }
        val own = (me - FIRST).toInt()
        return answer.body.messagesList.map { m ->
            Line(m.timestamp.toUInt().toLong(), m.ordinal, m.accountid == own, m.message, m.reactionsList.map { Sign(it.reaction, it.reactorsCount, own in it.reactorsList) })
        }.sortedWith(compareBy({ it.time }, { it.ordinal })) to answer.body.moreAvailable
    }

    suspend fun write(friend: Long, text: String): String? {
        // Brackets would be markup, but the user wrote text.
        val plain = text.replace("[", "\\[")
        val answer = service?.sendMessage(
            CFriendMessages_SendMessage_Request.newBuilder().setSteamid(friend).setChatEntryType(EChatEntryType.ChatMsg.code()).setMessage(plain)
                .setContainsBbcode(true).setEchoToSender(false).build(),
        )?.await() ?: return null
        if (answer.result != EResult.OK) return null
        val line = answer.body.run { Line(serverTimestamp.toUInt().toLong(), ordinal, true, modifiedMessage.ifEmpty { plain }) }
        heard(friend, EChatEntryType.ChatMsg.code(), line.text, line.time, line.ordinal, mine = true)
        return json(line).toString()
    }
    suspend fun writes(friend: Long) {
        service?.sendMessage(CFriendMessages_SendMessage_Request.newBuilder().setSteamid(friend).setChatEntryType(EChatEntryType.Typing.code()).build())?.await()
    }
    fun seen(friend: Long, until: Long) {
        service?.ackMessage(CFriendMessages_AckMessage_Notification.newBuilder().setSteamidPartner(friend).setTimestamp(until.toInt()).build())
        read(friend, until)
    }
}
