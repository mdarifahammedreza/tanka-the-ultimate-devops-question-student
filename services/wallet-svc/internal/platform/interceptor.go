package platform

import (
	"context"
	"crypto/subtle"
	"log/slog"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/prometheus/client_golang/prometheus"
	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/metadata"
	"google.golang.org/grpc/status"
)

const (
	tokenHeader     = "x-internal-token"
	requestIDHeader = "x-request-id"
	healthPrefix    = "/grpc.health.v1."
)

// Interceptor authenticates internal callers, scopes logs by request id and
// records request metrics.
type Interceptor struct {
	token    []byte
	logger   *slog.Logger
	requests *prometheus.CounterVec
	duration *prometheus.HistogramVec
}

// NewInterceptor registers `<metricPrefix>_grpc_requests_total` and
// `<metricPrefix>_grpc_request_duration_seconds` on reg.
func NewInterceptor(reg prometheus.Registerer, metricPrefix, token string, logger *slog.Logger) *Interceptor {
	i := &Interceptor{
		token:  []byte(token),
		logger: logger,
		requests: prometheus.NewCounterVec(prometheus.CounterOpts{
			Name: metricPrefix + "_grpc_requests_total",
			Help: "gRPC requests by method and status code.",
		}, []string{"method", "code"}),
		duration: prometheus.NewHistogramVec(prometheus.HistogramOpts{
			Name:    metricPrefix + "_grpc_request_duration_seconds",
			Help:    "gRPC request latency.",
			Buckets: prometheus.DefBuckets,
		}, []string{"method"}),
	}
	reg.MustRegister(i.requests, i.duration)
	return i
}

// Unary is the grpc.UnaryServerInterceptor.
func (i *Interceptor) Unary(ctx context.Context, req any, info *grpc.UnaryServerInfo, h grpc.UnaryHandler) (any, error) {
	if strings.HasPrefix(info.FullMethod, healthPrefix) {
		return h(ctx, req)
	}
	start := time.Now()
	md, _ := metadata.FromIncomingContext(ctx)
	rid := requestID(md)
	log := i.logger.With("request_id", rid, "method", info.FullMethod)
	ctx = WithLogger(ctx, log)

	var resp any
	err := i.authenticate(md)
	if err == nil {
		resp, err = h(ctx, req)
	}
	code := status.Code(err)
	i.requests.WithLabelValues(info.FullMethod, code.String()).Inc()
	i.duration.WithLabelValues(info.FullMethod).Observe(time.Since(start).Seconds())
	logResult(log, code, err, time.Since(start))
	return resp, err
}

func (i *Interceptor) authenticate(md metadata.MD) error {
	vals := md.Get(tokenHeader)
	if len(vals) == 0 || subtle.ConstantTimeCompare([]byte(vals[0]), i.token) != 1 {
		return status.Error(codes.Unauthenticated, "invalid internal token")
	}
	return nil
}

func requestID(md metadata.MD) string {
	if v := md.Get(requestIDHeader); len(v) > 0 && v[0] != "" && len(v[0]) <= 128 {
		return v[0]
	}
	return uuid.NewString()
}

func logResult(log *slog.Logger, code codes.Code, err error, d time.Duration) {
	attrs := []any{"code", code.String(), "duration_ms", d.Milliseconds()}
	if err != nil {
		attrs = append(attrs, "error", status.Convert(err).Message())
	}
	if code == codes.Internal || code == codes.Unknown {
		log.Error("grpc request", attrs...)
		return
	}
	log.Info("grpc request", attrs...)
}
