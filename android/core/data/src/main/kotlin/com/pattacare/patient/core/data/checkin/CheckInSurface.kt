package com.pattacare.patient.core.data.checkin

import com.pattacare.patient.core.model.AnswerChoice
import com.pattacare.patient.core.model.AnswerUnit
import com.pattacare.patient.core.model.AskWhen
import com.pattacare.patient.core.model.BodyPlaces
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInForm
import com.pattacare.patient.core.model.CheckInStep
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.math.BigDecimal

/**
 * Reads the backend's A2UI 1.0 message (https://a2ui.org) with today's check-in.
 *
 * The message only names cards from PattaCare's own card set; the app draws them. It is read
 * strictly: one unknown card, a missing part or a wrong order means the whole check-in cannot be
 * shown (null). A question is never left out and never guessed.
 */
internal object CheckInSurface {
    const val VERSION = "1.0"
    const val CATALOG = "https://pattacare.com/a2ui/catalogs/checkin-mobile/v1"
    const val NOT_SURE = "not-sure"
    private const val PHOTO = "photo"
    const val SKIPPED = "skipped"
    private const val MAX_STEPS = 60

    fun read(message: JsonObject, checkInId: String): CheckInForm? = runCatching {
        require(message.text("version") == VERSION)
        val surface = message.getValue("createSurface") as JsonObject
        require(surface.text("catalogId") == CATALOG)
        val components = (surface.getValue("components") as JsonArray).map { it as JsonObject }
        val byId = components.associateBy { it.text("id") }
        require(byId.size == components.size)

        val root = byId.getValue("root")
        require(root.text("component") == "CheckInSteps")
        val children = (root.getValue("children") as JsonArray).map { (it as JsonPrimitive).content }
        require(children.size <= MAX_STEPS && children.toSet().size == children.size)
        // Every card that was sent is shown, so nothing can be missing without anyone noticing.
        require(children.toSet() + "root" == byId.keys)
        require(byId.getValue(children.last()).text("component") == "ReviewAnswers")

        val steps = children.dropLast(1).map { step(byId.getValue(it)) }
        steps.forEachIndexed { index, step -> require(conditionFits(step, steps.take(index))) }
        CheckInForm(checkInId, steps).also { require(it.questions.isNotEmpty()) }
    }.getOrNull()

    /** A question can only depend on one that came before it and has that kind of answer. */
    private fun conditionFits(step: CheckInStep, before: List<CheckInStep>): Boolean {
        val condition = (step as? CheckInStep.Question)?.askWhen ?: return true
        val earlier = before.firstOrNull { it is CheckInStep.Question && it.id == condition.questionId }
        return when (condition) {
            is AskWhen.PainAbove -> earlier is CheckInStep.PainScale
            is AskWhen.Answered -> earlier is CheckInStep.YesNo
        }
    }

    private fun askWhen(card: JsonObject): AskWhen {
        val condition = card.getValue("askWhen") as JsonObject
        require(condition.size == 2)
        val question = condition.text("questionId")
        return if ("above" in condition) {
            AskWhen.PainAbove(question, condition.number("above").intValueExact())
        } else {
            AskWhen.Answered(question, (condition.getValue("equals") as JsonPrimitive).booleanOrNull!!)
        }
    }

    private fun step(card: JsonObject): CheckInStep {
        val component = card.text("component")
        if (component == "MedicineChecklist") return CheckInStep.Medicines
        val id = card.text("questionId")
        val label = card.text("label")
        val short = (card["shortLabel"] as? JsonPrimitive)?.contentOrNull ?: label
        val required = (card["required"] as JsonPrimitive).booleanOrNull!!
        require(id == card.text("id") && label.isNotBlank())
        require((card["value"] as JsonObject).text("@path") == "/answers/$id")
        // A condition on any other card would be left unnoticed.
        require("askWhen" !in card || component == "PainMap" || component == "WoundPhoto")
        return when (component) {
            "PainMap" -> {
                val places = card.objects("choices").map { AnswerChoice(it.text("code"), it.text("label")) }
                require(places.size == BodyPlaces.ALL.size)
                require(places.map { it.code }.toSet() == BodyPlaces.ALL.toSet())
                CheckInStep.PainMap(id, label, short, required, askWhen(card), places)
            }

            "WoundPhoto" -> CheckInStep.WoundPhoto(id, label, short, required, askWhen(card))

            "PainScale" -> CheckInStep.PainScale(id, label, short, required)

            "YesNo" -> CheckInStep.YesNo(id, label, short, required)

            "ChoiceCards", "DrainPicker" -> {
                val choices = card.objects("choices").map { AnswerChoice(it.text("code"), it.text("label")) }
                require(choices.size >= 2 && choices.distinctBy { it.code }.size == choices.size)
                CheckInStep.Choices(id, label, short, required, choices, drain = component == "DrainPicker")
            }

            "Measurement" -> {
                val units =
                    card.objects("units").map {
                        AnswerUnit(
                            it.text("code"),
                            it.text("label"),
                            it.number("min"),
                            it.number("max"),
                            it.number("decimals").intValueExact(),
                        )
                    }
                require(units.isNotEmpty())
                CheckInStep.Measurement(id, label, short, required, units)
            }

            "ShortText" ->
                CheckInStep.ShortText(id, label, short, required, card.number("maxLength").intValueExact())

            else -> throw IllegalArgumentException("Unknown card")
        }
    }

    private fun JsonObject.text(key: String): String = (getValue(key) as JsonPrimitive).also {
        require(it.isString)
    }.content

    private fun JsonObject.number(key: String): BigDecimal = (getValue(key) as JsonPrimitive).content.toBigDecimal()

    private fun JsonObject.objects(key: String): List<JsonObject> =
        (getValue(key) as JsonArray).map { it as JsonObject }

    // -------------------------------------------------------------- answers, as they are sent

    fun write(answer: CheckInAnswer): JsonElement = when (answer) {
        is CheckInAnswer.Pain -> JsonPrimitive(answer.level)

        is CheckInAnswer.YesNo -> JsonPrimitive(answer.yes)

        is CheckInAnswer.Choice -> JsonPrimitive(answer.code)

        is CheckInAnswer.Places -> JsonArray(answer.codes.map(::JsonPrimitive))

        is CheckInAnswer.Photo -> JsonPrimitive(if (answer.taken) PHOTO else SKIPPED)

        is CheckInAnswer.Words -> JsonPrimitive(answer.text)

        CheckInAnswer.NotSure -> JsonPrimitive(NOT_SURE)

        is CheckInAnswer.Amount ->
            buildJsonObject {
                put(
                    "value",
                    answer.value.stripTrailingZeros().let {
                        if (it.scale() <=
                            0
                        ) {
                            it.toLong()
                        } else {
                            it.toDouble()
                        }
                    },
                )
                put("unit", answer.unit)
            }
    }

    /** Null when the saved answer does not fit the question, for example after it changed. */
    fun answer(question: CheckInStep.Question, saved: JsonElement): CheckInAnswer? = runCatching {
        val plain = saved as? JsonPrimitive
        when {
            question is CheckInStep.ShortText -> CheckInAnswer.Words(plain!!.content)

            plain != null && plain.isString && plain.content == NOT_SURE -> CheckInAnswer.NotSure

            question is CheckInStep.PainScale -> CheckInAnswer.Pain(plain!!.intOrNull!!)

            question is CheckInStep.YesNo -> CheckInAnswer.YesNo(plain!!.booleanOrNull!!)

            question is CheckInStep.PainMap ->
                CheckInAnswer.Places((saved as JsonArray).map { (it as JsonPrimitive).content })

            question is CheckInStep.WoundPhoto ->
                CheckInAnswer.Photo(
                    when (plain!!.content) {
                        PHOTO -> true
                        SKIPPED -> false
                        else -> return null
                    },
                )

            question is CheckInStep.Choices -> CheckInAnswer.Choice(plain!!.content)

            else -> (saved as JsonObject).let { CheckInAnswer.Amount(it.number("value"), it.text("unit")) }
        }
    }.getOrNull()?.takeIf(question::accepts)
}
