"""The wound photo: what stays of the file, and the upload, against a stand-in for Medplum."""

import asyncio
import base64
import socket
import threading
import time
import uuid
from collections.abc import AsyncIterator, Iterator
from contextlib import contextmanager
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
import uvicorn
from fastapi import FastAPI
from fastapi.testclient import TestClient

from pattacare_mobile.checkin.cards import CHECKIN_ID_SYSTEM
from pattacare_mobile.checkin.jpeg import NotAPhotoError, cleaned
from pattacare_mobile.checkin.photos import (
    AGREED_URL,
    MAX_BYTES,
    MAX_PER_DAY,
    PhotoService,
)
from pattacare_mobile.main import create_app
from tests.conftest import configured_settings
from tests.fake_medplum import FakeMedplum

# Two real pictures of 16 x 12 points, made for this test.
BASELINE = base64.b64decode(
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDABQODxIPDRQSEBIXFRQYHjIhHhwcHj0sLiQySUBMS0dARkVQWnNiUFVt"
    "VkVGZIhlbXd7gYKBTmCNl4x9lnN+gXz/2wBDARUXFx4aHjshITt8U0ZTfHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8"
    "fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHz/wAARCAAMABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAA"
    "BAX/xAAZEAACAwEAAAAAAAAAAAAAAAAAAwIEUWH/xAAVAQEBAAAAAAAAAAAAAAAAAAABA//EABgRAAIDAAAAAAAA"
    "AAAAAAAAAAAEAQID/9oADAMBAAIRAxEAPwCQmjwcmjwpJTDByUwwNGJJptWP/9k="
)
PROGRESSIVE = base64.b64decode(
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDABQODxIPDRQSEBIXFRQYHjIhHhwcHj0sLiQySUBMS0dARkVQWnNiUFVt"
    "VkVGZIhlbXd7gYKBTmCNl4x9lnN+gXz/2wBDARUXFx4aHjshITt8U0ZTfHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8"
    "fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHx8fHz/wgARCAAMABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAA"
    "AwT/xAAVAQEBAAAAAAAAAAAAAAAAAAABAv/aAAwDAQACEAMQAAABjelyf//EABYQAQEBAAAAAAAAAAAAAAAAAAEA"
    "Av/aAAgBAQABBQIxGIIL/8QAFhEBAQEAAAAAAAAAAAAAAAAAAwAB/9oACAEDAQE/ARXb/8QAFhEAAwAAAAAAAAAA"
    "AAAAAAAAAAID/9oACAECAQE/AWof/8QAFBABAAAAAAAAAAAAAAAAAAAAIP/aAAgBAQAGPwIf/8QAFhABAQEAAAAA"
    "AAAAAAAAAAAAAAEQ/9oACAEBAAE/Ic+ab//aAAwDAQACAAMAAAAQ+//EABQRAQAAAAAAAAAAAAAAAAAAAAD/2gAI"
    "AQMBAT8QD//EABURAQEAAAAAAAAAAAAAAAAAAAAB/9oACAECAQE/EKP/xAAWEAEBAQAAAAAAAAAAAAAAAAAAUWH/"
    "2gAIAQEAAT8QwYIUL//Z"
)
NOW = datetime(2026, 12, 16, 10, 0, tzinfo=UTC)


def part(marker: int, content: bytes) -> bytes:
    return bytes([0xFF, marker]) + (len(content) + 2).to_bytes(2) + content


def with_parts(*parts: bytes, picture: bytes = BASELINE) -> bytes:
    return picture[:2] + b"".join(parts) + picture[2:]


WHERE_TAKEN = part(0xE1, b"Exif\0\0GPS-13.08N-80.27E")
COMMENT = part(0xFE, b"taken by somebody")
ADOBE = part(0xEE, b"Adobe\0\x64\0\0\0\0\x01")

# ------------------------------------------------------------------ the file


@pytest.mark.parametrize("picture", [BASELINE, PROGRESSIVE])
def test_the_picture_stays_and_everything_else_goes(picture: bytes) -> None:
    plain = cleaned(picture)

    assert plain.startswith(b"\xff\xd8")
    assert plain.endswith(b"\xff\xd9")
    assert b"JFIF" not in plain
    # All but the JFIF part is still there, byte for byte.
    jfif = 4 + int.from_bytes(picture[4:6]) - 2
    assert plain == picture[:2] + picture[2 + jfif :]
    with_extras = with_parts(WHERE_TAKEN, COMMENT, picture=picture) + b"hidden after the end"
    assert cleaned(with_extras) == plain


def test_the_colour_marker_stays_only_in_its_exact_form() -> None:
    assert ADOBE in cleaned(with_parts(ADOBE))
    longer = part(0xEE, b"Adobe\0\x64\0\0\0\0\x01 and a secret")
    assert b"secret" not in cleaned(with_parts(longer))


def test_filling_between_the_parts_is_allowed() -> None:
    assert cleaned(with_parts(b"\xff\xff" + COMMENT)) == cleaned(BASELINE)


def sized(height: int, width: int) -> bytes:
    at = BASELINE.index(b"\xff\xc0") + 5
    return BASELINE[:at] + height.to_bytes(2) + width.to_bytes(2) + BASELINE[at + 4 :]


def test_the_largest_side() -> None:
    assert cleaned(sized(4096, 4096))
    for height, width in ((4097, 10), (10, 4097), (0, 10), (10, 0)):
        with pytest.raises(NotAPhotoError):
            cleaned(sized(height, width))


SCAN_AT = BASELINE.index(b"\xff\xda")
FRAME_AT = BASELINE.index(b"\xff\xc0")


@pytest.mark.parametrize(
    "data",
    [
        b"",
        b"\xff\xd8",
        b"\xff\xd8\xff\xd9",
        b"\x89PNG\r\n\x1a\n" + b"\0" * 50,
        b"<html><script>alert(1)</script></html>",
        BASELINE[:-2],  # no end
        BASELINE[: SCAN_AT + 6],
        BASELINE[:SCAN_AT] + b"\xff\xd9",  # no picture data
        with_parts(b"\xff\xe1\x00\x01"),  # a length that cannot be
        with_parts(b"\xff\xe1\xff\xff"),  # longer than the file
        with_parts(b"junk"),
        with_parts(part(0xC9, b"\x08" + b"\0" * 14)),  # a kind no phone shows
        with_parts(part(0xF0, b"unknown")),
        # Two frames: the size of the second would not be the one that was checked.
        with_parts(
            BASELINE[FRAME_AT : FRAME_AT + 2 + int.from_bytes(BASELINE[FRAME_AT + 2 :][:2])]
        ),
    ],
)
def test_files_that_are_not_a_photo(data: bytes) -> None:
    with pytest.raises(NotAPhotoError):
        cleaned(data)


def test_a_photo_cut_off_anywhere_is_refused() -> None:
    for length in range(len(BASELINE)):
        with pytest.raises(NotAPhotoError):
            cleaned(BASELINE[:length])


# ------------------------------------------------------------------ the upload


@pytest.fixture
def patient_id(fake: FakeMedplum) -> str:
    return fake.add_patient("ARUNAI-001")


@pytest.fixture
def api(fake: FakeMedplum, patient_id: str) -> Iterator[TestClient]:
    app = create_app(configured_settings(), medplum_transport=fake.transport(), now=lambda: NOW)
    with TestClient(app, raise_server_exceptions=False) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        yield client


def send(api: TestClient, data: bytes = BASELINE, **options: Any):  # type: ignore[no-untyped-def]
    submission = options.get("submission", str(uuid.uuid4()))
    return api.put(
        f"/v1/checkin/{submission}/photo",
        params={"agreed_at": options.get("agreed_at", "2026-12-16T09:58:00+05:30")},
        content=data,
        headers={"Content-Type": "image/jpeg", **options.get("headers", {})},
    )


def test_a_photo_is_saved_for_the_patient_and_the_checkin(
    api: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    submission = str(uuid.uuid4())

    response = send(api, with_parts(WHERE_TAKEN), submission=submission)

    assert (response.status_code, response.json()) == (200, {"status": "received"})
    ((binary_id, binary),) = fake.binaries.items()
    assert binary == {
        "data": cleaned(BASELINE),
        "type": "image/jpeg",
        "belongs_to": f"Patient/{patient_id}",
    }
    (document,) = fake.documents.values()
    assert document["subject"] == {"reference": f"Patient/{patient_id}"}
    assert document["content"] == [
        {"attachment": {"contentType": "image/jpeg", "url": f"Binary/{binary_id}"}}
    ]
    assert document["context"]["related"][0]["identifier"] == {
        "system": CHECKIN_ID_SYSTEM,
        "value": submission,
    }
    assert document["date"] == "2026-12-16T10:00:00+00:00"
    assert document["extension"] == [
        {"url": AGREED_URL, "valueDateTime": "2026-12-16T04:28:00+00:00"}
    ]


def test_sending_the_same_photo_again_saves_once(api: TestClient, fake: FakeMedplum) -> None:
    submission = str(uuid.uuid4())

    first, second = (send(api, submission=submission) for _ in range(2))

    assert first.json() == second.json() == {"status": "received"}
    assert len(fake.binaries) == len(fake.documents) == 1


def test_only_a_few_photos_a_day(api: TestClient, fake: FakeMedplum) -> None:
    sent = [str(uuid.uuid4()) for _ in range(MAX_PER_DAY)]
    for submission in sent:
        assert send(api, submission=submission).status_code == 200

    response = send(api)

    assert response.status_code == 429
    assert response.json()["error"]["code"] == "too_many_photos"
    assert len(fake.binaries) == MAX_PER_DAY
    # One that was saved before is still confirmed.
    assert send(api, submission=sent[0]).status_code == 200
    # Yesterday's do not count.
    for document in fake.documents.values():
        document["date"] = (NOW - timedelta(days=1, minutes=1)).isoformat()
    assert send(api).status_code == 200


@pytest.mark.parametrize(
    ("options", "status", "code"),
    [
        ({"data": b"not a photo"}, 422, "invalid_photo"),
        ({"headers": {"Content-Type": "image/png"}}, 415, "invalid_photo"),
        ({"data": b"\xff" * (MAX_BYTES + 1)}, 413, "photo_too_large"),
        ({"agreed_at": "2026-12-16T10:11:00Z"}, 422, "not_agreed"),
        ({"agreed_at": "2026-12-16T09:00:00"}, 422, "not_agreed"),
        ({"agreed_at": "yes"}, 422, "invalid_request"),
        ({"submission": "short"}, 422, "invalid_request"),
        ({"headers": {"Authorization": "Bearer wrong"}}, 401, "session_expired"),
    ],
)
def test_photos_that_are_refused(
    api: TestClient, fake: FakeMedplum, options: dict[str, Any], status: int, code: str
) -> None:
    response = send(api, **options)

    assert (response.status_code, response.json()["error"]["code"]) == (status, code)
    assert not fake.binaries


def test_a_photo_announced_as_too_large_is_not_even_read(
    api: TestClient, fake: FakeMedplum
) -> None:
    assert send(api, b"\xff" * (MAX_BYTES + 1)).status_code == 413
    assert fake.calls == []


def test_a_large_photo_without_its_length_is_stopped_too(
    api: TestClient, fake: FakeMedplum
) -> None:
    def parts() -> Iterator[bytes]:
        for _ in range(4):
            yield b"\xff" * (1024 * 1024)

    response = send(api, parts())  # type: ignore[arg-type]

    assert response.status_code == 413
    assert not fake.binaries


def test_the_agreement_is_needed(api: TestClient) -> None:
    response = api.put(
        f"/v1/checkin/{uuid.uuid4()}/photo",
        content=BASELINE,
        headers={"Content-Type": "image/jpeg"},
    )

    assert response.status_code == 422


def test_when_medplum_does_not_save_it(api: TestClient, fake: FakeMedplum) -> None:
    fake.policy_allows_photos = False
    assert send(api).status_code == 502
    fake.down = True
    assert send(api).status_code == 503


def test_a_photo_needs_medplum_but_not_the_main_system(client: TestClient) -> None:
    response = send(client, headers={"Authorization": "Bearer any"})

    assert (response.status_code, response.json()["error"]["code"]) == (503, "not_configured")


def test_nothing_about_the_photo_is_logged(
    api: TestClient, capsys: pytest.CaptureFixture[str], caplog: pytest.LogCaptureFixture
) -> None:
    submission = str(uuid.uuid4())
    send(api, submission=submission)

    written = capsys.readouterr()
    logged = written.out + written.err + caplog.text
    assert submission not in logged
    assert "agreed_at" not in logged


# ------------------------------------------------------------------ "Stop sending the photo"


@contextmanager
def running(app: FastAPI) -> Iterator[int]:
    """A real server: the test client cannot hang up."""
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        listener.listen()  # so a call waits until the server is up
        server = uvicorn.Server(uvicorn.Config(app, log_level="critical"))
        thread = threading.Thread(target=server.run, kwargs={"sockets": [listener]})
        thread.start()
        try:
            yield listener.getsockname()[1]
        finally:
            server.should_exit = True
            thread.join(timeout=10)


@pytest.mark.parametrize("hangs_up", [True, False])
def test_a_photo_that_was_stopped_is_not_saved(
    fake: FakeMedplum, patient_id: str, hangs_up: bool, monkeypatch: pytest.MonkeyPatch
) -> None:
    app = create_app(configured_settings(), medplum_transport=fake.transport(), now=lambda: NOW)
    token = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
    reached, go_on, done = threading.Event(), threading.Event(), threading.Event()
    save = PhotoService.save

    async def slowly(*args: Any) -> None:
        *most, chunks, stopped = args

        async def read() -> AsyncIterator[bytes]:
            async for chunk in chunks:
                yield chunk
            # All of the photo is here; now the phone hangs up.
            reached.set()
            await asyncio.to_thread(go_on.wait, 5)

        try:
            await save(*most, read(), stopped)
        finally:
            done.set()

    monkeypatch.setattr(PhotoService, "save", slowly)
    with running(app) as port, socket.create_connection(("127.0.0.1", port)) as phone:
        phone.sendall(
            f"PUT /v1/checkin/{uuid.uuid4()}/photo?agreed_at=2026-12-16T09:00:00Z HTTP/1.1\r\n"
            "Host: test\r\n"
            f"Authorization: {token}\r\nContent-Type: image/jpeg\r\n"
            f"Content-Length: {len(BASELINE)}\r\n\r\n".encode()
            + BASELINE
        )
        assert reached.wait(5)
        if hangs_up:
            phone.close()
            time.sleep(0.2)
        go_on.set()
        assert done.wait(5)

    assert len(fake.binaries) == len(fake.documents) == (0 if hangs_up else 1)


def test_hanging_up_in_the_middle_of_the_photo_is_no_server_error(
    fake: FakeMedplum, patient_id: str, capsys: pytest.CaptureFixture[str]
) -> None:
    app = create_app(configured_settings(), medplum_transport=fake.transport(), now=lambda: NOW)
    token = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
    with running(app) as port:
        with socket.create_connection(("127.0.0.1", port)) as phone:
            phone.sendall(
                f"PUT /v1/checkin/{uuid.uuid4()}/photo?agreed_at=2026-12-16T09:00:00Z HTTP/1.1\r\n"
                f"Host: test\r\nAuthorization: {token}\r\nContent-Type: image/jpeg\r\n"
                f"Content-Length: {len(BASELINE)}\r\n\r\n".encode()
                + BASELINE[:100]
            )
            time.sleep(0.3)
        time.sleep(0.3)

    log = capsys.readouterr()
    assert "Request finished" in log.out + log.err
    assert "Unhandled error" not in log.out + log.err
    assert not fake.binaries
