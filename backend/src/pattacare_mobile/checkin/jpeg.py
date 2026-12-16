"""Checks that a file really is a JPEG picture and takes everything out that is not the picture.

A phone's photo can carry the place it was taken, the time, the phone's model and a small copy of
the picture. The app already leaves these out; here they are removed again, whatever was sent. The
picture is not decoded, so a harmful file never reaches a picture library on this server.
"""

import re

MAX_SIDE = 4096

_START, _END = b"\xff\xd8", b"\xff\xd9"
_SCAN, _ADOBE = 0xDA, 0xEE
_FRAMES = (0xC0, 0xC1, 0xC2)  # the kinds of JPEG that phones and browsers can show
_TABLES = (0xC4, 0xDB, 0xDD)
_NOT_PICTURE = (*range(0xE0, 0xF0), 0xFE)  # application data and comments
# The next marker after picture data: not a stuffed zero, a restart marker or filling.
_NEXT_MARKER = re.compile(rb"\xff[^\x00\xd0-\xd7\xff]")


class NotAPhotoError(Exception):
    """The file is not a JPEG picture we can keep."""


def cleaned(data: bytes) -> bytes:
    """The same picture with only what is needed to show it."""
    if not data.startswith(_START):
        raise NotAPhotoError("not a JPEG")
    kept, at = [_START], 2
    frame = scan = False
    while True:
        while data[at : at + 2] == b"\xff\xff":  # filling before a marker
            at += 1
        if at + 2 > len(data) or data[at] != 0xFF:
            raise NotAPhotoError("cut off or damaged")
        marker = data[at + 1]
        if marker == _END[1]:
            if not scan:
                raise NotAPhotoError("no picture in it")
            return b"".join((*kept, _END))  # anything hidden after the end is dropped
        end = at + 2 + int.from_bytes(data[at + 2 : at + 4])
        if end < at + 4:
            raise NotAPhotoError("cut off or damaged")
        segment = data[at:end]
        if marker in _FRAMES:
            if frame or not _fits(segment):
                raise NotAPhotoError("not a usable size")
            frame = True
        elif marker == _SCAN:
            following = _NEXT_MARKER.search(data, end)
            if not frame or following is None:
                raise NotAPhotoError("cut off or damaged")
            scan, end = True, following.start()
            segment = data[at:end]
        elif marker not in (*_TABLES, *_NOT_PICTURE):
            raise NotAPhotoError("an unusual kind of JPEG")
        # Adobe's short marker tells how the colours are stored, so it stays.
        colours = marker == _ADOBE and len(segment) == 16 and segment[4:9] == b"Adobe"
        if colours or marker not in _NOT_PICTURE:
            kept.append(segment)
        at = end


def _fits(frame: bytes) -> bool:
    height, width = int.from_bytes(frame[5:7]), int.from_bytes(frame[7:9])
    return 0 < height <= MAX_SIDE and 0 < width <= MAX_SIDE
