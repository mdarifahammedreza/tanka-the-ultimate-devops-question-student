// Package pgstore is the Postgres implementation of the ledger persistence interfaces.
package pgstore

import (
	"context"
	"errors"
	"fmt"
	"strconv"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"

	"finlab/wallet-svc/internal/ledger"
)

const (
	uniqueViolation = "23505"
	walletCols      = `id::text, owner_id, currency, balance_minor, created_at`
)

// Store implements ledger.Store on the primary pool.
type Store struct{ pool *pgxpool.Pool }

// New wraps the primary pool.
func New(pool *pgxpool.Pool) *Store { return &Store{pool: pool} }

// InTx runs fn in one transaction, rolling back on error.
func (s *Store) InTx(ctx context.Context, fn func(ledger.Tx) error) error {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return fmt.Errorf("begin: %w", err)
	}
	defer func() { _ = tx.Rollback(ctx) }()
	if err := fn(&pgTx{tx: tx}); err != nil {
		return err
	}
	return tx.Commit(ctx)
}

// CreateWallet inserts a wallet.
func (s *Store) CreateWallet(ctx context.Context, w ledger.Wallet) error {
	_, err := s.pool.Exec(ctx,
		`INSERT INTO wallets (id, owner_id, currency, balance_minor, created_at) VALUES ($1,$2,$3,0,$4)`,
		w.ID, w.OwnerID, w.Currency, w.CreatedAt)
	if err != nil {
		return fmt.Errorf("insert wallet: %w", err)
	}
	return nil
}

// Wallet loads one wallet.
func (s *Store) Wallet(ctx context.Context, id string) (ledger.Wallet, error) {
	w, err := scanWallet(s.pool.QueryRow(ctx, `SELECT `+walletCols+` FROM wallets WHERE id = $1`, id))
	if errors.Is(err, pgx.ErrNoRows) {
		return ledger.Wallet{}, ledger.ErrNotFound
	}
	return w, err
}

// WalletsByOwner lists an owner's wallets, oldest first.
func (s *Store) WalletsByOwner(ctx context.Context, owner string) ([]ledger.Wallet, error) {
	rows, err := s.pool.Query(ctx,
		`SELECT `+walletCols+` FROM wallets WHERE owner_id = $1 ORDER BY created_at, id`, owner)
	if err != nil {
		return nil, fmt.Errorf("list wallets: %w", err)
	}
	defer rows.Close()
	var out []ledger.Wallet
	for rows.Next() {
		w, err := scanWallet(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, w)
	}
	return out, rows.Err()
}

// EnsureSystemWallets creates (idempotently) one SYSTEM wallet per currency
// and returns currency -> wallet id.
func (s *Store) EnsureSystemWallets(ctx context.Context, currencies []string) (map[string]string, error) {
	out := make(map[string]string, len(currencies))
	for _, c := range currencies {
		_, err := s.pool.Exec(ctx,
			`INSERT INTO wallets (id, owner_id, currency) VALUES ($1, $2, $3)
			 ON CONFLICT (currency) WHERE owner_id = 'SYSTEM' DO NOTHING`,
			uuid.NewString(), ledger.SystemOwner, c)
		if err != nil {
			return nil, fmt.Errorf("ensure system wallet %s: %w", c, err)
		}
		var id string
		if err := s.pool.QueryRow(ctx,
			`SELECT id::text FROM wallets WHERE owner_id = 'SYSTEM' AND currency = $1`, c).Scan(&id); err != nil {
			return nil, fmt.Errorf("load system wallet %s: %w", c, err)
		}
		out[c] = id
	}
	return out, nil
}

// Entries implements ledger.EntryReader on any pool (primary or replica).
type Entries struct{ pool *pgxpool.Pool }

// NewEntries wraps the pool used for reads.
func NewEntries(pool *pgxpool.Pool) *Entries { return &Entries{pool: pool} }

// Entries returns the newest entries of a wallet via the (wallet_id, id DESC) index.
func (e *Entries) Entries(ctx context.Context, walletID string, limit int) ([]ledger.Entry, error) {
	rows, err := e.pool.Query(ctx,
		`SELECT id, txn_id::text, wallet_id::text, amount_minor, reference, created_at
		   FROM ledger_entries WHERE wallet_id = $1 ORDER BY id DESC LIMIT $2`, walletID, limit)
	if err != nil {
		return nil, fmt.Errorf("list entries: %w", err)
	}
	defer rows.Close()
	var out []ledger.Entry
	for rows.Next() {
		var en ledger.Entry
		var id int64
		if err := rows.Scan(&id, &en.TxnID, &en.WalletID, &en.AmountMinor, &en.Reference, &en.CreatedAt); err != nil {
			return nil, err
		}
		en.ID = strconv.FormatInt(id, 10)
		out = append(out, en)
	}
	return out, rows.Err()
}

func scanWallet(r pgx.Row) (ledger.Wallet, error) {
	var w ledger.Wallet
	err := r.Scan(&w.ID, &w.OwnerID, &w.Currency, &w.BalanceMinor, &w.CreatedAt)
	return w, err
}

func isUnique(err error) bool {
	var pgErr *pgconn.PgError
	return errors.As(err, &pgErr) && pgErr.Code == uniqueViolation
}
