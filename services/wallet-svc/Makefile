# Requires: buf, protoc-gen-go, protoc-gen-go-grpc on PATH (go install ...@latest into ~/go/bin).
.PHONY: gen test lint
gen:
	PATH="$$PATH:$$HOME/go/bin" buf generate ../../proto --template buf.gen.yaml --path ../../proto/fintech/wallet
test:
	go vet ./... && go test ./...
lint:
	golangci-lint run ./...
