PROTO_DIR ?= ../../proto
PY ?= python

.PHONY: gen test lint
gen:
	mkdir -p gen
	$(PY) -m grpc_tools.protoc -I $(PROTO_DIR) --python_out=gen --grpc_python_out=gen \
		$(PROTO_DIR)/fintech/fraud/v1/fraud.proto

test: gen
	$(PY) -m pytest

lint:
	$(PY) -m ruff check . && $(PY) -m ruff format --check .
