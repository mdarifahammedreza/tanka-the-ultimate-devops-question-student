// Package ledger implements the double-entry wallet ledger.
package ledger

import (
	"context"
	"errors"
	"time"
)

// SystemOwner owns the per-currency funding wallets; they may go negative.
const SystemOwner = "SYSTEM"

// Wallet is a balance holder.
type Wallet struct {
	ID           string
	OwnerID      string
	Currency     string
	BalanceMinor int64
	CreatedAt    time.Time
}

// Entry is one leg of a transaction; negative = debit, positive = credit.
type Entry struct {
	ID          string
	TxnID       string
	WalletID    string
	AmountMinor int64
	Reference   string
	CreatedAt   time.Time
}

// Txn is the header of a balanced pair of entries.
type Txn struct {
	ID               string
	IdempotencyKey   string
	Kind             string
	ActorID          string
	FromWalletID     string
	ToWalletID       string
	AmountMinor      int64
	FromBalanceAfter int64
	CreatedAt        time.Time
}

// Domain errors; the gRPC layer maps them to status codes.
var (
	ErrNotFound            = errors.New("not_found")
	ErrForbidden           = errors.New("forbidden")
	ErrInsufficientFunds   = errors.New("insufficient_funds")
	ErrCurrencyMismatch    = errors.New("currency_mismatch")
	ErrIdempotencyConflict = errors.New("idempotency_key_conflict")
)

// InvalidInputError marks a validation failure.
type InvalidInputError struct{ Msg string }

func (e *InvalidInputError) Error() string { return e.Msg }

func invalid(msg string) error { return &InvalidInputError{Msg: msg} }

// Store is the persistence boundary used by Ledger.
type Store interface {
	InTx(ctx context.Context, fn func(Tx) error) error
	CreateWallet(ctx context.Context, w Wallet) error
	Wallet(ctx context.Context, id string) (Wallet, error)
	WalletsByOwner(ctx context.Context, owner string) ([]Wallet, error)
}

// Tx is the set of operations allowed inside one database transaction.
type Tx interface {
	// LockWallets row-locks the wallets in ascending id order (deadlock safety).
	LockWallets(ctx context.Context, ids ...string) (map[string]Wallet, error)
	TxnByKey(ctx context.Context, key string) (Txn, bool, error)
	InsertTxn(ctx context.Context, t Txn) error
	InsertEntry(ctx context.Context, e Entry) error
	AddBalance(ctx context.Context, walletID string, delta int64) (int64, error)
}

// EntryReader serves ledger reads, typically from a replica.
type EntryReader interface {
	Entries(ctx context.Context, walletID string, limit int) ([]Entry, error)
}
