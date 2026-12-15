# Step B6: daily check-in with A2UI cards

- **Date:** 13 December 2026
- **Commit:** `feat(backend): add the daily check-in with A2UI cards` (see the git history)
- **Status:** Built and tested against stand-ins for Medplum and the main PattaCare system. Real use waits for management's approval: items A12 to A14 in [approvals.md](../approvals.md).
- **Decision:** [0007, check-in asked and scored by the main system](../decisions/0007-checkin-scored-by-the-main-system.md). **API:** [main-system-api.md](../main-system-api.md)

## Why

The daily check-in is one of the app's three features. After surgery, the patient answers a few recovery questions each day. The care team is alerted when the answers show a problem.

## What was checked first (read only, in the main PattaCare project)

- The check-in has one FHIR Questionnaire. Extra questions are added for some surgeries (for example drain colour and temperature after liver and pancreas operations) and from the rule engine.
- The rule engine scores the answers and saves a RiskAssessment, and for high risk a Flag and an urgent Task.
- The patient is told "received" only when Medplum saved it.
- The earlier voice work used A2UI 1.0 with PattaCare's own card set. That work is kept aside on its own branch.

## Decisions made with the user

| Question | Decision |
| --- | --- |
| Where scoring happens | The main system, through a small protected API (decision 0007, approval A12) |
| Cards | The same A2UI card set as the earlier design. One card per screen, then review. |
| How often | Once a day, with the phone reminder at the hospital's check-in time |
| Double check-ins | No WhatsApp check-in link for app users (approval A13) |

## How it works

1. `GET /v1/checkin/today`: the backend checks the patient's sign-in, then asks the main system for today's questions.
   - It turns them into **one A2UI 1.0 `createSurface` message**: a `CheckInSteps` component listing the question cards in order, then `ReviewAnswers`.
   - The app moves between cards without the network.
   - Answers live in the surface's data model under `/answers/<questionId>`.
2. The patient answers. Every card except pain and short text has **"I'm not sure"**, which is never the same as "No".
3. `POST /v1/checkin` with:
   - the `checkin_id`, a fingerprint of today's questions
   - a one-time `submission_id` made by the phone
   - the answers

   The backend then:
   - loads today's questions again; if they changed, it answers "questions changed" and the app reloads
   - checks every answer against its card and checks required questions
   - builds a FHIR QuestionnaireResponse and hands it to the main system
4. **"Received" only when the main system confirms it saved the check-in.** Otherwise the patient is told it was not saved and to try again. Sending the same check-in again saves it once.

## The card set

Catalogue `https://pattacare.com/a2ui/catalogs/checkin-mobile/v1`:

| Card | For | Answer |
| --- | --- | --- |
| `PainScale` | `PAIN_LEVEL` (integer) | 0 to 10 |
| `YesNo` | boolean questions | yes, no, or not sure |
| `ChoiceCards` | choice questions with 2 to 12 different options | one option's code, or not sure |
| `DrainPicker` | the drain colour question, when it has exactly the four known colours | one option's code, or not sure |
| `Measurement` | temperature (°C or °F), pulse, drain output | a number with its unit, within limits that catch typing mistakes; or not sure |
| `ShortText` | string or text questions | up to 300 characters |
| `CheckInSteps` | the order of the cards | none |
| `MedicineChecklist` | today's doses, just before the review | saved as medicine answers, not with the check-in |
| `ReviewAnswers` | the last screen | sends the answers |

`DrainPicker`, `MedicineChecklist`, a `shortLabel` on each card and `surgery_day` were added in [step A4](a4-checkin.md).

**If any question has no fitting card**, for example a photo, a date, a number without known units, or a conditional question, the whole check-in is **not shown in the app**. The patient is asked to call the hospital or use the hospital's link. A question is never left out.

## What was built

| Part | File | What it does |
| --- | --- | --- |
| Endpoints | `api/checkin.py` | `GET /v1/checkin/today`, `POST /v1/checkin` |
| Cards | `checkin/cards.py` | Questions to cards, the A2UI message, answer checks, answers to FHIR |
| Check-in service | `checkin/service.py` | Today's state, sending, "received" only when saved |
| Main system client | `mainsystem/client.py` | The only code that calls the main system, with the backend's key |
| Settings | `config.py` | The main system's address (https only) and key (at least 32 characters). Without them the check-in answers 503. |

## Problem found during the step

A typed answer of exactly "not-sure" in a text box would have been saved as "I'm not sure". It is now kept as text. A test checks this.

## Checks

- **285 tests pass**, 70 of them new (44 for the cards and answers, 26 end to end). Ruff, ruff format and strict mypy pass.
- **The tests were proven to catch faults:** with changed questions accepted, with required answers not needed, and with unknown question types turned into text boxes, tests failed each time.
- The logs never contain answers, question IDs, patient IDs, submission IDs or the backend's key.

## Not done yet

- The API in the main PattaCare project (approval A12, [main-system-api.md](../main-system-api.md))
- No WhatsApp check-in for app users (approval A13)
- What the app shows after a high-risk check-in, and the pulse and drain limits (approval A14)
- The daily reminder on the phone. The cards are done in [step A4](a4-checkin.md).
