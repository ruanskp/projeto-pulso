FROM python:3.13-slim AS base
WORKDIR /app
ENV PYTHONDONTWRITEBYTECODE=1
COPY diagnostics/ diagnostics/
USER 65534:65534

FROM base AS test
COPY tests/ tests/
RUN python -m unittest discover -s tests -v

FROM base AS runtime
ENTRYPOINT ["python", "-m", "diagnostics"]
