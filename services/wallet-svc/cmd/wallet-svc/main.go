// Command wallet-svc serves the WalletService gRPC API.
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

	walletv1 "finlab/wallet-svc/gen/fintech/wallet/v1"
	"finlab/wallet-svc/internal/grpcapi"
	"finlab/wallet-svc/internal/ledger"
	"finlab/wallet-svc/internal/pgstore"
	"finlab/wallet-svc/internal/platform"
)

const serviceName = "wallet-svc"

type config struct {
	dbURL, replicaURL, token, grpcPort, httpPort, logLevel string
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
		replicaURL: platform.Getenv("DATABASE_REPLICA_URL", ""),
		grpcPort:   platform.Getenv("GRPC_PORT", "50051"),
		httpPort:   platform.Getenv("HTTP_PORT", "8080"),
		logLevel:   platform.Getenv("LOG_LEVEL", "info")}, nil
}

func main() {
	if err := run(); err != nil {
		fmt.Fprintln(os.Stderr, "fatal:", err)
		os.Exit(1)
	}
}

// pools holds the write pool and the read pool (same pool when no replica is set).
type pools struct{ primary, replica *pgxpool.Pool }

func openPools(ctx context.Context, cfg config) (pools, error) {
	primary, err := pgxpool.New(ctx, cfg.dbURL)
	if err != nil {
		return pools{}, fmt.Errorf("connect primary: %w", err)
	}
	if cfg.replicaURL == "" {
		return pools{primary: primary, replica: primary}, nil
	}
	replica, err := pgxpool.New(ctx, cfg.replicaURL)
	if err != nil {
		primary.Close()
		return pools{}, fmt.Errorf("connect replica: %w", err)
	}
	return pools{primary: primary, replica: replica}, nil
}

func (p pools) close() {
	if p.replica != p.primary {
		p.replica.Close()
	}
	p.primary.Close()
}

// Ping implements platform.Pinger for /readyz.
func (p pools) Ping(ctx context.Context) error {
	if err := p.primary.Ping(ctx); err != nil {
		return err
	}
	if p.replica != p.primary {
		return p.replica.Ping(ctx)
	}
	return nil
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

	p, err := openPools(ctx, cfg)
	if err != nil {
		return err
	}
	defer p.close()
	if err := pgstore.Migrate(ctx, p.primary); err != nil {
		return fmt.Errorf("migrate: %w", err)
	}
	store := pgstore.New(p.primary)
	systems, err := store.EnsureSystemWallets(ctx, []string{"USD", "BDT"})
	if err != nil {
		return err
	}

	reg := prometheus.NewRegistry()
	ic := platform.NewInterceptor(reg, "wallet_svc", cfg.token, log)
	srv := grpc.NewServer(grpc.UnaryInterceptor(ic.Unary))
	l := ledger.New(store, pgstore.NewEntries(p.replica), systems)
	walletv1.RegisterWalletServiceServer(srv, grpcapi.New(l))
	healthpb.RegisterHealthServer(srv, health.NewServer())

	ops := platform.NewOpsServer(":"+cfg.httpPort, p, reg)
	return serve(ctx, log, srv, ops, cfg.grpcPort)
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
