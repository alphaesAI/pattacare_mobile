import re

import pytest

from pattacare_mobile.auth import codes
from pattacare_mobile.auth.limiter import FailureLock, RateLimit


class FakeClock:
    def __init__(self) -> None:
        self.now = 1000.0

    def __call__(self) -> float:
        return self.now


# ------------------------------------------------------------------ one-time codes


def test_a_new_code_is_8_easy_to_read_characters_with_a_dash() -> None:
    for _ in range(200):
        code = codes.new_code()
        assert re.fullmatch(r"[A-Z2-9]{4}-[A-Z2-9]{4}", code)
        assert not set(code) & set("01OIL")


def test_new_codes_are_random() -> None:
    assert len({codes.new_code() for _ in range(500)}) == 500


@pytest.mark.parametrize("typed", ["K7QM-3HXP", "k7qm3hxp", " K7QM 3HXP ", "k7qm-3hxp"])
def test_a_code_may_be_typed_in_lower_case_or_with_spaces(typed: str) -> None:
    assert codes.normalize_code(typed) == "K7QM3HXP"


@pytest.mark.parametrize("typed", ["", "K7QM", "K7QM-3HXP-9", "K0QM-3HXP", "K7QM-3HX!"])
def test_impossible_codes_are_refused(typed: str) -> None:
    assert codes.normalize_code(typed) is None


def test_only_a_keyed_hash_of_the_code_is_compared() -> None:
    stored = codes.hash_code("K7QM3HXP", "key-one-" * 5)

    assert "K7QM3HXP" not in stored
    assert codes.codes_match("K7QM3HXP", stored, "key-one-" * 5)
    assert not codes.codes_match("K7QM3HXQ", stored, "key-one-" * 5)
    assert not codes.codes_match("K7QM3HXP", stored, "key-two-" * 5)


# ------------------------------------------------------------------ MRN and passwords


@pytest.mark.parametrize(
    ("typed", "expected"),
    [
        (" ARUNAI-001 ", "ARUNAI-001"),
        ("abc12345", "abc12345"),
        ("ABc_02", "ABc_02"),
        ("M1", "M1"),
    ],
)
def test_mrns_keep_their_letters_as_typed(typed: str, expected: str) -> None:
    assert codes.normalize_mrn(typed) == expected


@pytest.mark.parametrize("typed", ["", "-ABC", "_ABC", "AB C", "AB/12", "A" * 41, "ABC@x"])
def test_unusual_mrns_are_refused(typed: str) -> None:
    assert codes.normalize_mrn(typed) is None


def test_the_hidden_login_email_is_made_from_the_patient_record_id() -> None:
    assert (
        codes.login_email("8F2C-AB12", "patients.example") == "patient-8f2c-ab12@patients.example"
    )


@pytest.mark.parametrize(
    ("password", "problem"),
    [("short", "at least 8"), ("x" * 129, "at most 128"), (" " * 10, "only spaces")],
)
def test_password_rules(password: str, problem: str) -> None:
    assert problem in (codes.password_problem(password) or "")


def test_a_long_passphrase_is_allowed() -> None:
    assert codes.password_problem("my dog sleeps on the red sofa") is None


# ------------------------------------------------------------------ locks


def test_five_wrong_passwords_lock_for_fifteen_minutes() -> None:
    clock = FakeClock()
    lock = FailureLock(5, 15 * 60, clock)
    for _ in range(4):
        lock.record_failure("MRN-1")
    assert lock.seconds_locked("MRN-1") == 0

    lock.record_failure("MRN-1")
    assert lock.seconds_locked("MRN-1") == 900
    assert lock.seconds_locked("MRN-2") == 0

    clock.now += 899
    assert lock.seconds_locked("MRN-1") == 1
    clock.now += 1
    assert lock.seconds_locked("MRN-1") == 0


def test_old_wrong_passwords_are_forgotten() -> None:
    clock = FakeClock()
    lock = FailureLock(5, 15 * 60, clock)
    for _ in range(4):
        lock.record_failure("MRN-1")
    clock.now += 15 * 60
    lock.record_failure("MRN-1")

    assert lock.seconds_locked("MRN-1") == 0


def test_a_correct_password_clears_the_count() -> None:
    lock = FailureLock(5, 900, FakeClock())
    for _ in range(4):
        lock.record_failure("MRN-1")
    lock.reset("MRN-1")
    lock.record_failure("MRN-1")

    assert lock.seconds_locked("MRN-1") == 0


def test_rate_limit_allows_a_set_number_per_minute() -> None:
    clock = FakeClock()
    limit = RateLimit(3, 60, clock)

    assert [limit.allow("1.2.3.4") for _ in range(4)] == [True, True, True, False]
    assert limit.allow("5.6.7.8")
    clock.now += 60
    assert limit.allow("1.2.3.4")
