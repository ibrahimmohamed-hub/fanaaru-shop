package mv.fanaaru.bmlalerts

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.min

object Recorder {
    private data class OpenJob(val id: String, val no: String, val cid: String, val cust: String, val bal: Double, val acct: Int, val acctName: String)

    /** True when the alert mentions a job number such as NOL-012, written as NOL 12, nol-012 or NOL12. */
    private fun jobInText(no: String, t: String): Boolean {
        val m = Regex("^([A-Za-z]+)-?0*(\\d+)([a-z]?)$", RegexOption.IGNORE_CASE).find(no) ?: return false
        val (pre, n, suf) = m.destructured
        return Regex("(^|[^A-Za-z0-9])" + pre + "\\s*-?\\s*0*" + n + suf + "(?![0-9a-z])", RegexOption.IGNORE_CASE).containsMatchIn(t)
    }

    fun money(v: Double) = String.format(java.util.Locale.US, "%,.2f Rf", v)

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(20)

    private fun num(v: Any?) = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull() ?: 0.0; else -> 0.0 }

    /** Sends an alert to the shop records. Returns false if it must be tried again later. */
    suspend fun handle(c: Context, raw: String, pkg: String, key: String = ""): Boolean {
        val p = Parser.parse(raw)
        if (p.amount <= 0) { Store.log(c, "Skipped (no amount): $raw"); return true }
        if (!p.credit) { Store.log(c, "Skipped (not money in): $raw"); return true }
        if (FirebaseAuth.getInstance().currentUser == null) {
            Alerts.show(c, "${money(p.amount)} received — not recorded", "Open Fanaaru BML Alerts and sign in. It will be sent after sign-in.")
            Store.log(c, "Waiting for sign-in: $raw")
            return false
        }
        val db = FirebaseFirestore.getInstance()
        val id = if (p.ref.isNotEmpty()) "ref-" + p.ref.uppercase().replace(Regex("[^A-Z0-9-]"), "") else if (key.isNotEmpty()) "n-" + sha1(raw + "|" + key) else "h-" + sha1(raw + (System.currentTimeMillis() / 60000))
        val tref = db.collection("transfers").document(id)
        try {
            if (tref.get().await().exists()) { Store.log(c, "Already recorded: ${p.ref.ifEmpty { id }}"); return true }
            val shop = db.collection("config").document("shop").get().await()
            @Suppress("UNCHECKED_CAST")
            val accts = (shop.get("accounts") as? List<Map<String, Any?>>)
                ?.map { (it["name"] as? String ?: "") to (it["no"] as? String ?: "") } ?: emptyList()
            val ai = Parser.account(raw, accts.map { it.second })
            val acctName = if (ai >= 0) accts[ai].first else ""
            // Only the shop's own accounts: skip money that went into any other account (e.g. a personal one).
            val hasAcctNo = Regex("""[\dXx*•]{6,}""").containsMatchIn(raw)
            if (ai < 0 && accts.any { it.second.filter { ch -> ch.isDigit() }.length >= 4 } && (hasAcctNo || shop.getBoolean("shopOnlyStrict") == true)) {
                Store.log(c, "Skipped (not a shop account): ${raw.take(80)}"); return true
            }
            val autoRecord = shop.getBoolean("autoRecord") == true
            val remarks = Regex("(?:remarks?|purpose|narration|description)\\s*[:\\-]?\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
                .find(raw)?.groupValues?.get(1)?.trim() ?: ""
            val now = LocalDateTime.now()
            val date = now.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val time = now.format(DateTimeFormatter.ofPattern("HH:mm"))
            val rec = hashMapOf<String, Any>(
                "raw" to raw, "amount" to p.amount, "ref" to p.ref, "sender" to p.sender,
                "pkg" to pkg, "date" to date, "time" to time, "ts" to System.currentTimeMillis(),
                "acctName" to acctName, "remarks" to remarks
            )
            if (p.ref.isNotEmpty() &&
                !db.collection("payments").whereEqualTo("ref", p.ref).limit(1).get().await().isEmpty
            ) {
                rec["status"] = "duplicate"; tref.set(rec).await()
                Store.log(c, "Reference ${p.ref} was already entered by hand")
                return true
            }
            val open = db.collection("jobs").whereIn("status", listOf("pending", "progress", "ready")).get().await()
                .documents.map {
                    OpenJob(it.id, it.getString("no") ?: "", it.getString("cid") ?: "", it.getString("custName") ?: "",
                        num(it.get("total")) - num(it.get("paid")),
                        num(it.get("acct")).toInt(), it.getString("acctName") ?: "")
                }.filter { it.bal > 0.005 }

            var match: OpenJob? = null
            var why = ""
            if (p.jobNo.isNotEmpty()) open.firstOrNull { it.no == p.jobNo }?.let { match = it; why = "job number in remarks" }
            if (match == null) open.firstOrNull { jobInText(it.no, raw) }?.let { match = it; why = "job number in remarks" }
            if (match == null) {
                var same = open.filter { abs(it.bal - p.amount) < 0.01 }
                if (ai >= 0 && same.size > 1) same.filter { it.acct == ai }.let { if (it.isNotEmpty()) same = it }
                if (same.size == 1) { match = same[0]; why = "only job with this balance" }
                else if (same.size > 1 && p.sender.isNotEmpty()) {
                    val words = p.sender.lowercase().split(Regex("\\s+")).filter { it.length > 2 }
                    val byName = same.filter { j -> words.any { j.cust.lowercase().contains(it) } }
                    if (byName.size == 1) { match = byName[0]; why = "balance and customer name" }
                }
            }

            val m = match
            val head = if (acctName.isEmpty()) "" else "$acctName: "
            if (m != null && !autoRecord) {
                rec["status"] = "unmatched"; rec["suggestJobId"] = m.id; rec["suggestJobNo"] = m.no; rec["suggestWhy"] = why
                tref.set(rec).await()
                Alerts.show(c, "$head${money(p.amount)} received", listOf(
                    "From ${p.sender.ifEmpty { "unknown sender" }}", if (remarks.isNotEmpty()) "Remarks: $remarks" else "",
                    "Looks like ${m.no} (${m.cust})", "Waiting to be matched in the portal").filter { it.isNotEmpty() }.joinToString(" · "))
                Store.log(c, "Saved ${money(p.amount)} for matching (suggested ${m.no})")
            } else if (m != null) {
                val pay = min(p.amount, m.bal)
                val batch = db.batch()
                batch.set(db.collection("payments").document(), hashMapOf(
                    "jobId" to m.id, "cid" to m.cid, "amount" to pay, "acctName" to acctName.ifEmpty { m.acctName }, "meth" to "Transfer", "ref" to p.ref,
                    "sender" to p.sender, "date" to date, "ts" to System.currentTimeMillis(), "auto" to true
                ))
                batch.update(db.collection("jobs").document(m.id), "paid", FieldValue.increment(pay))
                rec["status"] = "matched"; rec["jobId"] = m.id; rec["jobNo"] = m.no; rec["why"] = why
                batch.set(tref, rec)
                batch.commit().await()
                val extra = if (p.amount > m.bal + 0.005) " · ${money(p.amount - m.bal)} more than the balance" else ""
                Alerts.show(c, "${acctName.ifEmpty { m.acctName }.let { if (it.isEmpty()) "" else "$it: " }}${money(p.amount)} received → ${m.no}", "${m.cust} · recorded automatically ($why)$extra")
                Store.log(c, "Recorded ${money(pay)} on ${m.no} ($why)")
            } else {
                rec["status"] = "unmatched"; tref.set(rec).await()
                Alerts.show(c, "$head${money(p.amount)} received", listOf(
                    "From ${p.sender.ifEmpty { "unknown sender" }}", if (remarks.isNotEmpty()) "Remarks: $remarks" else "",
                    "Waiting to be matched in the portal").filter { it.isNotEmpty() }.joinToString(" · "))
                Store.log(c, "Needs matching: ${money(p.amount)} from ${p.sender.ifEmpty { "?" }}")
            }
            return true
        } catch (e: Exception) {
            Store.log(c, "Could not send (${e.javaClass.simpleName}): will retry")
            return false
        }
    }

    suspend fun retryPending(c: Context) {
        for ((pk, raw) in Store.takePending(c)) {
            val pkg = pk.substringBefore('\u001D'); val key = pk.substringAfter('\u001D', "")
            if (!handle(c, raw, pkg, key)) Store.addPending(c, raw, pk)
        }
    }
}
