package com.pattacare.patient.core.model

import java.math.BigDecimal
import java.math.RoundingMode

/** One answer of the daily check-in. [NotSure] is never the same as "No" or as no answer. */
sealed interface CheckInAnswer {
    data class Pain(val level: Int) : CheckInAnswer

    data class YesNo(val yes: Boolean) : CheckInAnswer

    data class Choice(val code: String) : CheckInAnswer

    data class Amount(val value: BigDecimal, val unit: String) : CheckInAnswer

    /** The places on the body that hurt, by their codes. Never empty. */
    data class Places(val codes: List<String>) : CheckInAnswer

    /** Whether a photo follows. The photo itself is kept and sent apart from the answers. */
    data class Photo(val taken: Boolean) : CheckInAnswer

    /** Empty when the patient had nothing to add. */
    data class Words(val text: String) : CheckInAnswer

    data object NotSure : CheckInAnswer
}

data class AnswerChoice(val code: String, val label: String)

/** A unit a number can be given in. The limits only catch typing mistakes. */
data class AnswerUnit(
    val code: String,
    val label: String,
    val min: BigDecimal,
    val max: BigDecimal,
    val decimals: Int,
) {
    /** The typed number, or null when it is not one this unit allows. */
    fun read(text: String): BigDecimal? = text.toBigDecimalOrNull()?.takeIf(::allows)

    fun allows(value: BigDecimal): Boolean = value in min..max && value.stripTrailingZeros().scale() <= decimals
}

/** A question that is asked only after this answer to an earlier question. */
sealed interface AskWhen {
    val questionId: String

    fun met(answers: Map<String, CheckInAnswer>): Boolean

    data class PainAbove(override val questionId: String, val level: Int) : AskWhen {
        override fun met(answers: Map<String, CheckInAnswer>) =
            (answers[questionId] as? CheckInAnswer.Pain)?.let { it.level > level } == true
    }

    data class Answered(override val questionId: String, val yes: Boolean) : AskWhen {
        override fun met(answers: Map<String, CheckInAnswer>) = answers[questionId] == CheckInAnswer.YesNo(yes)
    }
}

/** One screen of the check-in. */
sealed interface CheckInStep {
    /** Today's doses. They are saved as medicine answers, not with the check-in. */
    data object Medicines : CheckInStep

    sealed interface Question : CheckInStep {
        val id: String

        /** The hospital's own words. */
        val label: String

        /** A few words for the list of answers. */
        val shortLabel: String
        val required: Boolean

        /** Null: always asked. */
        val askWhen: AskWhen? get() = null

        fun accepts(answer: CheckInAnswer): Boolean
    }

    data class PainScale(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer is CheckInAnswer.Pain && answer.level in 0..MAX_PAIN
    }

    /** The places on the body picture. Left and right are the patient's own. */
    data class PainMap(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
        override val askWhen: AskWhen,
        val places: List<AnswerChoice>,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer == CheckInAnswer.NotSure ||
            (
                answer is CheckInAnswer.Places && answer.codes.isNotEmpty() &&
                    answer.codes.distinct().size == answer.codes.size &&
                    places.map { it.code }.containsAll(answer.codes)
                )
    }

    /** A photo of the wound, or none: the patient may always skip it. */
    data class WoundPhoto(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
        override val askWhen: AskWhen,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer is CheckInAnswer.Photo
    }

    data class YesNo(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer is CheckInAnswer.YesNo || answer == CheckInAnswer.NotSure
    }

    data class Choices(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
        val choices: List<AnswerChoice>,
        /** Shown as drain bags with their colour. */
        val drain: Boolean,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer == CheckInAnswer.NotSure ||
            (answer is CheckInAnswer.Choice && choices.any { it.code == answer.code })
    }

    data class Measurement(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
        val units: List<AnswerUnit>,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer == CheckInAnswer.NotSure ||
            (answer is CheckInAnswer.Amount && units.any { it.code == answer.unit && it.allows(answer.value) })
    }

    data class ShortText(
        override val id: String,
        override val label: String,
        override val shortLabel: String,
        override val required: Boolean,
        val maxLength: Int,
    ) : Question {
        override fun accepts(answer: CheckInAnswer) = answer is CheckInAnswer.Words &&
            answer.text.length <= maxLength && !(required && answer.text.isBlank())
    }

    /** False while the answer this question depends on was not given. */
    fun asked(answers: Map<String, CheckInAnswer>): Boolean = (this as? Question)?.askWhen?.met(answers) ?: true

    companion object {
        const val MAX_PAIN = 10
    }
}

/** Today's check-in, in the order the backend wants it asked. */
data class CheckInForm(val checkInId: String, val steps: List<CheckInStep>) {
    val questions: List<CheckInStep.Question> get() = steps.filterIsInstance<CheckInStep.Question>()
}

/** Temperatures in both units, for the switch between °C and °F. UCUM codes. */
object Temperature {
    const val CELSIUS = "Cel"
    const val FAHRENHEIT = "[degF]"

    fun convert(value: BigDecimal, from: String, to: String): BigDecimal = when {
        from == CELSIUS && to == FAHRENHEIT -> value * NINE / FIVE + FREEZING
        from == FAHRENHEIT && to == CELSIUS -> ((value - FREEZING) * FIVE).divide(NINE, 1, RoundingMode.HALF_UP)
        else -> value
    }.setScale(1, RoundingMode.HALF_UP)

    private val NINE = BigDecimal(9)
    private val FIVE = BigDecimal(5)
    private val FREEZING = BigDecimal(32)
}
