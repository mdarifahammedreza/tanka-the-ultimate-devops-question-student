// Command user-svc serves the UserService gRPC API.
package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"
	"github.com/prometheus/client_golang/prometheus"
	"google.golang.org/grpc"
	"google.golang.org/grpc/health"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"

	userv1 "finlab/user-svc/gen/fintech/user/v1"
	"finlab/user-svc/internal/platform"
	"finlab/user-svc/internal/user"
)

const (
	serviceName = "user-svc"
	bcryptCost  = 12
)

type config struct {
	dbURL, token, grpcPort, httpPort, logLevel string
}

func loadConfig() (config, error) {
	db, err := platform.Require("DATABASE_URL")
	if err != nil {
		return config{}, err
	}
	tok, err := platform.Require("INTERNAL_TOKEN")
	if err != nil {
		return config{}, err
	}
	return config{dbURL: db, token: tok,
		grpcPort: platform.Getenv("GRPC_PORT", "50051"),
		httpPort: platform.Getenv("HTTP_PORT", "8080"),
		logLevel: platform.Getenv("LOG_LEVEL", "info")}, nil
}

func main() {
	if err := run(); err != nil {
		fmt.Fprintln(os.Stderr, "fatal:", err)
		os.Exit(1)
	}
}

func run() error {
	cfg, err := loadConfig()
	if err != nil {
		return err
	}
	log := platform.NewLogger(os.Stdout, serviceName, cfg.logLevel)
	slog.SetDefault(log)

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGTERM, syscall.SIGINT)
	defer stop()

	pool, err := pgxpool.New(ctx, cfg.dbURL)
	if err != nil {
		return fmt.Errorf("connect db: %w", err)
	}
	defer pool.Close()
	if err := user.Migrate(ctx, pool); err != nil {
		return fmt.Errorf("migrate: %w", err)
	}

	reg := prometheus.NewRegistry()
	grpcSrv, err := newGRPCServer(pool, reg, cfg, log)
	if err != nil {
		return err
	}
	ops := platform.NewOpsServer(":"+cfg.httpPort, pool, reg)
	return serve(ctx, log, grpcSrv, ops, cfg.grpcPort)
}

func newGRPCServer(pool *pgxpool.Pool, reg prometheus.Registerer, cfg config, log *slog.Logger) (*grpc.Server, error) {
	svc, err := user.NewService(user.NewPGStore(pool), bcryptCost)
	if err != nil {
		return nil, err
	}
	ic := platform.NewInterceptor(reg, "user_svc", cfg.token, log)
	srv := grpc.NewServer(grpc.UnaryInterceptor(ic.Unary))
	userv1.RegisterUserServiceServer(srv, user.NewHandler(svc))
	healthpb.RegisterHealthServer(srv, health.NewServer())
	return srv, nil
}

func serve(ctx context.Context, log *slog.Logger, g *grpc.Server, ops *http.Server, grpcPort string) error {
	lis, err := net.Listen("tcp", ":"+grpcPort)
	if err != nil {
		return err
	}
	errc := make(chan error, 2)
	go func() { errc <- g.Serve(lis) }()
	go func() { errc <- ops.ListenAndServe() }()
	log.Info("started", "grpc_port", grpcPort, "http_addr", ops.Addr)

	select {
	case err := <-errc:
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			return err
		}
	case <-ctx.Done():
		log.Info("shutting down")
	}
	return shutdown(g, ops)
}

func shutdown(g *grpc.Server, ops *http.Server) error {
	done := make(chan struct{})
	go func() { g.GracefulStop(); close(done) }()
	sctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	select {
	case <-done:
	case <-sctx.Done():
		g.Stop()
	}
	return ops.Shutdown(sctx)
}
