# syntax=docker/dockerfile:1
# --- wheels: build/download all dependencies once ---
FROM python:3.13-slim AS wheels
WORKDIR /w
COPY requirements.txt .
RUN pip wheel --wheel-dir /wheels -r requirements.txt

# --- runtime ---
FROM python:3.13-slim
RUN useradd --system --create-home app
WORKDIR /app
COPY requirements.txt .
COPY --from=wheels /wheels /wheels
RUN pip install --no-cache-dir --no-index --find-links /wheels -r requirements.txt && rm -rf /wheels
COPY app ./app
COPY training ./training
COPY models ./models
USER app
EXPOSE 8000
HEALTHCHECK --interval=15s --timeout=5s --start-period=20s --retries=5 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if b'UP' in urllib.request.urlopen('http://localhost:8000/health').read() else 1)"
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
