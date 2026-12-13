# Pattacare mobile backend

A small FastAPI service between the Pattacare Android app and Medplum.

It will handle:

- **Sign-in:** the patient enters their hospital number (MRN) and a one-time code from the hospital, creates a password, and then signs in with MRN and password. Passwords are kept by Medplum.
- **Medicines:** the patient's prescriptions (`MedicationRequest`) and each dose taken or skipped (`MedicationAdministration`).
- **Readings:** blood pressure, oxygen saturation with pulse, and weight, saved as `Observation` records.
- **Check-in:** the day's recovery questions as A2UI cards, with the answers saved as a `QuestionnaireResponse`.

Not built yet. Setup and run instructions will be added with the first code.
