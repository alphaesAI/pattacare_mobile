"""A stand-in for the main PattaCare system's check-in API, used only in tests.

It follows docs/main-system-api.md: today's questions for a patient, and saving a check-in once
per submission ID. It never talks to a real server.
"""

import copy
import json
from dataclasses import dataclass, field
from typing import Any

import httpx2

MAIN_KEY = "main-system-key-for-tests-0123456789abcdef"

DAILY = {
    "resourceType": "Questionnaire",
    "url": "https://pattacare.com/Questionnaire/LAP_CHOLE_DAILY",
    "version": "1.0",
    "status": "active",
    "item": [
        {
            "linkId": "PAIN_LEVEL",
            "text": "What is your pain level from 0-10?",
            "type": "integer",
            "required": True,
        },
        {
            "linkId": "PAIN_WORSENING",
            "text": "Is your pain getting worse compared to yesterday?",
            "type": "boolean",
            "required": True,
        },
        {
            "linkId": "FEVER",
            "text": "Do you have a fever or feel feverish?",
            "type": "boolean",
            "required": True,
        },
        {
            "linkId": "EATING_DRINKING_NORMALLY",
            "text": "Are you able to eat and drink normally?",
            "type": "boolean",
        },
        {
            "linkId": "OTHER_CONCERNS",
            "text": "Anything else you want to tell your care team?",
            "type": "string",
        },
    ],
}

WHIPPLE_EXTRA = [
    {
        "linkId": "DRAIN_COLOR",
        "text": "What is the appearance and color of your abdominal drain fluid?",
        "type": "choice",
        "answerOption": [
            {"valueCoding": {"code": "serous", "display": "Clear / Serous"}},
            {"valueCoding": {"code": "serosanguinous", "display": "Pink / Serosanguinous"}},
            {"valueCoding": {"code": "cloudy_brown", "display": "Cloudy / Brown / Purulent"}},
            {"valueCoding": {"code": "bilious", "display": "Green / Bilious / Pancreatic juice"}},
        ],
    },
    {"linkId": "TEMPERATURE", "text": "What is your temperature today?", "type": "decimal"},
    {"linkId": "HEART_RATE", "text": "What is your resting pulse?", "type": "integer"},
]

PAIN_LOCATION = {
    "linkId": "PAIN_LOCATION",
    "text": "Where does it hurt?",
    "type": "choice",
    "repeats": True,
    "required": True,
    "enableWhen": [{"question": "PAIN_LEVEL", "operator": ">", "answerInteger": 0}],
    "answerOption": [
        {"valueCoding": {"code": code}}
        for code in (
            *("belly_upper_right", "belly_upper_middle", "belly_upper_left"),
            *("belly_lower_right", "belly_navel", "belly_lower_left"),
            *("head", "chest", "shoulder_right", "shoulder_left", "arm_right", "arm_left"),
            *("leg_right", "leg_left", "back_upper", "back_lower"),
        )
    ],
}
WOUND_PHOTO = {
    "linkId": "WOUND_PHOTO",
    "text": "Please take a clear photo of your wound",
    "type": "attachment",
    "enableWhen": [{"question": "WOUND_ISSUES", "operator": "=", "answerBoolean": True}],
}
WOUND = [
    {
        "linkId": "WOUND_ISSUES",
        "text": "Is your wound red, swollen, open or leaking?",
        "type": "boolean",
        "required": True,
    },
    WOUND_PHOTO,
]


@dataclass
class FakeMainSystem:
    questionnaires: dict[str, dict[str, Any]] = field(default_factory=dict)  # patient ID -> Q
    done_today: set[str] = field(default_factory=set)
    surgery_days: dict[str, Any] = field(default_factory=dict)  # patient ID -> day
    saved: dict[str, dict[str, Any]] = field(default_factory=dict)  # submission ID -> request
    calls: list[str] = field(default_factory=list)
    down: bool = False
    cannot_save: bool = False

    def enrol(self, patient_id: str, *, whipple: bool = False, pictures: bool = False) -> None:
        """`pictures`: also the pain map and the wound photo."""
        questionnaire = copy.deepcopy(DAILY)
        if pictures:
            questionnaire["item"].insert(1, copy.deepcopy(PAIN_LOCATION))
            questionnaire["item"][-1:-1] = copy.deepcopy(WOUND)
        if whipple:
            questionnaire["item"].extend(copy.deepcopy(WHIPPLE_EXTRA))
        self.questionnaires[patient_id] = questionnaire

    def transport(self) -> httpx2.MockTransport:
        return httpx2.MockTransport(self.handle)

    def handle(self, request: httpx2.Request) -> httpx2.Response:
        self.calls.append(f"{request.method} {request.url.path}")
        if self.down:
            raise httpx2.ConnectError("Main system is down", request=request)
        if request.headers.get("authorization") != f"Bearer {MAIN_KEY}":
            return httpx2.Response(401, json={"detail": "Unauthorized"})
        parts = request.url.path.strip("/").split("/")
        if parts[:3] != ["internal", "mobile", "v1"] or len(parts) != 6 or parts[3] != "patients":
            return httpx2.Response(404, json={"detail": "Not found"})
        patient_id, action = parts[4], parts[5]
        questionnaire = self.questionnaires.get(patient_id)
        if questionnaire is None:
            return httpx2.Response(404, json={"detail": "No active care episode"})
        if request.method == "GET" and action == "checkin":
            return httpx2.Response(
                200,
                json={
                    "questionnaire": questionnaire,
                    "done_today": patient_id in self.done_today,
                    "surgery_day": self.surgery_days.get(patient_id),
                },
            )
        if request.method == "POST" and action == "checkins":
            return self._save(patient_id, json.loads(request.content))
        return httpx2.Response(405, json={"detail": "Method not allowed"})

    def _save(self, patient_id: str, body: dict[str, Any]) -> httpx2.Response:
        submission_id = body["submission_id"]
        response = body["questionnaire_response"]
        if response["subject"]["reference"] != f"Patient/{patient_id}":
            return httpx2.Response(400, json={"detail": "Subject does not match"})
        earlier = self.saved.get(submission_id)
        if earlier is not None:
            if earlier["patient_id"] != patient_id or earlier["items"] != response["item"]:
                return httpx2.Response(409, json={"detail": "Submission ID already used"})
            return httpx2.Response(200, json=earlier["reply"])
        if self.cannot_save:
            return httpx2.Response(503, json={"detail": "Medplum did not save the check-in"})
        reply = {
            "submission_id": submission_id,
            "saved": True,
            "saved_at": "2026-12-13T10:00:00+00:00",
        }
        self.saved[submission_id] = {
            "patient_id": patient_id,
            "items": response["item"],
            "response": response,
            "reply": reply,
        }
        self.done_today.add(patient_id)
        return httpx2.Response(200, json=reply)
