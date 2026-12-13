# Research: home-monitoring devices

- **Source:** the project's internal research document "Home-monitoring devices across the RPM companies for PattaCare" (27 pages), read on 12 December 2026
- **Used for:** [decision 0005](../decisions/0005-first-devices-and-how-readings-arrive.md)

## What the document compares

Popular home medical devices, and the remote patient monitoring (RPM) companies that make, sell or connect them. It notes that a company *supporting* a device is not the same as *making* it.

## Recommended order

| Priority | Device | Measures |
| --- | --- | --- |
| P0 | Blood pressure monitor | Systolic and diastolic BP, pulse |
| P0 | Pulse oximeter | Oxygen saturation (SpO₂), pulse |
| P0 | Weighing scale | Body weight |
| P1 | Blood glucose meter | Blood glucose |
| P1 | Thermometer | Body temperature |
| P1 | Wearable ECG or multi-parameter patch | Heart rhythm and other signals |
| P2 | Continuous glucose monitor, peak-flow meter, pillbox sensor, smart ring, contactless bed sensor | Only when a care pathway needs them |

## Companies it suggests evaluating first

1. **Tenovi:** many common devices, with a documented API and webhooks
2. **CareSimple:** cellular BP, glucose, weight and SpO₂ devices, focused on North America
3. **LifeSigns:** continuous clinical monitoring
4. **Tricog:** cardiac ECG
5. **VitalConnect:** wearable multi-parameter patch

## Rules it sets

- Design a **device-independent** layer, so readings from many makers can be accepted.
- For every reading, store the **patient, device, value, unit, measured time, received time, source and validation status**, as a FHIR `Observation` that keeps the source device's identity.
- A connected device is **not automatically fit for clinical decisions**.
- Check each device's **availability, regulatory status and integration rights in India** before choosing a supplier.

## What the document does not decide

How readings reach the app. The four common ways, and the choice made, are in [decision 0005](../decisions/0005-first-devices-and-how-readings-arrive.md).
