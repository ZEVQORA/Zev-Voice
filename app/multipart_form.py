"""Streaming multipart/form-data reader that keeps everything in memory.

Why not Starlette's request.form(): it spools file parts larger than 1 MiB to
a temporary file on disk. Raw audio must not touch disk, and the size limit
must be enforced while the body streams in, not after.
"""

from __future__ import annotations

from dataclasses import dataclass, field

from fastapi import Request
from python_multipart.multipart import MultipartParser, parse_options_header

from . import errors
from .errors import ApiError

MAX_TEXT_FIELD_BYTES = 1024
MAX_PARTS = 8
FORM_OVERHEAD_BYTES = 64 * 1024


@dataclass
class ParsedForm:
    fields: dict[str, str] = field(default_factory=dict)
    files: dict[str, bytes] = field(default_factory=dict)


@dataclass
class _Part:
    name: str | None = None
    is_file: bool = False
    data: bytearray = field(default_factory=bytearray)


async def read_form(request: Request, *, file_fields: set[str], text_fields: set[str],
                    max_file_bytes: int) -> ParsedForm:
    content_type = request.headers.get("content-type", "")
    ctype, params = parse_options_header(content_type)
    if ctype != b"multipart/form-data" or b"boundary" not in params:
        raise ApiError(415, errors.INVALID_REQUEST, "Content-Type must be multipart/form-data")

    max_body = max_file_bytes + FORM_OVERHEAD_BYTES
    declared = request.headers.get("content-length")
    if declared is not None:
        try:
            if int(declared) > max_body:
                raise ApiError(413, errors.AUDIO_TOO_LARGE, f"Audio exceeds {max_file_bytes} bytes")
        except ValueError:
            raise ApiError(400, errors.INVALID_REQUEST, "Invalid Content-Length") from None

    form = ParsedForm()
    parts: list[_Part] = []
    current: list[_Part | None] = [None]
    header_field = bytearray()
    header_value = bytearray()
    headers: dict[bytes, bytes] = {}
    failure: list[ApiError] = []

    def fail(exc: ApiError) -> None:
        if not failure:
            failure.append(exc)

    def on_part_begin() -> None:
        headers.clear()
        part = _Part()
        current[0] = part
        parts.append(part)
        if len(parts) > MAX_PARTS:
            fail(ApiError(400, errors.INVALID_REQUEST, "Too many form parts"))

    def on_header_field(data: bytes, start: int, end: int) -> None:
        header_field.extend(data[start:end])

    def on_header_value(data: bytes, start: int, end: int) -> None:
        header_value.extend(data[start:end])

    def on_header_end() -> None:
        headers[bytes(header_field).lower()] = bytes(header_value)
        header_field.clear()
        header_value.clear()

    def on_headers_finished() -> None:
        part = current[0]
        assert part is not None
        _, opts = parse_options_header(headers.get(b"content-disposition", b""))
        name = opts.get(b"name")
        part.name = name.decode("utf-8", "replace") if name is not None else None
        part.is_file = b"filename" in opts
        if part.name is None:
            fail(ApiError(400, errors.INVALID_REQUEST, "Form part without a name"))
        elif part.name in file_fields:
            if not part.is_file:
                fail(ApiError(400, errors.INVALID_REQUEST, f"Field '{part.name}' must be a file"))
        elif part.name in text_fields:
            if part.is_file:
                fail(ApiError(400, errors.INVALID_REQUEST, f"Field '{part.name}' must be text"))
        else:
            fail(ApiError(400, errors.INVALID_REQUEST, f"Unknown form field '{part.name}'"))

    def on_part_data(data: bytes, start: int, end: int) -> None:
        part = current[0]
        if part is None or failure:
            return
        part.data.extend(data[start:end])
        limit = max_file_bytes if part.is_file else MAX_TEXT_FIELD_BYTES
        if len(part.data) > limit:
            if part.is_file:
                fail(ApiError(413, errors.AUDIO_TOO_LARGE, f"Audio exceeds {max_file_bytes} bytes"))
            else:
                fail(ApiError(400, errors.INVALID_REQUEST, f"Field '{part.name}' is too long"))

    def on_part_end() -> None:
        part = current[0]
        current[0] = None
        if part is None or part.name is None or failure:
            return
        if part.name in form.files or part.name in form.fields:
            fail(ApiError(400, errors.INVALID_REQUEST, f"Duplicate field '{part.name}'"))
            return
        if part.is_file:
            form.files[part.name] = bytes(part.data)
        else:
            try:
                form.fields[part.name] = part.data.decode("utf-8")
            except UnicodeDecodeError:
                fail(ApiError(400, errors.INVALID_REQUEST, f"Field '{part.name}' is not UTF-8"))
        part.data.clear()

    parser = MultipartParser(
        params[b"boundary"],
        callbacks={
            "on_part_begin": on_part_begin,
            "on_part_data": on_part_data,
            "on_part_end": on_part_end,
            "on_header_field": on_header_field,
            "on_header_value": on_header_value,
            "on_header_end": on_header_end,
            "on_headers_finished": on_headers_finished,
        },
    )

    received = 0
    try:
        async for chunk in request.stream():
            received += len(chunk)
            if received > max_body:
                raise ApiError(413, errors.AUDIO_TOO_LARGE, f"Audio exceeds {max_file_bytes} bytes")
            parser.write(chunk)
            if failure:
                raise failure[0]
        parser.finalize()
    except ApiError:
        raise
    except Exception:
        raise ApiError(400, errors.INVALID_REQUEST, "Malformed multipart body") from None
    finally:
        for part in parts:
            part.data.clear()

    if failure:
        raise failure[0]
    return form
