# 0007. The check-in is asked and scored by the main PattaCare system

- **Status:** Accepted
- **Date:** 13 December 2026

## Context

The main PattaCare system already runs the daily check-in on WhatsApp:

- It has one FHIR Questionnaire and adds extra questions for some surgeries and from the rule engine.
- Its rule engine scores the answers and saves a RiskAssessment. For high risk it also saves a Flag and an urgent Task for the care team.

The app's check-in must decide who gets an urgent alert in exactly the same way.

## Options

1. **The main system asks and scores, through a small server-to-server API.** The mobile backend turns its questions into A2UI cards and sends the answers back to it.
2. **The mobile backend saves the answers in Medplum, and the main system notices and scores them.** This needs Medplum server setup too, and the app cannot easily tell the patient "received and checked".
3. **Copy the rule engine into the mobile backend.**

## Decision

Option 1, as described in [main-system-api.md](../main-system-api.md).

## Why

- There is one set of questions and one rule engine, so a danger sign alerts the same way from the app and from WhatsApp.
- Changes to questions or rules need no app or mobile backend release.
- Option 3 would make two copies that drift apart.

## Consequences

- The main project needs this API (approval A12). Until then, the check-in is tested against a stand-in.
- Patients using the app should not also get the WhatsApp check-in link (approval A13). The exception is a check-in the app cannot show.
- The mobile backend never sees or shows the risk level. What the patient is told after a high-risk check-in waits for a doctor (approval A14).
