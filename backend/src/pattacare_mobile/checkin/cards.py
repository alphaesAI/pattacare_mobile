"""Today's check-in as A2UI cards (https://a2ui.org, version 1.0), and the answers back as FHIR.

The cards come from PattaCare's own card set (the catalogue below), the same set as the earlier
web design: PainScale, YesNo, ChoiceCards, DrainPicker, Measurement, ShortText, then
MedicineChecklist and ReviewAnswers. The app draws only these and refuses anything else, so a
message can never draw something we did not build.

MedicineChecklist holds no answers of the check-in: the app fills it with today's doses and saves
them as medicine answers (`POST /v1/medicines/doses`), so a dose is never recorded in two places.

All of today's cards are sent in one `createSurface` message. A `CheckInSteps` component lists
them in order, so the app can move between them without the network. The answers are kept in
the surface's data model under `/answers/<questionId>` and sent together at the end. No AI
takes part: the questions, their order and the accepted answers are decided here.

If any question has no card that fits, the whole check-in is not shown in the app. A question
is never left out.
"""

import hashlib
import json
import math
import re
import unicodedata
from dataclasses import asdict, dataclass
from typing import Any

CATALOG_ID = "https://pattacare.com/a2ui/catalogs/checkin-mobile/v1"
A2UI_VERSION = "1.0"
NOT_SURE = "not-sure"  # never the same as "No" or as no answer
NOT_KNOWN = {
    "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
    "valueCode": "asked-unknown",
}

MAX_QUESTIONS = 50
MAX_LABEL_LENGTH = 500
MAX_CHOICES = 12
MAX_TEXT_ANSWER = 300
_QUESTION_ID = re.compile(r"^[A-Za-z][A-Za-z0-9_.-]{0,63}$")


@dataclass(frozen=True)
class Unit:
    """A unit a number may be given in (UCUM code), with limits wide enough for any real reading."""

    code: str
    label: str
    min: float
    max: float
    decimals: int


# The limits only catch typing mistakes; they are not medical thresholds. They are the same as
# the earlier design. A doctor is to confirm the pulse and drain limits (see approval A14).
UNITS: dict[str, tuple[Unit, ...]] = {
    "TEMPERATURE": (Unit("Cel", "°C", 30, 45, 1), Unit("[degF]", "°F", 86, 113, 1)),
    "HEART_RATE": (Unit("/min", "beats per minute", 20, 250, 0),),
    "DRAIN_OUTPUT_ML": (Unit("mL", "mL", 0, 5000, 0),),
}

# The drain card shows a picture and plain words for each colour. The codes are the main
# system's; with any other choices the question becomes ordinary choice cards.
DRAIN_LABELS = {
    "serous": "Clear",
    "serosanguinous": "Pink",
    "cloudy_brown": "Cloudy or brown",
    "bilious": "Green",
}

# A few words for the "Is everything correct?" list. Other questions are listed in full.
SHORT_LABELS = {
    "PAIN_LEVEL": "Pain",
    "PAIN_WORSENING": "Pain worse than yesterday",
    "FEVER": "Fever",
    "CHILLS": "Chills or shivering",
    "EATING_DRINKING_NORMALLY": "Eating and drinking normally",
    "VOMITING": "Vomited",
    "ABDOMINAL_PAIN_SWELLING": "More belly pain or swelling",
    "WOUND_ISSUES": "Wound problem",
    "URINATING_NORMALLY": "Passing urine normally",
    "MOBILITY_AS_EXPECTED": "Moving as expected",
    "TEMPERATURE": "Temperature",
    "HEART_RATE": "Pulse",
    "DRAIN_COLOR": "Drain fluid",
    "DRAIN_OUTPUT_ML": "Drain amount",
}

_WITH_CHOICES = ("ChoiceCards", "DrainPicker")


class NoCardError(Exception):
    """A question has no card that fits. The check-in is then not shown in the app."""


class UnusableAnswerError(Exception):
    """The answer does not fit the question."""


@dataclass(frozen=True)
class Question:
    id: str
    component: str
    label: str
    required: bool = False
    choices: tuple[tuple[str, str], ...] = ()  # (code, label)
    units: tuple[Unit, ...] = ()

    def check(self, value: Any) -> Any:
        """The answer to keep. Raises UnusableAnswerError for anything the card does not offer."""
        if value == NOT_SURE and self.component in (
            "YesNo",
            "Measurement",
            *_WITH_CHOICES,
        ):
            return value
        if self.component == "PainScale" and type(value) is int and 0 <= value <= 10:
            return value
        if self.component == "YesNo" and type(value) is bool:
            return value
        if self.component in _WITH_CHOICES and type(value) is str and value in dict(self.choices):
            return value
        if self.component == "ShortText" and type(value) is str:
            # Control characters cannot be stored; joiners stay, because Tamil and emoji need them.
            words = "".join(
                " " if c != "\n" and unicodedata.category(c) in ("Cc", "Cs") else c for c in value
            ).strip()
            if len(words) <= MAX_TEXT_ANSWER:
                return words
        if (
            self.component == "Measurement"
            and type(value) is dict
            and set(value) == {"value", "unit"}
        ):
            number = value["value"]
            unit = next((u for u in self.units if u.code == value["unit"]), None)
            if (
                unit
                and type(number) in (int, float)
                and math.isfinite(number)
                and unit.min <= number <= unit.max
                and round(number, unit.decimals) == number
            ):
                return {"value": number, "unit": unit.code}
        raise UnusableAnswerError(f"Not an answer to {self.id}")

    def answered(self, answer: Any) -> bool:
        return answer is not None and answer != ""


def _choices(item: dict[str, Any]) -> tuple[tuple[str, str], ...]:
    choices = []
    for option in item.get("answerOption") or []:
        coding = option.get("valueCoding") or {}
        code = coding.get("code") or option.get("valueString")
        label = coding.get("display") or code
        if (
            not isinstance(code, str)
            or not isinstance(label, str)
            or not 0 < len(code) <= 100
            or not 0 < len(label.strip()) <= 200
        ):
            raise NoCardError(f"{item.get('linkId')}: a choice is not usable")
        choices.append((code, label))
    codes = {NOT_SURE, *(code for code, _ in choices)}
    labels = {label.strip().lower() for _, label in choices}
    if (
        not 2 <= len(choices) <= MAX_CHOICES
        or len(codes) != len(choices) + 1
        or len(labels) != len(choices)
    ):
        raise NoCardError(
            f"{item.get('linkId')}: the choices are missing, too many or not different"
        )
    return tuple(choices)


def _question(item: dict[str, Any]) -> Question:
    """The card for one item of a FHIR Questionnaire."""
    link_id, label, kind = item.get("linkId"), item.get("text"), item.get("type")
    if (
        not isinstance(link_id, str)
        or not _QUESTION_ID.match(link_id)
        or link_id in ("root", "medicines", "review")  # the surface's own components
    ):
        raise NoCardError("a question has no usable id")
    if not isinstance(label, str) or not label.strip() or len(label) > MAX_LABEL_LENGTH:
        raise NoCardError(f"{link_id}: the question text is not usable")
    if item.get("enableWhen") or item.get("repeats") or item.get("item"):
        raise NoCardError(
            f"{link_id}: conditional, repeated and grouped questions are not supported"
        )
    text, required = label.strip(), item.get("required") is True
    if link_id == "PAIN_LEVEL" and kind == "integer":
        return Question(link_id, "PainScale", text, required)
    if kind == "boolean":
        return Question(link_id, "YesNo", text, required)
    if kind == "choice":
        choices = _choices(item)
        if link_id == "DRAIN_COLOR" and {code for code, _ in choices} == set(DRAIN_LABELS):
            plain = tuple((code, DRAIN_LABELS[code]) for code, _ in choices)
            return Question(link_id, "DrainPicker", text, required, choices=plain)
        return Question(link_id, "ChoiceCards", text, required, choices=choices)
    if kind in ("integer", "decimal") and link_id in UNITS:
        return Question(link_id, "Measurement", text, required, units=UNITS[link_id])
    if kind in ("string", "text"):
        return Question(link_id, "ShortText", text, required)
    raise NoCardError(f"{link_id}: no card for a question of type {kind}")


def questions_from(questionnaire: dict[str, Any]) -> list[Question]:
    """The questions of a FHIR Questionnaire, in its order. Raises NoCardError if any of them
    cannot be shown."""
    items = [i for i in questionnaire.get("item") or [] if i.get("type") != "display"]
    questions = [_question(item) for item in items]
    if not 1 <= len(questions) <= MAX_QUESTIONS or len({q.id for q in questions}) != len(questions):
        raise NoCardError("the questions are missing, too many or listed twice")
    return questions


def checkin_id(questions: list[Question]) -> str:
    """A fingerprint of today's questions. If they change between showing and sending, the
    answers are refused and the app loads the new questions."""
    content = json.dumps([asdict(q) for q in questions], sort_keys=True, ensure_ascii=False)
    return hashlib.sha256(content.encode()).hexdigest()[:32]


# ------------------------------------------------------------------ A2UI


def _card(question: Question) -> dict[str, Any]:
    value = {"@path": f"/answers/{question.id}"}
    card: dict[str, Any] = {
        "id": question.id,
        "component": question.component,
        "questionId": question.id,
        "label": question.label,
        "shortLabel": SHORT_LABELS.get(question.id, question.label),
        "required": question.required,
        "value": value,
    }
    if question.component != "ShortText" and question.component != "PainScale":
        card["notSure"] = NOT_SURE
    if question.choices:
        card["choices"] = [{"code": code, "label": label} for code, label in question.choices]
    if question.units:
        card["units"] = [asdict(unit) for unit in question.units]
    if question.component == "ShortText":
        card["maxLength"] = MAX_TEXT_ANSWER
    return card


def surface(questions: list[Question], surface_id: str) -> dict[str, Any]:
    """The one A2UI message that shows today's check-in."""
    cards = [_card(q) for q in questions]
    review = {
        "id": "review",
        "component": "ReviewAnswers",
        "questionIds": [q.id for q in questions],
        "onSubmit": {
            "event": {
                "name": "submit",
                "context": {"checkinId": checkin_id(questions), "answers": {"@path": "/answers"}},
            }
        },
    }
    medicines = {"id": "medicines", "component": "MedicineChecklist"}
    root = {
        "id": "root",
        "component": "CheckInSteps",
        "children": [*(c["id"] for c in cards), "medicines", "review"],
    }
    return {
        "version": A2UI_VERSION,
        "createSurface": {
            "surfaceId": surface_id,
            "catalogId": CATALOG_ID,
            "components": [root, *cards, medicines, review],
            "dataModel": {"answers": {}},
        },
    }


# ------------------------------------------------------------------ answers to FHIR


def checked_answers(
    questions: list[Question], answers: dict[str, Any]
) -> tuple[dict[str, Any], list[str]]:
    """The answers to keep, and the required questions that have none. Raises
    UnusableAnswerError for an answer that does not fit, or for a question not asked today."""
    by_id = {q.id: q for q in questions}
    unknown = set(answers) - set(by_id)
    if unknown:
        raise UnusableAnswerError("An answer is for a question not asked today")
    kept = {
        question_id: by_id[question_id].check(value)
        for question_id, value in answers.items()
        if value is not None
    }
    missing = [q.id for q in questions if q.required and not q.answered(kept.get(q.id))]
    return kept, missing


def response_items(questions: list[Question], answers: dict[str, Any]) -> list[dict[str, Any]]:
    """The answers as QuestionnaireResponse items, as the main system's rule engine reads them."""
    items = []
    for q in questions:
        item: dict[str, Any] = {"linkId": q.id, "text": q.label}
        answer: Any = answers.get(q.id)
        if not q.answered(answer):
            pass  # not answered: the item says only that it was asked
        elif answer == NOT_SURE and q.component != "ShortText":
            item["extension"] = [NOT_KNOWN]
        elif q.component in ("ShortText", *_WITH_CHOICES):
            item["answer"] = [{"valueString": answer}]
        elif q.component == "YesNo":
            item["answer"] = [{"valueBoolean": answer}]
        elif q.component == "PainScale":
            item["answer"] = [{"valueInteger": answer}]
        else:
            # Without its unit, as the rule engine expects. The unit ranges never overlap.
            unit = next(u for u in q.units if u.code == answer["unit"])
            value = answer["value"]
            item["answer"] = [
                {"valueInteger": int(value)} if unit.decimals == 0 else {"valueDecimal": value}
            ]
        items.append(item)
    return items
