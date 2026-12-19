package kr.phishguard.app.family

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread

/**
 * 부모 폰: 받은 문자를 자녀 폰으로 바로 넘긴다.
 * 문자 받기 권한(RECEIVE_SMS)을 부모 폰에서 직접 허용해야 동작한다. 허용하지 않으면 아무것도 보내지 않는다.
 * 보내지 못한 문자는 대기열에 두었다가 다음 동기화 때 다시 보낸다.
 */
object SmsRelay {
    private const val TAG = "PG-SmsRelay"
    private const val PREF = "family_sms_queue"
    private const val KEY = "queue"
    private const val QUEUE_MAX = 50
    private val lock = Any()

    fun enabled(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    /** 받은 문자 하나를 대기열에 넣는다. id는 재전송 시 서버가 하나로 합치는 데 쓴다 */
    fun enqueue(context: Context, from: String, body: String, ts: Long) {
        val r = SmsPolicy.analyze(body)
        val item = JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("from", from.take(SmsPolicy.MAX_SENDER))
            .put("body", body.take(SmsPolicy.MAX_BODY))
            .put("ts", ts)
            .put("suspicious", r.suspicious)
            .put("reasons", JSONArray(r.reasons))
        synchronized(lock) {
            val q = load(context)
            q.add(item)
            save(context, q.takeLast(QUEUE_MAX))
        }
    }

    /**
     * 대기열을 앞에서부터 보낸다. [send]가 예외를 던지면 거기서 멈추고 남은 것은 다음에.
     * 전송은 잠금 밖에서 한다 (문자 수신은 메인 스레드라 전송 중에 기다리면 안 됨).
     * 두 곳에서 동시에 보내 같은 문자가 두 번 가도 서버가 id로 하나로 합친다.
     */
    fun flush(context: Context, send: (JSONObject) -> Unit) {
        while (true) {
            val head = synchronized(lock) { load(context).firstOrNull() } ?: return
            send(head)
            val id = head.optString("id")
            val saved = synchronized(lock) { save(context, load(context).filterNot { it.optString("id") == id }) }
            // 저장에 실패하면 같은 문자를 끝없이 다시 보내게 되므로 멈춘다
            if (!saved) {
                Log.w(TAG, "대기열 저장 실패 — 다음에 다시")
                return
            }
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun load(context: Context): MutableList<JSONObject> {
        val raw = prefs(context).getString(KEY, null) ?: return mutableListOf()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.toMutableList()
        } catch (e: JSONException) {
            Log.w(TAG, "대기열 읽기 실패 — 비움", e)
            mutableListOf()
        }
    }

    private fun save(context: Context, q: List<JSONObject>): Boolean {
        val a = JSONArray()
        q.forEach { a.put(it) }
        return prefs(context).edit().putString(KEY, a.toString()).commit()
    }

    /** 연결이 끊기면 남은 문자를 지운다 */
    fun clear(context: Context) {
        synchronized(lock) { prefs(context).edit().remove(KEY).commit() }
    }
}

/** 문자 수신 브로드캐스트 (시스템만 보낼 수 있게 BROADCAST_SMS 권한으로 보호) */
class SmsRelayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext
        FamilyStore.ensureLoaded(app)
        val s = FamilyStore.state.value
        if (s.role != FamilyRole.PARENT || !s.paired) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (msgs.isNullOrEmpty()) return
        // 긴 문자는 여러 조각으로 온다 → 보낸 번호별로 이어 붙인다
        msgs.filterNotNull().groupBy { it.originatingAddress.orEmpty() }.forEach { (from, parts) ->
            val body = parts.joinToString("") { it.messageBody.orEmpty() }
            val ts = parts.first().timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
            SmsRelay.enqueue(app, from, body, ts)
        }
        // 브로드캐스트는 바로 끝낸다 (전송이 늦어도 기기의 다음 문자 수신을 막지 않게).
        // 부모 폰은 상시 서비스가 돌고 있어 프로세스가 유지된다. 도중에 죽어도 대기열이 남아 다음 동기화에서 보낸다
        thread(name = "pg-sms-relay", isDaemon = true) {
            try {
                FamilyReporter.flushSms(app)
            } catch (e: RuntimeException) {
                Log.e("PG-SmsRelay", "문자 전달 중 오류", e)
            }
        }
    }
}
