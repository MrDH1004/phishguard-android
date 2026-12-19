package kr.phishguard.app.family

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsPolicyTest {
    @Test
    fun linkIsSuspicious() {
        val r = SmsPolicy.analyze("[CJ대한통운] 주소지 확인 필요 http://cj-kr.xyz/a1")
        assertTrue(r.suspicious)
        assertTrue(r.reasons.contains("인터넷 주소 포함"))
    }

    @Test
    fun bareDomainIsSuspicious() {
        assertTrue(SmsPolicy.analyze("모바일 청첩장 보내드려요 invite-card.top/abc").suspicious)
    }

    @Test
    fun twoKeywordsAreSuspicious() {
        val r = SmsPolicy.analyze("엄마 나 폰 액정 깨져서 이 번호로 연락해")
        assertTrue(r.suspicious)
    }

    @Test
    fun oneKeywordOnlyIsNotSuspicious() {
        val r = SmsPolicy.analyze("[CJ대한통운] 오늘 택배 도착 예정입니다")
        assertFalse(r.suspicious)
        assertEquals(1, r.reasons.size)
    }

    @Test
    fun normalCardAndBankTextIsNotSuspicious() {
        assertFalse(SmsPolicy.analyze("[Web발신] KB국민카드 해외 승인 USD 12.00 스타벅스").suspicious)
        assertFalse(SmsPolicy.analyze("[신한] 12/19 입금 300,000원 계좌 110-***-1234").suspicious)
    }

    @Test
    fun plainTextIsClean() {
        val r = SmsPolicy.analyze("저녁 먹었어? 이따 전화할게")
        assertFalse(r.suspicious)
        assertTrue(r.reasons.isEmpty())
    }

    @Test
    fun smsDoesNotPushOutOtherEvents() {
        fun ev(id: Long, type: String) = FamilyEvent(id, id, type, JSONObject())
        val snapshot = ev(1, FamilyEvent.TYPE_SNAPSHOT)
        val sms = (2L..200L).map { ev(it, FamilyEvent.TYPE_SMS) }
        val kept = FamilyPolicy.capEvents(listOf(snapshot) + sms, otherMax = 100, smsMax = 50)
        assertTrue(kept.contains(snapshot))
        assertEquals(50, kept.count { it.type == FamilyEvent.TYPE_SMS })
        assertEquals(200L, kept.last().id)
        assertEquals(kept.sortedBy { it.id }, kept)
    }
}
