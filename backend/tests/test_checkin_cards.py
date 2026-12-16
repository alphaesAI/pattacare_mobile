"""Questions to A2UI cards, answer checks, and answers to FHIR. No servers."""

import copy
import json
from pathlib import Path
from typing import Any

import pytest

from pattacare_mobile.checkin.cards import (
    CATALOG_ID,
    NOT_KNOWN,
    NOT_SURE,
    NoCardError,
    UnusableAnswerError,
    checked_answers,
    checkin_id,
    questions_from,
    response_items,
    surface,
)
from tests.fake_main_system import DAILY, PAIN_LOCATION, WHIPPLE_EXTRA, WOUND, WOUND_PHOTO

WHIPPLE = {**DAILY, "item": [*DAILY["item"], *WHIPPLE_EXTRA, PAIN_LOCATION, *WOUND]}


def questions(questionnaire: dict[str, Any] = WHIPPLE):  # type: ignore[no-untyped-def]
    return questions_from(copy.deepcopy(questionnaire))


def with_items(*items: dict[str, Any]) -> dict[str, Any]:
    return {"resourceType": "Questionnaire", "item": list(items)}


# ------------------------------------------------------------------ cards


def test_each_question_gets_the_right_card() -> None:
    assert [(q.id, q.component) for q in questions()] == [
        ("PAIN_LEVEL", "PainScale"),
        ("PAIN_WORSENING", "YesNo"),
        ("FEVER", "YesNo"),
        ("EATING_DRINKING_NORMALLY", "YesNo"),
        ("OTHER_CONCERNS", "ShortText"),
        ("DRAIN_COLOR", "DrainPicker"),
        ("TEMPERATURE", "Measurement"),
        ("HEART_RATE", "Measurement"),
        ("PAIN_LOCATION", "PainMap"),
        ("WOUND_ISSUES", "YesNo"),
        ("WOUND_PHOTO", "WoundPhoto"),
    ]


def test_the_a2ui_message() -> None:
    found = questions()
    message = surface(found, "checkin-1")

    assert message["version"] == "1.0"
    created = message["createSurface"]
    assert created["catalogId"] == CATALOG_ID
    assert created["dataModel"] == {"answers": {}}
    root, *cards, medicines, review = created["components"]
    assert root == {
        "id": "root",
        "component": "CheckInSteps",
        "children": [q.id for q in found] + ["medicines", "review"],
    }
    pain, worse = cards[0], cards[1]
    assert pain["value"] == {"@path": "/answers/PAIN_LEVEL"}
    assert pain["required"] is True
    assert "notSure" not in pain
    assert worse["notSure"] == NOT_SURE
    drain = cards[5]
    assert [c["label"] for c in drain["choices"]] == ["Clear", "Pink", "Cloudy or brown", "Green"]
    assert drain["choices"][0] == {"code": "serous", "label": "Clear"}
    assert pain["shortLabel"] == "Pain"
    assert cards[4]["shortLabel"] == cards[4]["label"]
    # It holds no answers: the app saves them as medicine answers.
    assert medicines == {"id": "medicines", "component": "MedicineChecklist"}
    temperature = cards[6]
    assert [u["label"] for u in temperature["units"]] == ["°C", "°F"]
    assert cards[4]["maxLength"] == 300
    places, photo = cards[8], cards[10]
    assert places["askWhen"] == {"questionId": "PAIN_LEVEL", "above": 0}
    assert places["notSure"] == NOT_SURE
    assert places["choices"][0] == {"code": "belly_upper_right", "label": "Upper right belly"}
    assert len(places["choices"]) == 16
    assert photo["askWhen"] == {"questionId": "WOUND_ISSUES", "equals": True}
    assert "notSure" not in photo
    assert "askWhen" not in pain
    assert review["component"] == "ReviewAnswers"
    assert review["onSubmit"]["event"]["context"] == {
        "checkinId": checkin_id(found),
        "answers": {"@path": "/answers"},
    }


def test_a_drain_question_with_other_choices_gets_ordinary_choice_cards() -> None:
    drain = copy.deepcopy(WHIPPLE_EXTRA[0])
    drain["answerOption"].append({"valueCoding": {"code": "red", "display": "Bright red"}})

    (found,) = questions_from(with_items(drain))

    assert found.component == "ChoiceCards"
    assert found.choices[0] == ("serous", "Clear / Serous")
    assert found.choices[-1] == ("red", "Bright red")


def test_the_checkin_id_changes_when_the_questions_change() -> None:
    first = checkin_id(questions(DAILY))

    assert first == checkin_id(questions(DAILY))
    assert first != checkin_id(questions(WHIPPLE))


@pytest.mark.parametrize(
    "item",
    [
        {"linkId": "WOUND_PHOTO", "text": "Photo of the wound", "type": "attachment"},
        {"linkId": "SWELLING_CM", "text": "How big is the swelling?", "type": "decimal"},
        {"linkId": "SINCE", "text": "Since when?", "type": "date"},
        {"linkId": "FEVER", "text": "Fever?", "type": "boolean", "enableWhen": [{}]},
        {"linkId": "GROUP", "text": "Group", "type": "group", "item": [{}]},
        {"linkId": "1bad", "text": "Bad id", "type": "boolean"},
        {"linkId": "review", "text": "Same id as the last screen", "type": "boolean"},
        {"linkId": "medicines", "text": "Same id as the checklist", "type": "boolean"},
        {"linkId": "EMPTY", "text": "  ", "type": "boolean"},
        {
            "linkId": "ONE_CHOICE",
            "text": "Pick",
            "type": "choice",
            "answerOption": [{"valueString": "a"}],
        },
        {
            "linkId": "SAME_LABELS",
            "text": "Pick",
            "type": "choice",
            "answerOption": [{"valueString": "a"}, {"valueCoding": {"code": "b", "display": "A"}}],
        },
    ],
)
def test_a_question_without_a_fitting_card_stops_the_whole_checkin(item: dict[str, Any]) -> None:
    ok = {"linkId": "PAIN_LEVEL", "text": "Pain?", "type": "integer"}

    with pytest.raises(NoCardError):
        questions_from(with_items(ok, item))


def changed(item: dict[str, Any], **fields: Any) -> dict[str, Any]:
    return {k: v for k, v in {**copy.deepcopy(item), **fields}.items() if v is not None}


PAIN = DAILY["item"][0]
OTHER_CONDITION = [{"question": "FEVER", "operator": "=", "answerBoolean": True}]


@pytest.mark.parametrize(
    "items",
    [
        [PAIN, changed(PAIN_LOCATION, enableWhen=None)],
        [PAIN, changed(PAIN_LOCATION, enableWhen=OTHER_CONDITION)],
        [PAIN, changed(PAIN_LOCATION, repeats=None)],
        [PAIN, changed(PAIN_LOCATION, type="boolean")],
        [PAIN, changed(PAIN_LOCATION, answerOption=PAIN_LOCATION["answerOption"][1:])],
        [
            PAIN,
            changed(
                PAIN_LOCATION,
                answerOption=[*PAIN_LOCATION["answerOption"], {"valueCoding": {"code": "toe"}}],
            ),
        ],
        # The question it depends on must be there, come first, and have its own card.
        [PAIN_LOCATION],
        [PAIN_LOCATION, PAIN],
        [changed(PAIN, type="string"), PAIN_LOCATION],
        [WOUND_PHOTO],
        [WOUND_PHOTO, WOUND[0]],
        [WOUND[0], changed(WOUND_PHOTO, enableWhen=None)],
        [WOUND[0], changed(WOUND_PHOTO, repeats=True)],
        [WOUND[0], changed(WOUND_PHOTO, type="string")],
        # No other question may have a condition.
        [WOUND[0], {**PAIN, "enableWhen": WOUND_PHOTO["enableWhen"]}],
    ],
)
def test_the_pain_map_and_photo_only_with_the_condition_we_know(items: list[Any]) -> None:
    with pytest.raises(NoCardError):
        questions_from(with_items(*items))


def test_a_question_listed_twice_or_none_at_all() -> None:
    fever = {"linkId": "FEVER", "text": "Fever?", "type": "boolean"}

    with pytest.raises(NoCardError):
        questions_from(with_items(fever, fever))
    with pytest.raises(NoCardError):
        questions_from(with_items())


def test_display_text_is_not_a_question() -> None:
    found = questions_from(
        with_items(
            {"linkId": "INTRO", "text": "A few questions about today", "type": "display"},
            {"linkId": "FEVER", "text": "Fever?", "type": "boolean"},
        )
    )

    assert [q.id for q in found] == ["FEVER"]


# ------------------------------------------------------------------ answers


@pytest.mark.parametrize(
    ("question_id", "value", "kept"),
    [
        ("PAIN_LEVEL", 0, 0),
        ("PAIN_LEVEL", 10, 10),
        ("FEVER", True, True),
        ("FEVER", NOT_SURE, NOT_SURE),
        ("DRAIN_COLOR", "bilious", "bilious"),
        ("DRAIN_COLOR", NOT_SURE, NOT_SURE),
        ("TEMPERATURE", {"value": 38.4, "unit": "Cel"}, {"value": 38.4, "unit": "Cel"}),
        ("TEMPERATURE", {"value": 101.2, "unit": "[degF]"}, {"value": 101.2, "unit": "[degF]"}),
        ("HEART_RATE", {"value": 88, "unit": "/min"}, {"value": 88, "unit": "/min"}),
        ("PAIN_LOCATION", ["chest", "belly_navel"], ["belly_navel", "chest"]),
        ("PAIN_LOCATION", NOT_SURE, NOT_SURE),
        ("WOUND_PHOTO", "photo", "photo"),
        ("WOUND_PHOTO", "skipped", "skipped"),
        ("OTHER_CONCERNS", "  வலி இருக்கு\u0007 ", "வலி இருக்கு"),
    ],
)
def test_answers_that_fit(question_id: str, value: Any, kept: Any) -> None:
    before = {"PAIN_LOCATION": {"PAIN_LEVEL": 1}, "WOUND_PHOTO": {"WOUND_ISSUES": True}}
    others = before.get(question_id, {})

    found, _ = checked_answers(questions(), {**others, question_id: value})

    assert found == {**others, question_id: kept}


@pytest.mark.parametrize(
    ("question_id", "value"),
    [
        ("PAIN_LEVEL", 11),
        ("PAIN_LEVEL", -1),
        ("PAIN_LEVEL", 5.5),
        ("PAIN_LEVEL", True),
        ("PAIN_LEVEL", NOT_SURE),
        ("FEVER", "yes"),
        ("FEVER", 1),
        ("DRAIN_COLOR", "green"),
        ("TEMPERATURE", {"value": 38.45, "unit": "Cel"}),
        ("TEMPERATURE", {"value": 50, "unit": "Cel"}),
        ("TEMPERATURE", {"value": 38, "unit": "K"}),
        ("TEMPERATURE", 38),
        ("HEART_RATE", {"value": 88.5, "unit": "/min"}),
        ("OTHER_CONCERNS", "x" * 301),
        ("OTHER_CONCERNS", 5),
        ("NOT_ASKED", True),
        ("PAIN_LOCATION", []),
        ("PAIN_LOCATION", "head"),
        ("PAIN_LOCATION", ["toe"]),
        ("PAIN_LOCATION", ["head", "head"]),
        ("PAIN_LOCATION", ["head", NOT_SURE]),
        ("PAIN_LOCATION", ["head", 5]),
        ("PAIN_LOCATION", ["head", ["chest"]]),
        ("WOUND_PHOTO", NOT_SURE),
        ("WOUND_PHOTO", True),
        ("WOUND_PHOTO", "data:image/jpeg;base64,AAAA"),
    ],
)
def test_answers_that_do_not_fit_are_refused(question_id: str, value: Any) -> None:
    with pytest.raises(UnusableAnswerError):
        checked_answers(questions(), {question_id: value})


def test_missing_required_answers_are_listed() -> None:
    _, missing = checked_answers(questions(), {"PAIN_LEVEL": 3, "FEVER": None})

    assert missing == ["PAIN_WORSENING", "FEVER", "PAIN_LOCATION", "WOUND_ISSUES"]


def test_not_sure_counts_as_an_answer() -> None:
    _, missing = checked_answers(
        questions(DAILY), {"PAIN_LEVEL": 3, "PAIN_WORSENING": NOT_SURE, "FEVER": NOT_SURE}
    )

    assert missing == []


@pytest.mark.parametrize("pain", [{"PAIN_LEVEL": 0}, {}])
@pytest.mark.parametrize("wound", [{"WOUND_ISSUES": False}, {"WOUND_ISSUES": NOT_SURE}, {}])
def test_answers_to_questions_that_are_not_asked_any_more_are_dropped(
    pain: dict[str, Any], wound: dict[str, Any]
) -> None:
    found = questions()
    given = {**pain, **wound, "PAIN_LOCATION": ["head"], "WOUND_PHOTO": "photo"}

    kept, missing = checked_answers(found, given)

    assert kept == {**pain, **wound}
    assert "PAIN_LOCATION" not in missing
    asked = [i["linkId"] for i in response_items(found, kept)]
    assert "PAIN_LOCATION" not in asked
    assert "WOUND_PHOTO" not in asked


# ------------------------------------------------------------------ to FHIR


def test_answers_become_questionnaire_response_items() -> None:
    found = questions()
    kept, _ = checked_answers(
        found,
        {
            "PAIN_LEVEL": 4,
            "PAIN_WORSENING": False,
            "FEVER": NOT_SURE,
            "OTHER_CONCERNS": "Slept badly",
            "DRAIN_COLOR": "serous",
            "TEMPERATURE": {"value": 100.4, "unit": "[degF]"},
            "HEART_RATE": {"value": 90, "unit": "/min"},
            "PAIN_LOCATION": ["head", "belly_navel"],
            "WOUND_ISSUES": True,
            "WOUND_PHOTO": "photo",
        },
    )

    items = {i["linkId"]: i for i in response_items(found, kept)}

    assert list(items) == [q.id for q in found]
    assert items["PAIN_LOCATION"]["answer"] == [
        {"valueString": "belly_navel"},
        {"valueString": "head"},
    ]
    assert "answer" not in items["WOUND_PHOTO"]
    assert [e["valueCode"] for e in items["WOUND_PHOTO"]["extension"]] == ["temp-unknown"]
    assert items["PAIN_LEVEL"]["answer"] == [{"valueInteger": 4}]
    assert items["PAIN_WORSENING"]["answer"] == [{"valueBoolean": False}]
    assert items["FEVER"] == {
        "linkId": "FEVER",
        "text": "Do you have a fever or feel feverish?",
        "extension": [NOT_KNOWN],
    }
    assert "answer" not in items["EATING_DRINKING_NORMALLY"]
    assert items["OTHER_CONCERNS"]["answer"] == [{"valueString": "Slept badly"}]
    assert items["DRAIN_COLOR"]["answer"] == [{"valueString": "serous"}]
    assert items["TEMPERATURE"]["answer"] == [{"valueDecimal": 100.4}]
    assert items["HEART_RATE"]["answer"] == [{"valueInteger": 90}]


def test_a_photo_the_patient_did_not_want_is_told_apart_from_one_that_follows() -> None:
    found = questions()
    kept, _ = checked_answers(
        found,
        {
            "PAIN_LEVEL": 1,
            "PAIN_LOCATION": NOT_SURE,
            "WOUND_ISSUES": True,
            "WOUND_PHOTO": "skipped",
        },
    )

    items = {i["linkId"]: i for i in response_items(found, kept)}

    assert [e["valueCode"] for e in items["WOUND_PHOTO"]["extension"]] == ["asked-declined"]
    assert items["PAIN_LOCATION"]["extension"] == [NOT_KNOWN]


def test_typed_text_that_says_not_sure_stays_text() -> None:
    found = questions()
    kept, _ = checked_answers(found, {"OTHER_CONCERNS": NOT_SURE})

    items = {i["linkId"]: i for i in response_items(found, kept)}

    assert items["OTHER_CONCERNS"]["answer"] == [{"valueString": NOT_SURE}]
    assert "extension" not in items["OTHER_CONCERNS"]


# The app's tests read this same file, so a change of the message is noticed on both sides.
APP_EXAMPLE = (
    Path(__file__).parents[2] / "android/core/data/src/test/resources/checkin-surface.json"
)


def test_the_app_is_tested_with_the_message_we_really_send() -> None:
    assert json.loads(APP_EXAMPLE.read_text()) == surface(questions(), "checkin-1")
