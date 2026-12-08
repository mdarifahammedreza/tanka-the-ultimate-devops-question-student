package pgstore

import (
	"context"
	"errors"
	"fmt"

	"github.com/jackc/pgx/v5"

	"finlab/wallet-svc/internal/ledger"
)

type pgTx struct{ tx pgx.Tx }

// LockWallets takes row locks in ascending id order so concurrent transfers
// between the same wallets cannot deadlock.
func (t *pgTx) LockWallets(ctx context.Context, ids ...string) (map[string]ledger.Wallet, error) {
	rows, err := t.tx.Query(ctx,
		`SELECT `+walletCols+` FROM wallets WHERE id = ANY($1::uuid[]) ORDER BY id FOR UPDATE`, ids)
	if err != nil {
		return nil, fmt.Errorf("lock wallets: %w", err)
	}
	defer rows.Close()
	out := make(map[string]ledger.Wallet, len(ids))
	for rows.Next() {
		w, err := scanWallet(rows)
		if err != nil {
			return nil, err
		}
		out[w.ID] = w
	}
	return out, rows.Err()
}

func (t *pgTx) TxnByKey(ctx context.Context, key string) (ledger.Txn, bool, error) {
	var x ledger.Txn
	err := t.tx.QueryRow(ctx,
		`SELECT id::text, idempotency_key, kind, actor_id, from_wallet_id::text, to_wallet_id::text,
		        amount_minor, from_balance_after, created_at
		   FROM ledger_txns WHERE idempotency_key = $1`, key).
		Scan(&x.ID, &x.IdempotencyKey, &x.Kind, &x.ActorID, &x.FromWalletID, &x.ToWalletID,
			&x.AmountMinor, &x.FromBalanceAfter, &x.CreatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return ledger.Txn{}, false, nil
	}
	return x, err == nil, err
}

func (t *pgTx) InsertTxn(ctx context.Context, x ledger.Txn) error {
	_, err := t.tx.Exec(ctx,
		`INSERT INTO ledger_txns (id, idempotency_key, kind, actor_id, from_wallet_id, to_wallet_id,
		                          amount_minor, from_balance_after, created_at)
		 VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9)`,
		x.ID, x.IdempotencyKey, x.Kind, x.ActorID, x.FromWalletID, x.ToWalletID,
		x.AmountMinor, x.FromBalanceAfter, x.CreatedAt)
	if isUnique(err) {
		return ledger.ErrIdempotencyConflict
	}
	return err
}

func (t *pgTx) InsertEntry(ctx context.Context, e ledger.Entry) error {
	_, err := t.tx.Exec(ctx,
		`INSERT INTO ledger_entries (txn_id, wallet_id, amount_minor, reference, created_at)
		 VALUES ($1,$2,$3,$4,$5)`, e.TxnID, e.WalletID, e.AmountMinor, e.Reference, e.CreatedAt)
	return err
}

func (t *pgTx) AddBalance(ctx context.Context, walletID string, delta int64) (int64, error) {
	var bal int64
	err := t.tx.QueryRow(ctx,
		`UPDATE wallets SET balance_minor = balance_minor + $2 WHERE id = $1 RETURNING balance_minor`,
		walletID, delta).Scan(&bal)
	return bal, err
}
