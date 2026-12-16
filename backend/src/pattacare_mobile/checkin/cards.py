"""Today's check-in as A2UI cards (https://a2ui.org, version 1.0), and the answers back as FHIR.

The cards come from PattaCare's own card set (the catalogue below), the same set as the earlier
web design: PainScale, PainMap, YesNo, ChoiceCards, DrainPicker, Measurement, ShortText,
WoundPhoto, then MedicineChecklist and ReviewAnswers. The app draws only these and refuses
anything else, so a message can never draw something we did not build.

PainMap and WoundPhoto are asked only when an earlier answer calls for them (`CONDITIONS`). These
two conditions are the only ones supported. The photo itself is never part of the answers: it
is sent on its own afterwards (photos.py), so it can never hold up a check-in.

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
# The phone's one-time ID of a check-in. The photo names its check-in with it.
CHECKIN_ID_SYSTEM = "https://pattacare.com/fhir/mobile-checkin-id"
NOT_SURE = "not-sure"  # never the same as "No" or as no answer
NOT_KNOWN = {
    "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
    "valueCode": "asked-unknown",
}
PHOTO, SKIPPED = "photo", "skipped"  # the answers to WoundPhoto
# The answers say only whether a photo follows. Saying no is the patient's right, not "unknown".
PHOTO_ANSWERS = {
    PHOTO: {**NOT_KNOWN, "valueCode": "temp-unknown"},
    SKIPPED: {**NOT_KNOWN, "valueCode": "asked-declined"},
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

# The places on the body picture. Left and right are the patient's own. A question with any other
# places has no picture, and then no card.
PAIN_PLACES = {
    "belly_upper_right": "Upper right belly",
    "belly_upper_middle": "Upper middle belly",
    "belly_upper_left": "Upper left belly",
    "belly_lower_right": "Lower right belly",
    "belly_navel": "Around the navel",
    "belly_lower_left": "Lower left belly",
    "head": "Head",
    "chest": "Chest",
    "shoulder_right": "Right shoulder",
    "shoulder_left": "Left shoulder",
    "arm_right": "Right arm",
    "arm_left": "Left arm",
    "leg_right": "Right leg",
    "leg_left": "Left leg",
    "back_upper": "Upper back",
    "back_lower": "Lower back",
}

# A few words for the "Is everything correct?" list. Other questions are listed in full.
SHORT_LABELS = {
    "PAIN_LEVEL": "Pain",
    "PAIN_LOCATION": "Where it hurts",
    "PAIN_WORSENING": "Pain worse than yesterday",
    "FEVER": "Fever",
    "CHILLS": "Chills or shivering",
    "EATING_DRINKING_NORMALLY": "Eating and drinking normally",
    "VOMITING": "Vomited",
    "ABDOMINAL_PAIN_SWELLING": "More belly pain or swelling",
    "WOUND_ISSUES": "Wound problem",
    "WOUND_PHOTO": "Wound photo",
    "URINATING_NORMALLY": "Passing urine normally",
    "MOBILITY_AS_EXPECTED": "Moving as expected",
    "TEMPERATURE": "Temperature",
    "HEART_RATE": "Pulse",
    "DRAIN_COLOR": "Drain fluid",
    "DRAIN_OUTPUT_ML": "Drain amount",
}

_WITH_CHOICES = ("ChoiceCards", "DrainPicker")


@dataclass(frozen=True)
class Condition:
    """The question is asked only after this answer to an earlier question."""

    question_id: str
    above: int | None = None  # more than this number
    equals: bool | None = None

    def met(self, answers: dict[str, Any]) -> bool:
        answer = answers.get(self.question_id)
        if self.above is not None:
            return type(answer) is int and answer > self.above
        return type(answer) is bool and answer is self.equals


# The questions that must have a condition, and the only condition each may have.
CONDITIONS = {
    "PAIN_LOCATION": Condition("PAIN_LEVEL", above=0),
    "WOUND_PHOTO": Condition("WOUND_ISSUES", equals=True),
}
_ENABLE_WHEN = {
    "PAIN_LOCATION": [{"question": "PAIN_LEVEL", "operator": ">", "answerInteger": 0}],
    "WOUND_PHOTO": [{"question": "WOUND_ISSUES", "operator": "=", "answerBoolean": True}],
}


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
    when: Condition | None = None

    def check(self, value: Any) -> Any:
        """The answer to keep. Raises UnusableAnswerError for anything the card does not offer."""
        if value == NOT_SURE and self.component in (
            "YesNo",
            "Measurement",
            "PainMap",
            *_WITH_CHOICES,
        ):
            return value
        if self.component == "PainScale" and type(value) is int and 0 <= value <= 10:
            return value
        if self.component == "YesNo" and type(value) is bool:
            return value
        if self.component in _WITH_CHOICES and type(value) is str and value in dict(self.choices):
            return value
        if self.component == "PainMap" and type(value) is list and value:
            places = [code for code, _ in self.choices if code in value]
            if len(places) == len(value):  # nothing unknown, nothing twice
                return places
        if self.component == "WoundPhoto" and type(value) is str and value in PHOTO_ANSWERS:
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


def _conditional(item: dict[str, Any], link_id: str, text: str, required: bool) -> Question:
    """The pain map or the wound photo, with exactly the condition and places we know."""
    if item.get("item") or item.get("enableWhen") != _ENABLE_WHEN[link_id]:
        raise NoCardError(f"{link_id}: the condition is missing or not the one supported")
    kind, when = item.get("type"), CONDITIONS[link_id]
    if link_id == "WOUND_PHOTO" and kind == "attachment" and not item.get("repeats"):
        return Question(link_id, "WoundPhoto", text, required, when=when)
    if link_id == "PAIN_LOCATION" and kind == "choice" and item.get("repeats") is True:
        codes = [(o.get("valueCoding") or {}).get("code") for o in item.get("answerOption") or []]
        if len(codes) == len(PAIN_PLACES) and set(codes) == set(PAIN_PLACES):
            places = tuple(PAIN_PLACES.items())
            return Question(link_id, "PainMap", text, required, choices=places, when=when)
    raise NoCardError(f"{link_id}: no card for this kind of question")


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
    if link_id in CONDITIONS:
        return _conditional(item, link_id, label.strip(), item.get("required") is True)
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
    kinds: dict[str, str] = {}
    for q in questions:
        needed = "PainScale" if q.component == "PainMap" else "YesNo"
        if q.when and kinds.get(q.when.question_id) != needed:
            raise NoCardError(f"{q.id}: the question it depends on does not come before it")
        kinds[q.id] = q.component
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
    if question.component not in ("ShortText", "PainScale", "WoundPhoto"):
        card["notSure"] = NOT_SURE
    if question.choices:
        card["choices"] = [{"code": code, "label": label} for code, label in question.choices]
    if question.units:
        card["units"] = [asdict(unit) for unit in question.units]
    if question.when:
        condition = {k: v for k, v in asdict(question.when).items() if v is not None}
        card["askWhen"] = {"questionId": condition.pop("question_id"), **condition}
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
    asked = [q for q in questions if q.when is None or q.when.met(kept)]
    # An answer whose question is no longer asked means nothing, e.g. places for "no pain".
    kept = {q.id: kept[q.id] for q in asked if q.id in kept}
    missing = [q.id for q in asked if q.required and not q.answered(kept.get(q.id))]
    return kept, missing


def response_items(questions: list[Question], answers: dict[str, Any]) -> list[dict[str, Any]]:
    """The answers as QuestionnaireResponse items, as the main system's rule engine reads them."""
    items = []
    for q in questions:
        if q.when and not q.when.met(answers):
            continue  # not asked, so FHIR leaves the item out
        item: dict[str, Any] = {"linkId": q.id, "text": q.label}
        answer: Any = answers.get(q.id)
        if not q.answered(answer):
            pass  # not answered: the item says only that it was asked
        elif answer == NOT_SURE and q.component != "ShortText":
            item["extension"] = [NOT_KNOWN]
        elif q.component == "WoundPhoto":
            item["extension"] = [PHOTO_ANSWERS[answer]]
        elif q.component == "PainMap":
            item["answer"] = [{"valueString": place} for place in answer]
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
