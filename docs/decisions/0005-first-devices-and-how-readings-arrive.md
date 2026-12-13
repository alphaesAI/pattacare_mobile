# 0005. First devices: BP, oxygen with pulse, and weight, by manual entry and Health Connect

- **Status:** Accepted
- **Date:** 12 December 2026
- **Research:** [research/devices.md](../research/devices.md)

## Context

The device research ranks home devices as P0 (first), P1 (next) and P2 (later), and asks for a device-independent design. It does not say how readings reach the app.

## Options for how readings arrive

1. **Manual entry:** the patient types the number from their device.
2. **Health Connect:** Android's health hub. Many brand apps share readings there, and our app reads them with the patient's permission.
3. **Bluetooth:** the app talks to each device directly.
4. **Vendor cloud:** the device sends readings to the vendor, and the vendor forwards them to our backend.

## Decision

Start with the three **P0** devices: blood pressure monitor, pulse oximeter and weighing scale. Readings arrive by **manual entry** and **Health Connect**.

## Why

- They work with many brands, without a vendor contract or per-device work.
- They work in India today.
- Bluetooth and vendor clouds can be added later for chosen devices, without changing how readings are stored.

## Consequences

- Each reading is saved as a FHIR `Observation` with: patient, device, value, unit, measured time, received time, source (manual or Health Connect) and validation status.
- P1 and P2 devices, Bluetooth and vendor clouds come later.
