package mv.fanaaru.bmlalerts

data class Parsed(
    val amount: Double,
    val ref: String,
    val sender: String,
    val jobNo: String,
    val credit: Boolean,
)

/** Reads a BML alert. Kept in step with bmlParse() in the portal. */
object Parser {
    private val ic = RegexOption.IGNORE_CASE
    private val amount1 = Regex("""(?:MVR|MRF|Rf|Rufiyaa)\.?\s*([\d,]+(?:\.\d{1,2})?)""", ic)
    private val amount2 = Regex("""([\d,]+\.\d{2})\s*(?:MVR|Rf)""", ic)
    private val refRx = Regex("""(?:ref(?:erence)?(?:\s*no)?|txn(?:\s*id)?|transaction(?:\s*id)?)\s*[.:#]?\s*([A-Z0-9][A-Z0-9-]{4,})""", ic)
    private val fromRx = Regex("""from\s+([A-Za-z][A-Za-z .'-]{1,40}?)(?=\s+(?:to|on|ref|for|at|in|via)\b|[.,;\n(]|\s+\d|${'$'})""", ic)
    private val jobRx = Regex("""\bJ\s*-?\s*(\d{1,5})\b""", ic)
    private val creditRx = Regex("""\b(received|credited|credit|deposited|deposit|incoming)\b""", ic)
    private val debitRx = Regex("""\b(debited|sent to|paid to|purchase|withdrawn|withdrawal|transferred to|spent)\b""", ic)

    private val acctTok = Regex("""[\dXx*•]{6,}""")

    /** Which of the shop's account numbers the alert mentions, or -1. Handles masked numbers like 7730XXXXX2222. */
    fun account(text: String, numbers: List<String>): Int {
        val toks = acctTok.findAll(text).map { it.value }.toList()
        numbers.forEachIndexed { i, raw ->
            val n = raw.filter { it.isDigit() }
            if (n.length < 4) return@forEachIndexed
            for (k in toks) {
                if (k.filter { it.isDigit() } == n) return i
                val tl = Regex("""\d+$""").find(k)?.value ?: ""
                val hd = Regex("""^\d+""").find(k)?.value ?: ""
                if (k.any { it == 'X' || it == 'x' || it == '*' || it == '•' } && tl.length >= 3 && n.endsWith(tl) && n.startsWith(hd)) return i
            }
        }
        return -1
    }

    fun parse(text: String): Parsed {
        val a = (amount1.find(text) ?: amount2.find(text))?.groupValues?.get(1)
        val amount = a?.replace(",", "")?.toDoubleOrNull() ?: 0.0
        val ref = refRx.find(text)?.groupValues?.get(1) ?: ""
        val sender = fromRx.find(text)?.groupValues?.get(1)?.trim() ?: ""
        val job = jobRx.find(text)?.groupValues?.get(1)?.let { "J-" + it.padStart(4, '0') } ?: ""
        val credit = creditRx.containsMatchIn(text) && !debitRx.containsMatchIn(text)
        return Parsed(Math.round(amount * 100) / 100.0, ref, sender, job, credit)
    }
}
