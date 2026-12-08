# Build context = repo root.
FROM python:3.12-slim AS build
WORKDIR /src
RUN python -m venv /opt/venv
ENV PATH=/opt/venv/bin:$PATH
COPY services/fraud-svc/pyproject.toml .
RUN python - <<'PY' > /tmp/deps.txt
import tomllib
d = tomllib.load(open("pyproject.toml", "rb"))["project"]
print("\n".join(d["dependencies"] + ["grpcio-tools==1.86.0"]))
PY
RUN pip install --no-cache-dir -r /tmp/deps.txt
COPY proto/ proto/
RUN mkdir -p /gen && python -m grpc_tools.protoc -I proto --python_out=/gen --grpc_python_out=/gen \
    proto/fintech/fraud/v1/fraud.proto

FROM python:3.12-slim
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 PYTHONPATH=/app:/app/gen PATH=/opt/venv/bin:$PATH
RUN useradd --system --uid 10001 --no-create-home app
COPY --from=build /opt/venv /opt/venv
WORKDIR /app
COPY services/fraud-svc/app ./app
COPY --from=build /gen ./gen
USER 10001
EXPOSE 50051 8080
CMD ["python", "-m", "app.main"]
