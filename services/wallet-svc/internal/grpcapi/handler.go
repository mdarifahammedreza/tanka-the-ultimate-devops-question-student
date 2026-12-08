// Package grpcapi adapts the Ledger to the WalletService gRPC contract.
package grpcapi

import (
	"context"
	"errors"
	"time"

	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"

	walletv1 "finlab/wallet-svc/gen/fintech/wallet/v1"
	"finlab/wallet-svc/internal/ledger"
	"finlab/wallet-svc/internal/platform"
)

// Handler implements walletv1.WalletServiceServer.
type Handler struct {
	walletv1.UnimplementedWalletServiceServer
	ledger *ledger.Ledger
}

// New wraps a Ledger.
func New(l *ledger.Ledger) *Handler { return &Handler{ledger: l} }

// CreateWallet implements WalletService.
func (h *Handler) CreateWallet(ctx context.Context, r *walletv1.CreateWalletRequest) (*walletv1.CreateWalletResponse, error) {
	w, err := h.ledger.CreateWallet(ctx, r.GetOwnerId(), r.GetCurrency())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &walletv1.CreateWalletResponse{Wallet: walletToProto(w)}, nil
}

// GetWallet implements WalletService.
func (h *Handler) GetWallet(ctx context.Context, r *walletv1.GetWalletRequest) (*walletv1.GetWalletResponse, error) {
	w, err := h.ledger.GetWallet(ctx, r.GetWalletId(), r.GetActingUserId())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &walletv1.GetWalletResponse{Wallet: walletToProto(w)}, nil
}

// ListWallets implements WalletService.
func (h *Handler) ListWallets(ctx context.Context, r *walletv1.ListWalletsRequest) (*walletv1.ListWalletsResponse, error) {
	ws, err := h.ledger.ListWallets(ctx, r.GetOwnerId())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	out := make([]*walletv1.Wallet, 0, len(ws))
	for _, w := range ws {
		out = append(out, walletToProto(w))
	}
	return &walletv1.ListWalletsResponse{Wallets: out}, nil
}

// Deposit implements WalletService.
func (h *Handler) Deposit(ctx context.Context, r *walletv1.DepositRequest) (*walletv1.DepositResponse, error) {
	txnID, w, err := h.ledger.Deposit(ctx, ledger.DepositCmd{Key: r.GetIdempotencyKey(),
		ActorID: r.GetActingUserId(), WalletID: r.GetWalletId(), AmountMinor: r.GetAmountMinor(),
		Reference: r.GetReference()})
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &walletv1.DepositResponse{TxnId: txnID, Wallet: walletToProto(w)}, nil
}

// PostTransfer implements WalletService.
func (h *Handler) PostTransfer(ctx context.Context, r *walletv1.PostTransferRequest) (*walletv1.PostTransferResponse, error) {
	t, err := h.ledger.Transfer(ctx, ledger.TransferCmd{Key: r.GetIdempotencyKey(),
		ActorID: r.GetActingUserId(), From: r.GetFromWalletId(), To: r.GetToWalletId(),
		Currency: r.GetCurrency(), AmountMinor: r.GetAmountMinor(), Reference: r.GetReference()})
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &walletv1.PostTransferResponse{TxnId: t.ID, FromBalanceMinor: t.FromBalanceAfter}, nil
}

// ListEntries implements WalletService.
func (h *Handler) ListEntries(ctx context.Context, r *walletv1.ListEntriesRequest) (*walletv1.ListEntriesResponse, error) {
	es, err := h.ledger.ListEntries(ctx, r.GetWalletId(), r.GetActingUserId(), r.GetLimit())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	out := make([]*walletv1.LedgerEntry, 0, len(es))
	for _, e := range es {
		out = append(out, &walletv1.LedgerEntry{Id: e.ID, TxnId: e.TxnID, WalletId: e.WalletID,
			AmountMinor: e.AmountMinor, Reference: e.Reference, CreatedAt: rfc3339(e.CreatedAt)})
	}
	return &walletv1.ListEntriesResponse{Entries: out}, nil
}

func walletToProto(w ledger.Wallet) *walletv1.Wallet {
	return &walletv1.Wallet{Id: w.ID, OwnerId: w.OwnerID, Currency: w.Currency,
		BalanceMinor: w.BalanceMinor, CreatedAt: rfc3339(w.CreatedAt)}
}

func rfc3339(t time.Time) string { return t.UTC().Format(time.RFC3339) }

func toStatus(ctx context.Context, err error) error {
	var invalid *ledger.InvalidInputError
	switch {
	case errors.As(err, &invalid):
		platform.LoggerFrom(ctx).Warn("invalid input rejected", "reason", invalid.Msg)
		return status.Error(codes.InvalidArgument, invalid.Msg)
	case errors.Is(err, ledger.ErrNotFound):
		return status.Error(codes.NotFound, "wallet not found")
	case errors.Is(err, ledger.ErrForbidden):
		return status.Error(codes.PermissionDenied, "forbidden")
	case errors.Is(err, ledger.ErrInsufficientFunds):
		return status.Error(codes.FailedPrecondition, "insufficient_funds")
	case errors.Is(err, ledger.ErrCurrencyMismatch):
		return status.Error(codes.FailedPrecondition, "currency_mismatch")
	case errors.Is(err, ledger.ErrIdempotencyConflict):
		return status.Error(codes.AlreadyExists, "idempotency_key_conflict")
	default:
		platform.LoggerFrom(ctx).Error("internal error", "error", err.Error())
		return status.Error(codes.Internal, "internal error")
	}
}
