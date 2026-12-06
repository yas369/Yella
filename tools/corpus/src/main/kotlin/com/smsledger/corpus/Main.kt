package com.smsledger.corpus

import com.smsledger.core.sms.ParseResult
import com.smsledger.core.sms.TransactionParser
import java.io.File

/** Locally labeled TSV, one example per line: Debit|Credit|Skip, integer paise, SMS body. */
fun main(args: Array<String>) {
    require(args.size == 2 && args[0] == "benchmark") { "Usage: benchmark <labeled.tsv> (direction, paise, body; tab-separated)" }
    var correct = 0
    var predicted = 0
    var expected = 0
    var examples = 0
    File(args[1]).useLines { lines -> lines.filter { it.isNotBlank() }.forEach { line ->
        val parts = line.split('\t', limit = 3)
        require(parts.size == 3 && parts[0] in setOf("Debit", "Credit", "Skip")) { "Invalid label on line ${examples + 1}" }
        val paise = parts[1].toLong()
        val result = TransactionParser.parse(parts[2]) as? ParseResult.Parsed
        examples++
        if (parts[0] != "Skip") expected++
        if (result != null) predicted++
        if (result != null && result.direction.name == parts[0] && result.amountPaise == paise) correct++
    } }
    fun rate(n: Int) = if (n == 0) "n/a" else "%.2f%%".format(java.util.Locale.ROOT,correct * 100.0 / n)
    println("Parser examples=$examples exact=$correct predicted=$predicted expected=$expected precision=${rate(predicted)} recall=${rate(expected)}")
}
