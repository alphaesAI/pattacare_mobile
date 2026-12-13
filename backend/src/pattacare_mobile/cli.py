"""Staff command line.

Create a one-time activation code for a patient:

    uv run python -m pattacare_mobile.cli issue-code <MRN>

The code is printed once. Give it to the patient; it is not stored in readable form.
"""

import argparse
import asyncio
import sys

import httpx2

from .auth.service import AuthService, PatientNotFoundError
from .config import Settings, get_settings
from .medplum.client import MedplumError
from .medplum.factory import build_medplum_client


async def issue_code(
    mrn: str,
    settings: Settings | None = None,
    transport: httpx2.AsyncBaseTransport | None = None,
) -> int:
    """Create a one-time code and print it. Returns the exit status."""
    settings = settings or get_settings()
    if not settings.medplum_configured:
        print("Medplum and sign-in settings are not complete. See .env.example.", file=sys.stderr)
        return 2
    medplum = build_medplum_client(settings, transport)
    try:
        issued = await AuthService(settings, medplum).issue_code(mrn)
    except PatientNotFoundError:
        print("No single active patient has this hospital number (MRN).", file=sys.stderr)
        return 1
    except MedplumError as exc:
        print(f"Medplum error ({type(exc).__name__}). Nothing was changed.", file=sys.stderr)
        return 1
    finally:
        await medplum.aclose()
    expires = issued.expires_at.astimezone().strftime("%d %b %Y %H:%M %Z")
    print(f"One-time code: {issued.code}")
    print(f"Valid until:   {expires} (single use). Any earlier code no longer works.")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="pattacare_mobile.cli", description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    issue = commands.add_parser("issue-code", help="Create a one-time activation code")
    issue.add_argument("mrn", help="The patient's hospital number (MRN)")
    args = parser.parse_args(argv)
    if args.command == "issue-code":
        return asyncio.run(issue_code(args.mrn))
    return 2  # pragma: no cover - argparse rejects unknown commands


if __name__ == "__main__":
    sys.exit(main())
