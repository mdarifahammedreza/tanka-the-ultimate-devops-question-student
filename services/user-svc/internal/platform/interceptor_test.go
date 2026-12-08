package platform

import (
	"context"
	"io"
	"testing"

	"github.com/prometheus/client_golang/prometheus"
	"github.com/prometheus/client_golang/prometheus/testutil"
	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/metadata"
	"google.golang.org/grpc/status"
)

func newTestInterceptor(t *testing.T) *Interceptor {
	t.Helper()
	return NewInterceptor(prometheus.NewRegistry(), "test_svc", "secret", NewLogger(io.Discard, "test", "info"))
}

func call(ctx context.Context, i *Interceptor, method string) (bool, error) {
	called := false
	_, err := i.Unary(ctx, nil, &grpc.UnaryServerInfo{FullMethod: method}, func(context.Context, any) (any, error) {
		called = true
		return "ok", nil
	})
	return called, err
}

func TestInterceptorRejectsMissingOrWrongToken(t *testing.T) {
	i := newTestInterceptor(t)
	cases := map[string]context.Context{
		"missing": context.Background(),
		"wrong":   metadata.NewIncomingContext(context.Background(), metadata.Pairs("x-internal-token", "nope")),
	}
	for name, ctx := range cases {
		called, err := call(ctx, i, "/pkg.Svc/Do")
		if called || status.Code(err) != codes.Unauthenticated {
			t.Errorf("%s: called=%v code=%v", name, called, status.Code(err))
		}
	}
}

func TestInterceptorAllowsValidToken(t *testing.T) {
	i := newTestInterceptor(t)
	ctx := metadata.NewIncomingContext(context.Background(), metadata.Pairs("x-internal-token", "secret", "x-request-id", "rid-1"))
	called, err := call(ctx, i, "/pkg.Svc/Do")
	if !called || err != nil {
		t.Fatalf("called=%v err=%v", called, err)
	}
	if n := testutil.ToFloat64(i.requests.WithLabelValues("/pkg.Svc/Do", "OK")); n != 1 {
		t.Errorf("OK counter = %v, want 1", n)
	}
}

func TestInterceptorSkipsHealth(t *testing.T) {
	i := newTestInterceptor(t)
	called, err := call(context.Background(), i, "/grpc.health.v1.Health/Check")
	if !called || err != nil {
		t.Fatalf("called=%v err=%v", called, err)
	}
}

func TestInterceptorCountsUnauthenticated(t *testing.T) {
	i := newTestInterceptor(t)
	_, _ = call(context.Background(), i, "/pkg.Svc/Do")
	if n := testutil.ToFloat64(i.requests.WithLabelValues("/pkg.Svc/Do", "Unauthenticated")); n != 1 {
		t.Errorf("counter = %v, want 1", n)
	}
}
