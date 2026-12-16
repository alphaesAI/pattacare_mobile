# Step A9: Pain map and wound photo

- **Date:** 16 December 2026
- **Status:** Built, and tested on a real phone with made-up patients and a pretend server.
- **Design:** 14 screens, approved by the user before building
- **Part 1:** [A4](a4-checkin.md)

(Step A9 of the app is not the same as approval A9.)

## What the patient sees

| When | What the app asks |
| --- | --- |
| Pain is more than 0 | "Where does it hurt?" First a picture of the belly with 6 places, then the body from the front and the back, or a list. 16 places, as many as needed. |
| The wound has a problem | "Please take a clear photo of your wound". Before the first photo, the app explains and asks to agree. |

Without pain or a wound problem, these questions do not appear.

- **Left and right are the patient's own.** They change sides on the picture from behind, and the words "Your right" and "Your left" change with them.
- **A changed answer** can call for one more question. The patient gets only that one, not the whole check-in again. If a question no longer applies, its answer is not sent.
- **The photo can always be skipped**, also after seeing it.

## How the photo travels

1. The app's own camera screen takes it. It never reaches the gallery.
2. The app turns it the right way up, makes it at most 1600 pixels long, and draws it again, so no place, time or phone name is inside.
3. "Use this photo" keeps it on the phone. Until then it is only in memory.
4. The answers are sent first. When they are saved, the photo follows.
5. The backend checks it, cleans it again and saves it in Medplum as the patient.
6. The photo is deleted from the phone when it was received, and at midnight in any case.

If the photo does not arrive, the app says that the answers did. The patient can try again or go on without it. Sending twice saves it only once.

See [decision 0013](../decisions/0013-wound-photos.md).

## The new address

`PUT /v1/checkin/{submission_id}/photo?agreed_at=<time>` with the JPEG as the body.

| Reply | Meaning |
| --- | --- |
| 200 | Saved |
| 413 | Larger than 3 MB |
| 415, 422 `invalid_photo` | Not a JPEG photo |
| 422 `not_agreed` | The time of the agreement is missing or not possible |
| 429 `too_many_photos` | More than 5 in 24 hours |
| 400 `stopped` | The phone hung up before the photo was saved |

In [Nginx](../../deploy/nginx/pattacare-mobile.conf) only this address may receive 3 MB. All others stay at 256 KB.

## Found and fixed on the phone

- **A stopped photo still reached the hospital.** The phone had already sent all of it and only waited for the reply when the patient tapped "Stop". Now the backend looks, just before saving, whether the phone is still there. If not, nothing is saved. This also works through Nginx. A photo that was already saved at the moment of the tap stays saved; the hospital can delete it.
- The photo was shown smaller than designed.

## Checks

| Check | Result |
| --- | --- |
| Backend: style, types and tests | 422 tests, all pass |
| Backend: deliberate faults in a separate copy | 22 of 24 caught. The other two: one check that was not needed was removed, and one test was added. |
| App: style, lint, tests and build | 389 tests, all pass |
| Practice with the real Medplum 5.2.18 on a computer, made-up patients | Saved once, also when sent 3 times at the same moment. Another patient cannot find, open or delete it. |
| Nginx, on a computer | 3 MB passes, one byte more does not. A hang-up reaches the backend. |
| Real phone (Android 13), made-up patients | Places on the belly, the body and the list; agreeing; the camera and its light; sending, failing, trying again after the app was closed, stopping, going on without. The photo arrived upright, about 290 KB, without hidden data. Nothing was left on the phone or in the gallery. A second patient on the same phone was asked to agree again. |

## Not done

- On the phone, not tried: refusing the camera, a phone without a camera, and deleting the photo at midnight. Tests cover the screens and the deleting.
- **The main system does not ask these questions yet.** They are described in [main-system-api.md](../main-system-api.md) (approval A12).
- **The doctor's page does not show the places or the photo yet** (approval A11).
- The rules for photos (A19), the permission on the server (A20), and a doctor's check of the places (A21).
