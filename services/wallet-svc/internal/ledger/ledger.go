package ledger

import (
	"context"
	"time"

	"github.com/google/uuid"
)

// Ledger owns the money-movement rules. Each movement is one DB transaction:
// O(1) row locks + 2 entries, independent of history size.
type Ledger struct {
	store   Store
	reader  EntryReader
	systems map[string]string // currency -> SYSTEM wallet id
}

// New builds a Ledger. systems maps each currency to its funding wallet id.
func New(store Store, reader EntryReader, systems map[string]string) *Ledger {
	return &Ledger{store: store, reader: reader, systems: systems}
}

// TransferCmd is a user-to-user movement.
type TransferCmd struct {
	Key, ActorID, From, To, Currency, Reference string
	AmountMinor                                 int64
}

// DepositCmd funds a user's wallet from the SYSTEM wallet.
type DepositCmd struct {
	Key, ActorID, WalletID, Reference string
	AmountMinor                       int64
}

// CreateWallet validates and creates a user wallet.
func (l *Ledger) CreateWallet(ctx context.Context, owner, currency string) (Wallet, error) {
	if err := firstErr(ValidateOwner(owner), ValidateCurrency(currency)); err != nil {
		return Wallet{}, err
	}
	w := Wallet{ID: uuid.NewString(), OwnerID: owner, Currency: currency, CreatedAt: time.Now().UTC()}
	return w, l.store.CreateWallet(ctx, w)
}

// GetWallet returns a wallet; an empty actor is a trusted internal lookup.
func (l *Ledger) GetWallet(ctx context.Context, id, actor string) (Wallet, error) {
	if err := ValidateWalletID(id); err != nil {
		return Wallet{}, err
	}
	if actor != "" {
		if err := ValidateOwner(actor); err != nil {
			return Wallet{}, err
		}
	}
	w, err := l.store.Wallet(ctx, id)
	if err != nil {
		return Wallet{}, err
	}
	if actor != "" && w.OwnerID != actor {
		return Wallet{}, ErrForbidden
	}
	return w, nil
}

// ListWallets lists wallets of one owner.
func (l *Ledger) ListWallets(ctx context.Context, owner string) ([]Wallet, error) {
	if err := ValidateOwner(owner); err != nil {
		return nil, err
	}
	return l.store.WalletsByOwner(ctx, owner)
}

// ListEntries returns newest-first entries; ownership is checked on the primary,
// the rows come from the (possibly replica) reader.
func (l *Ledger) ListEntries(ctx context.Context, walletID, actor string, limit int32) ([]Entry, error) {
	n, err := NormalizeLimit(limit)
	if err != nil {
		return nil, err
	}
	if actor == "" {
		return nil, invalid("acting_user_id is required")
	}
	if _, err := l.GetWallet(ctx, walletID, actor); err != nil {
		return nil, err
	}
	return l.reader.Entries(ctx, walletID, n)
}

// Deposit moves money from the currency's SYSTEM wallet into the actor's wallet.
func (l *Ledger) Deposit(ctx context.Context, c DepositCmd) (string, Wallet, error) {
	if err := firstErr(ValidateKey(c.Key), ValidateOwner(c.ActorID), ValidateWalletID(c.WalletID),
		ValidateAmount(c.AmountMinor), ValidateReference(c.Reference)); err != nil {
		return "", Wallet{}, err
	}
	target, err := l.store.Wallet(ctx, c.WalletID)
	if err != nil {
		return "", Wallet{}, err
	}
	sys, ok := l.systems[target.Currency]
	if !ok {
		return "", Wallet{}, ErrCurrencyMismatch
	}
	txn, err := l.move(ctx, movement{kind: "DEPOSIT", key: c.Key, actor: c.ActorID, from: sys, to: c.WalletID,
		owned: c.WalletID, currency: target.Currency, amount: c.AmountMinor, ref: c.Reference})
	if err != nil {
		return "", Wallet{}, err
	}
	w, err := l.store.Wallet(ctx, c.WalletID)
	return txn.ID, w, err
}

// Transfer moves money between two wallets; the actor must own the source.
func (l *Ledger) Transfer(ctx context.Context, c TransferCmd) (Txn, error) {
	if err := firstErr(ValidateKey(c.Key), ValidateOwner(c.ActorID), ValidateWalletID(c.From),
		ValidateWalletID(c.To), ValidateAmount(c.AmountMinor), ValidateCurrency(c.Currency),
		ValidateReference(c.Reference)); err != nil {
		return Txn{}, err
	}
	if c.From == c.To {
		return Txn{}, invalid("from_wallet_id and to_wallet_id must differ")
	}
	return l.move(ctx, movement{kind: "TRANSFER", key: c.Key, actor: c.ActorID, from: c.From, to: c.To,
		owned: c.From, currency: c.Currency, amount: c.AmountMinor, ref: c.Reference})
}

type movement struct {
	kind, key, actor, from, to, owned, currency, ref string
	amount                                           int64
}

func (l *Ledger) move(ctx context.Context, m movement) (Txn, error) {
	var out Txn
	err := l.store.InTx(ctx, func(tx Tx) error {
		ws, err := tx.LockWallets(ctx, m.from, m.to)
		if err != nil {
			return err
		}
		from, to, err := checkWallets(ws, m)
		if err != nil {
			return err
		}
		prev, found, err := tx.TxnByKey(ctx, m.key)
		if err != nil {
			return err
		}
		if found {
			out = prev
			return matchReplay(prev, m)
		}
		if from.OwnerID != SystemOwner && from.BalanceMinor < m.amount {
			return ErrInsufficientFunds
		}
		out, err = apply(ctx, tx, m, to)
		return err
	})
	return out, err
}

func checkWallets(ws map[string]Wallet, m movement) (from, to Wallet, err error) {
	from, okF := ws[m.from]
	to, okT := ws[m.to]
	switch {
	case !okF || !okT:
		return from, to, ErrNotFound
	case ws[m.owned].OwnerID != m.actor:
		return from, to, ErrForbidden
	case to.OwnerID == SystemOwner:
		return from, to, invalid("cannot transfer into a system wallet")
	case from.Currency != m.currency || to.Currency != m.currency:
		return from, to, ErrCurrencyMismatch
	}
	return from, to, nil
}

// matchReplay accepts a repeat only from the same caller with the same payload.
func matchReplay(prev Txn, m movement) error {
	if prev.ActorID == m.actor && prev.FromWalletID == m.from && prev.ToWalletID == m.to &&
		prev.AmountMinor == m.amount && prev.Kind == m.kind {
		return nil
	}
	return ErrIdempotencyConflict
}

func apply(ctx context.Context, tx Tx, m movement, to Wallet) (Txn, error) {
	now := time.Now().UTC()
	t := Txn{ID: uuid.NewString(), IdempotencyKey: m.key, Kind: m.kind, ActorID: m.actor,
		FromWalletID: m.from, ToWalletID: to.ID, AmountMinor: m.amount, CreatedAt: now}
	fromBal, err := tx.AddBalance(ctx, m.from, -m.amount)
	if err != nil {
		return Txn{}, err
	}
	if _, err := tx.AddBalance(ctx, m.to, m.amount); err != nil {
		return Txn{}, err
	}
	t.FromBalanceAfter = fromBal
	if err := tx.InsertTxn(ctx, t); err != nil {
		return Txn{}, err
	}
	legs := []Entry{
		{TxnID: t.ID, WalletID: m.from, AmountMinor: -m.amount, Reference: m.ref, CreatedAt: now},
		{TxnID: t.ID, WalletID: m.to, AmountMinor: m.amount, Reference: m.ref, CreatedAt: now},
	}
	for _, e := range legs {
		if err := tx.InsertEntry(ctx, e); err != nil {
			return Txn{}, err
		}
	}
	return t, nil
}
