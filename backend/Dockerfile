# syntax=docker/dockerfile:1
# Pattacare mobile backend. Build from the backend/ folder:  docker build -t pattacare-mobile-backend .

# The base image is pinned by digest so a rebuild cannot silently change it.
ARG PYTHON_IMAGE=python:3.13-slim@sha256:168d3a5d10f2152f8e8d77b6843ac82c22a846cfefeef7afdf9aa630404e82a7

# ---- Build: install the locked dependencies into a virtual environment ----
FROM ${PYTHON_IMAGE} AS build
RUN pip install --no-cache-dir uv==0.11.17
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never
WORKDIR /app
COPY pyproject.toml uv.lock README.md ./
RUN uv sync --locked --no-dev --no-install-project
COPY src ./src
RUN uv sync --locked --no-dev --no-editable

# ---- Run: only the virtual environment, as a non-root user ----
FROM ${PYTHON_IMAGE}
RUN useradd --system --uid 10001 --no-create-home appuser
COPY --from=build --chown=appuser:appuser /app/.venv /app/.venv
ENV PATH="/app/.venv/bin:$PATH" \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PATTACARE_ENVIRONMENT=production
USER appuser
# Which commit this image was built from. CI sets it.
ARG REVISION=unknown
LABEL org.opencontainers.image.source="https://github.com/alphaesAI/pattacare_mobile" \
      org.opencontainers.image.revision="${REVISION}"
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=2)"]
CMD ["uvicorn", "pattacare_mobile.main:app", "--host", "0.0.0.0", "--port", "8000", "--no-server-header"]
