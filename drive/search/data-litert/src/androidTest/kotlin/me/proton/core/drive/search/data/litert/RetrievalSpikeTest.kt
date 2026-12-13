/*
 * Copyright (c) 2026 Proton AG.
 * This file is part of Proton Core.
 *
 * Proton Core is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Proton Core is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Proton Core.  If not, see <https://www.gnu.org/licenses/>.
 */

package me.proton.core.drive.search.data.litert

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * How often the model finds the right file from its name alone, per backend and document format.
 * Every name and query is made up. Results are printed, not asserted: they are for choosing settings.
 */
class RetrievalSpikeTest {

    private val factory = LiteRtTextEmbedderFactory(InstrumentationRegistry.getInstrumentation().targetContext)

    private class Entry(val parent: String?, val name: String)

    private class Query(val text: String, vararg val relevant: String)

    private fun words(name: String) = name.replace(Regex("[_\\-.]+"), " ")

    private val formats: List<Pair<String, (Entry) -> String>> = listOf(
        "parent+words" to { e -> "title: ${e.parent ?: "none"} | text: ${words(e.name)}" },
        "words" to { e -> "title: none | text: ${words(e.name)}" },
        "raw" to { e -> "title: none | text: ${e.name}" },
    )

    @Test
    fun retrieval() {
        val generic = File("/data/local/tmp/smartsearch", "embeddinggemma-2-text-270m.litertlm")
        val precompiled = File("/data/local/tmp/smartsearch", "embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm")
        assumeTrue("models not pushed", generic.canRead() && precompiled.canRead())
        listOf(ComputeBackend.CPU to generic, ComputeBackend.NPU to precompiled).forEach { (backend, model) ->
            factory.create(model.path, backend).use { embedder ->
                val queries = QUERIES.map { query -> embedder.embed("task: search result | query: ${query.text}") }
                formats.forEach { (format, document) ->
                    val documents = FILES.map { entry -> embedder.embed(document(entry)) }
                    report("$backend $format", queries, documents)
                }
            }
        }
    }

    private fun report(label: String, queries: List<FloatArray>, documents: List<FloatArray>) {
        val relevantScores = mutableListOf<Float>()
        val otherScores = mutableListOf<Float>()
        val firstRanks = QUERIES.mapIndexed { q, query ->
            val scored = FILES.indices.map { i -> FILES[i].name to dot(queries[q], documents[i]) }
                .sortedByDescending { it.second }
            scored.forEach { (name, score) ->
                if (name in query.relevant) relevantScores += score else otherScores += score
            }
            scored.indexOfFirst { it.first in query.relevant } + 1
        }
        relevantScores.sort()
        otherScores.sort()
        log(
            "$label: top1=${firstRanks.count { it == 1 }} top3=${firstRanks.count { it <= 3 }} " +
                "top5=${firstRanks.count { it <= 5 }} of ${QUERIES.size} " +
                "mrr=${"%.3f".format(firstRanks.sumOf { 1.0 / it } / QUERIES.size)} ranks=$firstRanks"
        )
        log("$label: relevant ${percentiles(relevantScores)} other ${percentiles(otherScores)}")
        log(
            "$label: kept by floor " + listOf(50, 75, 90, 95, 99).joinToString { p ->
                val floor = otherScores.at(p)
                "p$p=${"%.3f".format(floor)} relevant=${relevantScores.count { it > floor }}/${relevantScores.size}"
            }
        )
    }

    private fun List<Float>.at(percent: Int) = this[(size - 1) * percent / 100]

    private fun percentiles(sorted: List<Float>) =
        listOf(0, 10, 50, 90, 100).joinToString(prefix = "[", postfix = "]") { "%.3f".format(sorted.at(it)) }

    private fun dot(a: FloatArray, b: FloatArray) = a.indices.fold(0f) { sum, i -> sum + a[i] * b[i] }

    private fun log(message: String) {
        Log.i("EmbedderSpike", message)
    }

    private companion object {
        val FILES = listOf(
            Entry("Finance", "bill_march_2025.pdf"),
            Entry("Finance", "electricity_statement_q3.pdf"),
            Entry("Finance", "payslip-october.pdf"),
            Entry("Finance", "tax_return_2024.pdf"),
            Entry("Finance", "bank-export.csv"),
            Entry("Finance", "rent_receipt_june.pdf"),
            Entry("Finance", "household budget.xlsx"),
            Entry("Home", "boiler_warranty.pdf"),
            Entry("Home", "lease_agreement_signed.pdf"),
            Entry("Home", "floor plan.png"),
            Entry("Home", "washing-machine-manual.pdf"),
            Entry("Home", "paint colours.jpg"),
            Entry("Health", "blood_test_results.pdf"),
            Entry("Health", "dentist appointment.ics"),
            Entry("Health", "vaccination-record.jpg"),
            Entry("Health", "glasses_prescription.pdf"),
            Entry("Travel", "boarding-pass-LIS-BER.pdf"),
            Entry("Travel", "hotel_booking_confirmation.pdf"),
            Entry("Travel", "passport_scan.jpg"),
            Entry("Travel", "japan itinerary.docx"),
            Entry("Travel", "car_rental_voucher.pdf"),
            Entry("Photos", "IMG_20240812_beach_sunset.jpg"),
            Entry("Photos", "birthday party cake.jpg"),
            Entry("Photos", "dog_in_the_snow.jpg"),
            Entry("Photos", "wedding-ceremony.mp4"),
            Entry("Photos", "IMG_4821.heic"),
            Entry("Photos", "mountain hike.jpg"),
            Entry("Work", "Q3 revenue forecast.xlsx"),
            Entry("Work", "employment_contract.pdf"),
            Entry("Work", "meeting-notes-monday.md"),
            Entry("Work", "product roadmap.pptx"),
            Entry("Work", "CV_2025_final.docx"),
            Entry("Work", "performance review.docx"),
            Entry("Work", "nda-signed.pdf"),
            Entry("School", "thesis_draft_v3.docx"),
            Entry("School", "lecture-slides-statistics.pdf"),
            Entry("School", "diploma.pdf"),
            Entry("School", "timetable.png"),
            Entry("Recipes", "grandmas lasagna.txt"),
            Entry("Recipes", "sourdough_bread.pdf"),
            Entry("Recipes", "shopping list.txt"),
            Entry("Car", "insurance_policy_2025.pdf"),
            Entry("Car", "MOT certificate.pdf"),
            Entry("Car", "parking_fine.jpg"),
            Entry(null, "wifi password.txt"),
            Entry(null, "guitar_chords.pdf"),
            Entry(null, "podcast-episode-12.mp3"),
            Entry(null, "backup_codes.txt"),
            Entry(null, "gift ideas.md"),
            Entry(null, "vet_invoice_cat.pdf"),
        )

        val QUERIES = listOf(
            Query("invoice", "bill_march_2025.pdf", "vet_invoice_cat.pdf", "rent_receipt_june.pdf"),
            Query("salary", "payslip-october.pdf"),
            Query("power bill", "electricity_statement_q3.pdf"),
            Query("taxes", "tax_return_2024.pdf"),
            Query("flight ticket", "boarding-pass-LIS-BER.pdf"),
            Query("where am I staying", "hotel_booking_confirmation.pdf"),
            Query("identity document", "passport_scan.jpg"),
            Query("vacation at the sea", "IMG_20240812_beach_sunset.jpg"),
            Query("puppy", "dog_in_the_snow.jpg"),
            Query("getting married", "wedding-ceremony.mp4"),
            Query("resume", "CV_2025_final.docx"),
            Query("job agreement", "employment_contract.pdf"),
            Query("university degree", "diploma.pdf"),
            Query("class schedule", "timetable.png"),
            Query("how to cook pasta", "grandmas lasagna.txt"),
            Query("groceries", "shopping list.txt"),
            Query("apartment rental contract", "lease_agreement_signed.pdf"),
            Query("appliance instructions", "washing-machine-manual.pdf"),
            Query("medical analysis", "blood_test_results.pdf"),
            Query("immunisation", "vaccination-record.jpg"),
            Query("internet login", "wifi password.txt"),
            Query("presents for christmas", "gift ideas.md"),
            Query("music sheets", "guitar_chords.pdf"),
            Query("pet doctor", "vet_invoice_cat.pdf"),
        )
    }
}
