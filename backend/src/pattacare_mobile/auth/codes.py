"""One-time activation codes, MRN handling and password rules.

Hospital numbers (MRNs) are matched exactly as the hospital stores them: "abc123456" and
"ABC123456" can be two different patients, and Medplum compares identifiers letter for letter.

A code is 8 characters from an alphabet without look-alikes (no 0/O, 1/I/L), shown as
`XXXX-XXXX`: about 40 bits. Only an HMAC of the code is stored, with a secret key, so a copy of
the stored value is useless without the key.
"""

import hashlib
import hmac
import re
import secrets

CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
CODE_LENGTH = 8

_MRN = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_-]{0,39}$")

PASSWORD_MIN_LENGTH = 8
PASSWORD_MAX_LENGTH = 128


def new_code() -> str:
    """A new random code, formatted for people: `K7QM-3HXP`."""
    raw = "".join(secrets.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))
    return f"{raw[:4]}-{raw[4:]}"


def normalize_code(code: str) -> str | None:
    """Accept lower case, spaces and dashes. None if it cannot be a valid code."""
    cleaned = re.sub(r"[\s-]", "", code).upper()
    if len(cleaned) != CODE_LENGTH or any(c not in CODE_ALPHABET for c in cleaned):
        return None
    return cleaned


def hash_code(normalized_code: str, key: str) -> str:
    return hmac.new(key.encode(), normalized_code.encode(), hashlib.sha256).hexdigest()


def codes_match(normalized_code: str, stored_hash: str, key: str) -> bool:
    return hmac.compare_digest(hash_code(normalized_code, key), stored_hash)


def normalize_mrn(mrn: str) -> str | None:
    """The MRN exactly as typed, without spaces at the ends: letters (either case), digits,
    dashes and underscores, 1 to 40 characters. Letters keep their case."""
    cleaned = mrn.strip()
    return cleaned if _MRN.fullmatch(cleaned) else None


def login_email(patient_id: str, domain: str) -> str:
    """The hidden Medplum login email of a patient. The patient never sees it.

    It is made from the Patient record's id, which is unique and never changes. An MRN would not
    do: two MRNs that differ only in capital letters would get the same email.
    """
    return f"patient-{patient_id.lower()}@{domain}"


def password_problem(password: str) -> str | None:
    """Why a new password is not allowed, or None. Medplum also refuses breached passwords."""
    if len(password) < PASSWORD_MIN_LENGTH:
        return f"Use at least {PASSWORD_MIN_LENGTH} characters."
    if len(password) > PASSWORD_MAX_LENGTH:
        return f"Use at most {PASSWORD_MAX_LENGTH} characters."
    if not password.strip():
        return "The password cannot be only spaces."
    return None
