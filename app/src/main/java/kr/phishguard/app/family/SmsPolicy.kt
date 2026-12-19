package kr.phishguard.app.family

/**
 * 부모 폰이 받은 문자를 자녀에게 보낼 때 붙이는 "의심" 표시. 판정은 참고용이고 문자는 의심 여부와 상관없이 모두 보낸다.
 */
object SmsPolicy {
    const val MAX_BODY = 1000
    const val MAX_SENDER = 40

    private val URL = Regex("""(https?://|www\.)\S+|\b[a-z0-9-]+\.(kr|com|net|me|ly|io|xyz|top|cc|co|link|site|shop|app)(/\S*)?\b""", RegexOption.IGNORE_CASE)

    /**
     * 피싱 문자에 자주 나오는 말. 하나라도 있으면 이유에 넣는다.
     * 카드·은행 정상 안내에 늘 나오는 말(결제·승인·입금·계좌·해외)은 넣지 않는다 — 넣으면 정상 문자가 자주 '의심'이 된다
     */
    private val KEYWORDS = listOf(
        "택배", "배송", "주소지", "주소 불일치", "환불", "대출", "저금리", "검찰", "경찰", "금융감독원",
        "본인확인", "부고", "청첩장", "초대장", "과태료", "범칙금", "미납",
        "원격", "앱 설치", "엄마", "아빠", "액정", "카톡 안",
    )

    data class Result(val suspicious: Boolean, val reasons: List<String>)

    fun analyze(body: String): Result {
        val reasons = mutableListOf<String>()
        if (URL.containsMatchIn(body)) reasons += "인터넷 주소 포함"
        val hits = KEYWORDS.filter { body.contains(it) }
        if (hits.isNotEmpty()) reasons += "주의 단어: " + hits.take(3).joinToString(", ")
        // 주소가 있으면 그것만으로 의심 (스미싱은 대부분 링크로 앱 설치를 유도). 단어만 있으면 둘 이상일 때
        val suspicious = reasons.contains("인터넷 주소 포함") || hits.size >= 2
        return Result(suspicious, reasons)
    }
}
