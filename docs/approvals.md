# Approvals needed from management

Some steps need a change on the shared Medplum server, or in the main PattaCare project, before they can be finished. Nothing in this list is done until management approves it. Every new step adds its items here, in the same commit as the step.

Server security problems are not listed here, because this repository is public. They were reported separately.

**Status:** Waiting · Approved · Done · Refused

Management approved A1 to A18 on 14 December 2026. A19 to A21 are new and wait for an answer. The team then chose to do A1 to A6, A9, A10, A14 and part 2 of A17 first; the others are on hold until the team says so.

## Summary

| # | Step | What needs approval | Status |
| --- | --- | --- | --- |
| A1 | B3 Sign-in | The mobile backend's own Medplum account | Done (15 Dec 2026) |
| A2 | B3 Sign-in | A sign-in account for patients in Medplum | Done (15 Dec 2026) |
| A3 | B3 Sign-in | The access rule "a patient sees only their own records" | Done (15 Dec 2026) |
| A4 | B3 Sign-in | A sign-in test with one test patient | Done (15 Dec 2026) |
| A5 | B4 Medicines | The access rule also allows reading prescriptions and recording doses | Done (15 Dec 2026) |
| A6 | B4 Medicines | Test prescriptions for test patients | Approved; waiting (see A6) |
| A7 | B4 Medicines | A "Prescribe" screen for doctors in the main PattaCare web app | Approved; on hold |
| A8 | B4 Medicines | No WhatsApp medicine reminders for patients who use the app | Approved; on hold |
| A9 | B5 Readings | The access rule lets patients save and read their own vital-sign readings only | Done (15 Dec 2026) |
| A10 | B5 Readings | A doctor confirms the high/low ranges and the message the patient sees | Approved; waiting for a doctor |
| A11 | B5 Readings | Alerts for very high or low readings, and "patient reported" on the dashboard | Approved; on hold |
| A12 | B6 Check-in | A check-in API in the main PattaCare backend for the mobile backend | Approved; on hold |
| A13 | B6 Check-in | No WhatsApp check-in link for patients who use the app | Approved; on hold |
| A14 | B6 Check-in | A doctor approves what the app shows after a high-risk check-in, and the pulse and drain limits | Approved |
| A15 | A0 Android setup | A Google Play developer account and the app's signing key | Approved; on hold |
| A16 | A1 Sign-in | The hospital phone number the app shows | Approved; on hold |
| A17 | A1 Sign-in | How a forgotten password is reset | Part 2 done (15 Dec 2026); part 1 on hold |
| A18 | A2 Medicines | Google Play's declaration for exact-time medicine reminders | Approved; on hold |
| A19 | A9 Wound photo | The rules for wound photos: who looks, how soon, how long they are kept | Waiting |
| A20 | A9 Wound photo | The access rule lets patients save and read their own wound photos | Waiting |
| A21 | A9 Pain map | A doctor confirms the 16 places on the pain map | Waiting |

## Step B3: patient sign-in

### A1. The mobile backend's own Medplum account

| | |
| --- | --- |
| **What** | A Medplum ClientApplication for the mobile backend, with a client ID and secret |
| **Why** | The backend uses it to find a patient by hospital number, keep one-time codes, and create the patient's login. Without it, nobody can activate the app. |
| **What changes on the server** | One new ClientApplication and its project membership. Medplum only lets **project admins** create logins, so this account needs project-admin rights. |
| **Risk** | High if the secret leaks, because of the admin rights. The secret is kept only in the backend's settings on the server, never in the app or in this repository. Its use is limited to the actions above. |
| **How to undo** | Delete the ClientApplication, or create a new secret. The old secret then stops working at once. |
| **Status** | Done (15 Dec 2026) |

### A2. A sign-in account for patients

| | |
| --- | --- |
| **What** | A second Medplum ClientApplication that patients sign in through. It has no secret and no rights of its own. |
| **Why** | Patients sign in with their own Medplum login, so Medplum checks their password and applies the patient access rule (A3). |
| **What changes on the server** | One new ClientApplication |
| **Risk** | Low. It only allows sign-in, and every patient is still limited by A3. |
| **How to undo** | Delete the ClientApplication. Patients can then no longer sign in. |
| **Status** | Done (15 Dec 2026) |

### A3. Access rule: a patient sees only their own records

| | |
| --- | --- |
| **What** | A Medplum AccessPolicy for patients. For sign-in it allows reading the patient's own Patient record only. |
| **Why** | This is the main protection: even with a valid login, a patient can never see another patient's data. |
| **What changes on the server** | One new AccessPolicy, attached to each patient login when it is created |
| **Risk** | Low, and it lowers risk. Mistakes in it are found by the test in A4 before any real patient uses the app. |
| **How to undo** | Delete the AccessPolicy. Patient logins then cannot read anything. |
| **Status** | Done (15 Dec 2026) |

### A4. Sign-in test with one test patient

| | |
| --- | --- |
| **What** | Using one of the existing test patients: create a one-time code, activate the app, sign in, sign out. Then check that this patient cannot read another patient's record. |
| **Why** | Sign-in has only been tested against a stand-in. Five Medplum behaviours still need confirming on the real server (see [Medplum sign-in research](research/medplum-sign-in.md)). The most important: the login must be linked to the **existing** Patient record, not to a new one. |
| **What changes on the server** | One patient login and one Task (the used code) for that test patient |
| **Risk** | Low. Test data only. |
| **How to undo** | Remove the test login's project membership and the Task |
| **Result** | Done with an existing test patient on 15 December 2026. Setup, sign-out, sign-in, wrong password and password reset all worked, and the patient could not find or read any other patient. Details in [the step file](steps/b3-on-the-real-medplum.md). |
| **Status** | Done (15 Dec 2026) |

## Step B4: medicines

### A5. Access rule also covers medicines

| | |
| --- | --- |
| **What** | Add to the patient access rule (A3): **read** their own MedicationRequest and Medication records; **create and update** their own MedicationAdministration records |
| **Why** | The app shows the patient's prescriptions and records each dose as taken or skipped. Update is needed for "undo within 10 minutes", which marks a record as entered in error. |
| **What changes on the server** | The AccessPolicy from A3 gets these resource types |
| **Risk** | Low. Still limited to the patient's own records. A patient cannot change prescriptions. |
| **How to undo** | Remove the resource types from the AccessPolicy |
| **Status** | Done (15 Dec 2026) |
| **Result** | Dose answers can be created and changed, but **not deleted**: "undo" marks a dose as entered in error, so nothing is lost. Tried first on a practice copy (18 checks), then on the server (16 checks), all passed. Made stricter the same day: a patient can change only the dose answers they recorded themselves, not the hospital's. Details in [the step file](steps/b4-on-the-real-medplum.md). |

### A6. Test prescriptions for test patients

| | |
| --- | --- |
| **What** | A few MedicationRequest records for one or two test patients: medicines with fixed times, morning and night, "when needed", and one with an end date |
| **Why** | The server has no prescriptions at all, so the medicines feature cannot be tried for real without them |
| **What changes on the server** | A few new MedicationRequest records, test data only |
| **Risk** | Low |
| **How to undo** | Delete those records |
| **Status** | Approved; waiting |
| **Why waiting** | The main PattaCare system sends WhatsApp medicine reminders for every active prescription in Medplum. Adding test prescriptions would change the WhatsApp messages some patients get today. Management decides first. |

### A7. A "Prescribe" screen for doctors in the main PattaCare web app

| | |
| --- | --- |
| **What** | A screen in the main PattaCare web app where a doctor or nurse adds a medicine, its dose, its times, and its start and end dates |
| **Why** | Without it, prescriptions can only be added by hand in Medplum. Real use needs a proper screen. |
| **What changes** | Code in the main PattaCare project, not in this repository. It needs its own design and approval. |
| **Risk** | Medium. Wrong times would send wrong reminders, so the screen needs checks and review. |
| **How to undo** | Not released until approved |
| **Status** | Approved; on hold for now |

### A8. No double reminders

| | |
| --- | --- |
| **What** | The main PattaCare system already sends medicine reminders on WhatsApp. Stop those for patients who use the app, so they are not reminded twice. |
| **Why** | Two reminders for the same dose confuse patients, and they may take the medicine twice |
| **What changes** | Code in the main PattaCare project, not in this repository |
| **Risk** | Medium. A patient who stops using the app must get WhatsApp reminders again, so the rule needs care. |
| **How to undo** | Turn the rule off |
| **Status** | Approved; on hold for now |

## Step B5: device readings

### A9. Access rule also covers readings

| | |
| --- | --- |
| **What** | Add to the patient access rule (A3): **create, read and update** their own Observation records in the **vital-signs** category only |
| **Why** | The app saves blood pressure, oxygen, pulse and weight readings and shows them back. Update is needed to delete a wrong typed entry within 10 minutes, which marks it as entered in error. |
| **What changes on the server** | The AccessPolicy from A3 gets the Observation type, limited to the vital-signs category |
| **Risk** | Low. Limited to the patient's own vital signs, so patients do not see other hospital records about them, such as risk scores. Patients will see vital signs taken at the hospital. |
| **How to undo** | Remove the Observation type from the AccessPolicy |
| **Status** | Done (15 Dec 2026) |
| **Result** | Patients read all their own vital signs, including the hospital's, but create and change **only those they recorded themselves**. Nothing can be deleted. Tried first on a practice copy, then on the server (29 checks), all passed. Details in [the step file](steps/b5-on-the-real-medplum.md). |

### A10. A doctor confirms the high/low ranges and the message

| | |
| --- | --- |
| **What** | A doctor checks the draft ranges used to mark a reading high or low, and the message the patient sees for one |
| **Why** | These are medical decisions. Until a doctor confirms them, the app gives no medical advice. |
| **Draft ranges** | Systolic 90 to 139 mmHg · Diastolic 60 to 89 mmHg · Oxygen 95% or more · Pulse 60 to 100 beats/min · Weight: never marked |
| **Draft message** | "This is outside the usual range. If you feel unwell, call the hospital." Changed on 15 December 2026: the first draft said "Your care team will see it", but nobody is alerted to a reading while A11 is on hold. |
| **Also on the Readings screen** | "Nobody is alerted when you save a reading. If you feel unwell, call the hospital." Added on 15 December 2026 (step A3). A doctor checks this line too. |
| **What changes** | Nothing on the server. The confirmed values go into the backend. |
| **Risk** | Medium if wrong: too wide misses real problems, too narrow worries patients for nothing |
| **How to undo** | Change the values |
| **Status** | Approved by management; a doctor has not confirmed the ranges and the message yet, so both stay a draft |

### A11. Alerts and "patient reported" on the dashboard

| | |
| --- | --- |
| **What** | In the main PattaCare system: an alert to the care team when a reading is very high or very low, and readings from the app marked "patient reported" on the dashboard |
| **Why** | Readings are saved in Medplum now, but the dashboard does not show them: its "Vitals & Trends" shows only values from the check-in. And nobody is told about a dangerous one. Patient readings should be clearly told apart from nurse readings. (Corrected on 16 December 2026: this line wrongly said that the dashboard already shows them.) |
| **What changes** | Code in the main PattaCare project, not in this repository. The "very high/low" alert limits need a doctor (as in A10). |
| **Risk** | Medium. Too many alerts are ignored; too few miss problems. |
| **How to undo** | Turn the alert rule off |
| **Status** | Approved; on hold for now |

## Step B6: daily check-in

### A12. A check-in API in the main PattaCare backend

| | |
| --- | --- |
| **What** | Two server-to-server calls in the main PattaCare backend: "today's questions for this patient" and "score and save this check-in". The full description is in [main-system-api.md](main-system-api.md). |
| **Why** | The main system owns the questions and the rule engine. With this API, app and WhatsApp check-ins are asked and scored the same way, and alerts work the same (decision 0007). |
| **What changes** | Code in the main PattaCare project, plus one new secret key shared by the two backends |
| **Risk** | Medium. The API can save check-ins for any patient, so the key must stay on the servers and the address must not be reachable from the internet. |
| **How to undo** | Turn the API off or replace the key. The app then says the check-in is not available. |
| **Status** | Approved; on hold for now |

### A13. No WhatsApp check-in for app users

| | |
| --- | --- |
| **What** | In the main PattaCare system, do not send the daily WhatsApp check-in link to patients who use the app |
| **Why** | Two check-in requests a day confuse patients and can give two scores for one day |
| **What changes** | Code in the main PattaCare project |
| **Risk** | Medium. A patient who stops using the app, or whose check-in the app cannot show, must get the WhatsApp link again. |
| **How to undo** | Turn the rule off |
| **Status** | Approved; on hold for now |

### A14. What the app shows after a high-risk check-in

| | |
| --- | --- |
| **What** | A doctor approves what the patient sees after a high-risk check-in, for example "Please call the hospital now" with a call button. The doctor also confirms the limits that catch typing mistakes for pulse (20 to 250) and drain output (0 to 5000 mL). |
| **Why** | These are medical decisions. Until approved, every patient sees the same message: "Received. Your care team will review your answers. If you feel very unwell, call the hospital." |
| **What changes** | Nothing on the server. The approved wording goes into the backend and the app. |
| **Risk** | Medium if wrong |
| **How to undo** | Change the wording |
| **Status** | Approved |

## Step A0: Android project setup

### A15. Google Play account and the app's signing key

| | |
| --- | --- |
| **What** | A Google Play developer account in the company's name, and a decision on who keeps the app's signing key. The app ID is `com.pattacare.patient`. |
| **Why** | Patients can only install updates of an app signed with the same key. A lost key means a new app that every patient must install again. A key in the wrong hands lets someone publish a fake update. |
| **What changes** | Nothing on any server. A new account at Google, and a key kept safely outside this repository. Google Play App Signing is recommended: Google keeps the final key, and the company keeps an upload key that can be replaced if lost. |
| **Risk** | High if the key leaks or is lost. It is never stored in this repository. |
| **How to undo** | Before the first release, everything can still be changed. After it, the app ID cannot change, and the upload key can only be replaced through Google. |
| **When needed** | Before the first test release to real phones. Not needed for building and testing on emulators. |
| **Status** | Approved; on hold for now |

## Step A1: sign-in screens

### A16. The hospital phone number the app shows

| | |
| --- | --- |
| **What** | The phone number patients call from the app for help, for a forgotten password and when signing in is paused. Also who answers it, and when. |
| **Why** | Patients who cannot sign in need a person to call. A wrong number, or one nobody answers, leaves them stuck. |
| **What changes** | Nothing on any server. The number is set when the app is built. |
| **Risk** | Low |
| **How to undo** | Build the app with another number |
| **Status** | Approved; on hold for now |

### A17. How a forgotten password is reset

| | |
| --- | --- |
| **What** | 1. The process: the patient calls, staff check who they are (for example name, date of birth and surgery date), then give a new one-time code. 2. Allow the backend's Medplum account to set patient passwords with Medplum's `/admin/projects/setpassword`. The backend change is built (step B7) and tested against the stand-in. |
| **Why** | Medplum's invite, which setup uses, does not change the password of a login that already exists. Without the change, a new code does not help a patient who forgot their password. Checking who is calling stops someone else from taking over the account. |
| **What changes** | Nothing new on the server beyond approval A1 (the backend's project-admin account). The server's Medplum version must have `/admin/projects/setpassword`; this is checked read-only first. Staff need the written process. |
| **Risk** | Medium. A reset given to the wrong person opens a patient's records. |
| **How to undo** | Turn the reset off; patients then cannot recover a forgotten password |
| **Until approved** | Staff must not give a new code to a patient who has already set up the app |
| **Status** | Part 2 (setting passwords) done on 15 December 2026. Part 1 (the staff process) is on hold. |

## Step A2: Medicines screen and reminders

### A18. Google Play's declaration for exact-time reminders

| | |
| --- | --- |
| **What** | When the app is published, Google Play asks why it uses exact alarms (`SCHEDULE_EXACT_ALARM`). The answer: medicine reminders at the time the doctor prescribed are the app's main feature. Someone with the Play account (approval A15) fills in the declaration, after reading Google's current policy. |
| **Why** | Google limits exact alarms to apps that need them. A missing or wrong declaration can stop the release or remove the app. |
| **What changes** | Nothing on any server. A form in the Google Play Console. |
| **Risk** | Low. If Google refuses, the app still reminds, up to 10 minutes late. |
| **How to undo** | Remove the permission in a new version |
| **When needed** | Before the first release on Google Play |
| **Status** | Approved; on hold for now |

## Step A9: pain map and wound photo

### A19. The rules for wound photos

| | |
| --- | --- |
| **What** | The hospital decides: who looks at the photos, how soon, how long they are kept, and who deletes one when a patient asks. It also checks the text the patient agrees to. |
| **Why** | A photo of a body is private health data. Patients must know what happens to it, and the app's promises must be true. |
| **What the app says now (draft)** | "Only your care team at the hospital" sees it. It is kept "in your hospital record". "Nobody looks at it right away. If your wound worries you, call the hospital." The patient can "ask the hospital to delete a photo". |
| **What changes** | Nothing on the server. Possibly the text in the app. |
| **Risk** | High if unclear: a patient may wait for an answer to a photo nobody saw |
| **How to undo** | Leave the photo question out. The check-in works without it. |
| **When needed** | Before the first real patient |
| **Status** | Waiting |

### A20. Access rule also covers wound photos

| | |
| --- | --- |
| **What** | Add to the patient access rule (A3): **create, read and find** their own wound photo documents (DocumentReference, only the type "wound photo", only those they made themselves), and **create** the picture itself (Binary) |
| **Why** | Without it, Medplum refuses the photo |
| **What changes on the server** | The AccessPolicy from A3 gets these two resource types. A backup is made first. |
| **Risk** | Low. Patients cannot change or delete a photo, and cannot see other documents about them or photos of others. |
| **How to undo** | Remove the two resource types from the AccessPolicy |
| **Result so far** | Tried on a practice copy with made-up patients, all passed. Details in [the step file](steps/a9-pain-map-and-wound-photo.md). |
| **Status** | Waiting |

### A21. The places on the pain map

| | |
| --- | --- |
| **What** | A doctor checks the 16 places: 6 on the belly, then head, chest, shoulders, arms, legs, upper back and lower back |
| **Why** | Which places matter after an operation is a medical question |
| **What changes** | Nothing on the server. The list is in the backend and the app. |
| **Risk** | Low |
| **How to undo** | Change the list, or leave the question out |
| **Status** | Waiting |
