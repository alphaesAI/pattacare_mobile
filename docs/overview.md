# Overview

## What we are building

**Pattacare** is an Android app for patients recovering at home after surgery. It is for patients only: there are no staff, admin or other role logins in the app. Doctors and nurses keep using the Pattacare web dashboard.

The app has three features:

| Feature | What the patient does |
| --- | --- |
| **Device readings** | Records blood pressure, oxygen saturation with pulse, and weight, typed in by hand or read from Health Connect. More devices come later. |
| **Daily check-in** | Answers the day's recovery questions on A2UI cards. |
| **Medication reminders** | Gets a reminder for each prescribed dose and taps Taken or Skip. A dose with no answer becomes Missed. |

The patient signs in with their hospital number (MRN) and a password they create themselves, after the hospital gives them a one-time code.

## How the parts connect

```
Android app  ──https──▶  Mobile backend  ──▶  Medplum (FHIR R4)  ◀──  Pattacare web dashboard
```

- The **Android app** (Kotlin, Jetpack Compose) talks only to the mobile backend.
- The **mobile backend** (Python, FastAPI) handles sign-in, checks readings, and reads and writes the patient's records in Medplum.
- **Medplum** stores all health data as FHIR R4 resources. The web dashboard already uses the same Medplum, so the care team sees what patients send.

| App data | FHIR resource |
| --- | --- |
| Patient | `Patient` |
| Prescription | `MedicationRequest` |
| Dose taken or skipped | `MedicationAdministration` |
| Device reading | `Observation` |
| Check-in answers | `QuestionnaireResponse` |

## Plan

| Step | What | Needs approval on the Medplum server? |
| --- | --- | --- |
| S0 | Repository setup | No |
| B1 | Backend skeleton with a health check | No |
| B2 | The backend's own Medplum account and access rule | Yes |
| B3 | Patient sign-in | Yes, for test patient logins |
| B4 | Medicines and dose records | Yes, for test prescriptions |
| B5 | Device readings | Yes, for test readings |
| B6 | Check-in with A2UI cards | Yes, for test check-ins |
| B7 | Run the backend on the server | Yes |
| A1 onward | The Android app | No |

Code for B3 to B6 is written and tested first against a stand-in Medplum inside the tests. It is connected to the real Medplum server only after approval.

## How we work

- One step at a time. Each step is explained first, built only after the user says OK, shown to the user, then committed and pushed only on the user's OK.
- Industry practice for Android and backend code: tests, strict code checks, automatic checks on GitHub, no secrets in code, no patient data in logs.
- Only test patients and made-up data are used.
