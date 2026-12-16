package com.pattacare.patient.core.data.checkin

import com.pattacare.patient.core.model.AnswerChoice
import com.pattacare.patient.core.model.AskWhen
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** The message is the one our backend really makes; a backend test keeps the file up to date. */
internal val EXAMPLE: String =
    CheckInSurfaceTest::class.java.getResource("/checkin-surface.json")!!.readText()

internal fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

class CheckInSurfaceTest {
    private fun read(text: String) = CheckInSurface.read(json(text), "c1")

    private fun changed(old: String, new: String): String {
        assertTrue("The example has no $old", old in EXAMPLE)
        return EXAMPLE.replaceFirst(old, new)
    }

    @Test
    fun `every question becomes its own card, in the same order`() {
        val form = read(EXAMPLE)!!

        assertEquals(
            listOf(
                CheckInStep.PainScale::class,
                CheckInStep.YesNo::class,
                CheckInStep.YesNo::class,
                CheckInStep.YesNo::class,
                CheckInStep.ShortText::class,
                CheckInStep.Choices::class,
                CheckInStep.Measurement::class,
                CheckInStep.Measurement::class,
                CheckInStep.PainMap::class,
                CheckInStep.YesNo::class,
                CheckInStep.WoundPhoto::class,
                CheckInStep.Medicines::class,
            ),
            form.steps.map { it::class },
        )
        assertEquals("What is your pain level from 0-10?", form.questions.first().label)
        val drain = form.questions[5] as CheckInStep.Choices
        assertTrue(drain.drain)
        assertEquals(listOf("serous", "serosanguinous", "cloudy_brown", "bilious"), drain.choices.map { it.code })
        val temperature = form.questions[6] as CheckInStep.Measurement
        assertEquals(listOf("Cel", "[degF]"), temperature.units.map { it.code })
        val map = form.questions[8] as CheckInStep.PainMap
        assertEquals(AskWhen.PainAbove("PAIN_LEVEL", 0), map.askWhen)
        assertEquals(AnswerChoice("belly_upper_right", "Upper right belly"), map.places.first())
        assertEquals(AskWhen.Answered("WOUND_ISSUES", true), form.questions.last().askWhen)
    }

    @Test
    fun `anything unknown means the check-in cannot be shown`() {
        assertNull(read(changed("\"version\": \"1.0\"", "\"version\": \"2.0\"")))
        assertNull(read(changed("checkin-mobile/v1", "checkin-mobile/v2")))
        assertNull(read(changed("\"component\": \"YesNo\"", "\"component\": \"BodyMap\"")))
        assertNull(read(changed("/answers/FEVER", "/answers/PAIN_LEVEL")))
        assertNull(read(changed("\"questionId\": \"FEVER\"", "\"questionId\": \"CHILLS\"")))
        assertNull(read(changed("\"component\": \"ReviewAnswers\"", "\"component\": \"MedicineChecklist\"")))
        assertNull(read("""{"version":"1.0"}"""))
        // A place without a picture, and conditions the app cannot follow.
        assertNull(read(changed("\"code\": \"head\"", "\"code\": \"toe\"")))
        assertNull(read(changed("\"above\": 0", "\"below\": 0")))
        assertNull(read(changed("\"above\": 0", "\"above\": 0, \"equals\": true")))
        assertNull(
            read(
                changed(
                    "\"questionId\": \"PAIN_LEVEL\",\n          \"above\"",
                    "\"questionId\": \"FEVER\",\n          \"above\"",
                ),
            ),
        )
        assertNull(read(changed("\"component\": \"WoundPhoto\"", "\"component\": \"YesNo\"")))
    }

    @Test
    fun `a card that is not in the list of steps is noticed, not left out`() {
        val children = EXAMPLE.substringAfter("\"children\": [").substringBefore("]")
        assertNull(read(EXAMPLE.replace(children, children.replace("\"FEVER\",", ""))))
        assertNull(read(EXAMPLE.replace(children, children.replace("\"FEVER\"", "\"OTHER\""))))
    }

    @Test
    fun `a question comes only after the one it depends on`() {
        val map = AskWhen.PainAbove("PAIN_LEVEL", 0)
        assertFalse(map.met(emptyMap()))
        assertFalse(map.met(mapOf("PAIN_LEVEL" to CheckInAnswer.Pain(0))))
        assertTrue(map.met(mapOf("PAIN_LEVEL" to CheckInAnswer.Pain(1))))
        val photo = AskWhen.Answered("WOUND_ISSUES", true)
        assertFalse(photo.met(mapOf("WOUND_ISSUES" to CheckInAnswer.NotSure)))
        assertFalse(photo.met(mapOf("WOUND_ISSUES" to CheckInAnswer.YesNo(false))))
        assertTrue(photo.met(mapOf("WOUND_ISSUES" to CheckInAnswer.YesNo(true))))
        // The photo moved in front of the question about the wound.
        val children = EXAMPLE.substringAfter("\"children\": [").substringBefore("]")
        val moved = children.replace("\"WOUND_PHOTO\",", "").replace("\"FEVER\",", "\"WOUND_PHOTO\", \"FEVER\",")
        assertNull(read(EXAMPLE.replace(children, moved)))
    }

    @Test
    fun `answers are the same after saving and reading`() {
        val questions = read(EXAMPLE)!!.questions
        val answers =
            listOf(
                CheckInAnswer.Pain(0),
                CheckInAnswer.YesNo(false),
                CheckInAnswer.NotSure,
                CheckInAnswer.YesNo(true),
                // Own words that look like our mark for "not sure" stay words.
                CheckInAnswer.Words("not-sure"),
                CheckInAnswer.Choice("bilious"),
                CheckInAnswer.Amount(BigDecimal("37.2"), "Cel"),
                CheckInAnswer.Amount(BigDecimal("72"), "/min"),
                CheckInAnswer.Places(listOf("belly_navel", "head")),
                CheckInAnswer.YesNo(true),
                CheckInAnswer.Photo(taken = true),
            )
        assertEquals(
            answers,
            questions.zip(answers).map { (q, a) ->
                CheckInSurface.answer(q, CheckInSurface.write(a))
            },
        )
        assertEquals(
            listOf(
                "0",
                "false",
                "\"not-sure\"",
                "true",
                "\"not-sure\"",
                "\"bilious\"",
                """{"value":37.2,"unit":"Cel"}""",
                """{"value":72,"unit":"/min"}""",
                """["belly_navel","head"]""",
                "true",
                "\"photo\"",
            ),
            answers.map { CheckInSurface.write(it).toString() },
        )
    }

    @Test
    fun `an answer that does not fit the question is not used`() {
        val (pain, worse) = read(EXAMPLE)!!.questions
        val temperature = read(EXAMPLE)!!.questions[6]
        assertNull(CheckInSurface.answer(pain, CheckInSurface.write(CheckInAnswer.Pain(11))))
        // Pain always has a number: "not sure" does not exist there.
        assertNull(CheckInSurface.answer(pain, CheckInSurface.write(CheckInAnswer.NotSure)))
        assertNull(CheckInSurface.answer(worse, CheckInSurface.write(CheckInAnswer.Pain(1))))
        assertNull(CheckInSurface.answer(temperature, json("""{"value":372,"unit":"Cel"}""")))
        assertNull(CheckInSurface.answer(temperature, json("""{"value":37.2,"unit":"K"}""")))
        val map = read(EXAMPLE)!!.questions[8]
        assertNull(CheckInSurface.answer(map, Json.parseToJsonElement("[]")))
        assertNull(CheckInSurface.answer(map, Json.parseToJsonElement("""["toe"]""")))
        assertNull(CheckInSurface.answer(map, Json.parseToJsonElement("""["head","head"]""")))
        assertEquals(CheckInAnswer.NotSure, CheckInSurface.answer(map, JsonPrimitive("not-sure")))
        val photo = read(EXAMPLE)!!.questions.last()
        assertEquals(CheckInAnswer.Photo(false), CheckInSurface.answer(photo, JsonPrimitive("skipped")))
        assertNull(CheckInSurface.answer(photo, JsonPrimitive("maybe")))
        assertNotNull(CheckInSurface.answer(temperature, json("""{"value":98.6,"unit":"[degF]"}""")))
    }
}
