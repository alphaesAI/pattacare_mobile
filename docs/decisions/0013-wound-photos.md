# 0013. Photos of the wound

- **Status:** Accepted for the app and the backend, tested with made-up patients. Use with real patients waits for the rules in approval A19.
- **Date:** 16 December 2026

## Context

When a patient says the wound has a problem, a photo helps the care team more than words. A photo is also the most private thing the app handles, and it is much larger than the answers.

## Options for sending it

1. **Inside the answers.** One request, but then a slow connection can stop the answers too, and the answers matter most.
2. **On its own, after the answers.** The answers arrive first, whatever happens to the photo.

## Decision

- **Option 2.** The check-in says that a photo follows, or that the patient skipped it.
- **The patient agrees first.** Before the first photo, the app says who sees it, where it is kept and how to stop. The time of that agreement goes with each photo. Profile has a switch to turn photos off.
- **Never required.** Every photo screen has "Skip the photo".
- **Our own camera screen.** The photo never reaches the phone's gallery or its backup.
- **Nothing hidden in the photo.** Cameras write the place, the time and the phone's name into a photo. The app draws a new picture without them, and the backend removes them once more.
- **Saved in Medplum as the patient**, with the patient's own sign-in: a `Binary` with the picture, and a `DocumentReference` that names the patient, the check-in and the time of agreement. Only people who may open the patient's record can open the picture.
- **Limits:** JPEG only, 3 MB, 5 photos a day for each patient.
- **On the phone only until midnight.** A photo that was not sent is deleted then.

## Consequences

- The check-in and its photo are two records. They are joined by the ID of the check-in (`https://pattacare.com/fhir/mobile-checkin-id`).
- The patient access rule in Medplum needs two more permissions (approval A20).
- Nobody is alerted to a new photo, and the dashboard does not show it yet. The app says so: "Nobody looks at it right away."
- A patient cannot delete a photo that was sent. The hospital does that on request.
