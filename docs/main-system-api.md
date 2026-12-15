# The main PattaCare system's check-in API (proposal)

**Status:** Proposed. It does not exist yet. Building it in the main PattaCare project needs management's approval (A12 in [approvals.md](approvals.md)). Until then, the mobile backend is tested against a stand-in (`backend/tests/fake_main_system.py`).

**Why:** the main system owns the check-in questions (including the extra questions for each surgery) and scores the answers with its rule engine. The mobile backend uses this API so app and WhatsApp check-ins are always asked and scored the same way. See [decision 0007](decisions/0007-checkin-scored-by-the-main-system.md).

## Who may call it

- Only the mobile backend, server to server. Never the phone.
- Every call carries `Authorization: Bearer <key>`. The key is at least 32 random characters, kept only in the two servers' settings, and can be replaced at any time.
- The patient is named by their Medplum Patient ID. The mobile backend has already checked the patient's own sign-in before calling.
- The address should not be reachable from the internet, only from the mobile backend.

## `GET /internal/mobile/v1/patients/{patient_id}/checkin`

Today's questions for one patient.

**200:**

```json
{
  "questionnaire": { "resourceType": "Questionnaire", "url": "...", "version": "1.0", "item": ["..."] },
  "done_today": false,
  "surgery_day": 6
}
```

- `questionnaire`: the FHIR Questionnaire exactly as the written check-in uses it today, with the surgery-specific and rule-engine questions already added
- `done_today`: true when today's check-in was already saved, from the app or from WhatsApp
- `surgery_day` (optional): whole days since the operation, for "It is day 6 after your surgery" in the app. Leave it out or send `null` when it is not known; the app then shows no day.

**404:** the patient is unknown, or has no active care episode, so there is no check-in.

## `POST /internal/mobile/v1/patients/{patient_id}/checkins`

Score and save one check-in.

**Body:**

```json
{
  "submission_id": "a one-time ID the phone made for this check-in",
  "questionnaire_response": { "resourceType": "QuestionnaireResponse", "status": "completed", "subject": {"reference": "Patient/<id>"}, "item": ["..."] }
}
```

The main system must:

1. Check that `subject` is the patient in the address.
2. Check the answers against its Questionnaire, as the written check-in does.
3. Score them with the patient's rule set, and save the QuestionnaireResponse, RiskAssessment, and any Flag and Task, exactly as for a written check-in.
4. Treat the same `submission_id` with the same answers as the same check-in: return the first result and save nothing more.

"I'm not sure" arrives as an item with no answer and the standard extension `data-absent-reason` = `asked-unknown`, as in the earlier card design.

**200** only when everything was saved:

```json
{ "submission_id": "...", "saved": true, "saved_at": "2026-12-13T10:00:00+00:00" }
```

**409:** this `submission_id` was already used with other answers.
**503:** not saved (for example Medplum failed). The patient is told it was not saved and to try again.

The risk level is deliberately **not** returned. What the app shows after a high-risk check-in waits for a doctor's approval (A14).
