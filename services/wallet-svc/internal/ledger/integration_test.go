package ledger_test

import (
	"context"
	"errors"
	"fmt"
	"os"
	"sync"
	"testing"

	"github.com/jackc/pgx/v5/pgxpool"

	"finlab/wallet-svc/internal/ledger"
	"finlab/wallet-svc/internal/pgstore"
)

// Runs only when WALLET_TEST_DATABASE_URL points at a disposable Postgres.
func newLedger(t *testing.T) *ledger.Ledger {
	t.Helper()
	url := os.Getenv("WALLET_TEST_DATABASE_URL")
	if url == "" {
		t.Skip("WALLET_TEST_DATABASE_URL not set")
	}
	ctx := context.Background()
	pool, err := pgxpool.New(ctx, url)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(pool.Close)
	if err := pgstore.Migrate(ctx, pool); err != nil {
		t.Fatal(err)
	}
	st := pgstore.New(pool)
	systems, err := st.EnsureSystemWallets(ctx, []string{"USD", "BDT"})
	if err != nil {
		t.Fatal(err)
	}
	return ledger.New(st, pgstore.NewEntries(pool), systems)
}

func mustWallet(t *testing.T, l *ledger.Ledger, owner, cur string) ledger.Wallet {
	t.Helper()
	w, err := l.CreateWallet(context.Background(), owner, cur)
	if err != nil {
		t.Fatal(err)
	}
	return w
}

func TestDepositTransferIdempotencyAndGuards(t *testing.T) {
	l, ctx := newLedger(t), context.Background()
	a, b := mustWallet(t, l, "alice", "USD"), mustWallet(t, l, "bob", "USD")
	bdt := mustWallet(t, l, "bob", "BDT")

	if _, w, err := l.Deposit(ctx, ledger.DepositCmd{Key: "dep-" + a.ID, ActorID: "alice", WalletID: a.ID, AmountMinor: 1000}); err != nil || w.BalanceMinor != 1000 {
		t.Fatalf("deposit: %v %+v", err, w)
	}
	cmd := ledger.TransferCmd{Key: "xfer-" + a.ID, ActorID: "alice", From: a.ID, To: b.ID, Currency: "USD", AmountMinor: 400}
	t1, err := l.Transfer(ctx, cmd)
	if err != nil || t1.FromBalanceAfter != 600 {
		t.Fatalf("transfer: %v %+v", err, t1)
	}
	t2, err := l.Transfer(ctx, cmd) // replay
	if err != nil || t2.ID != t1.ID {
		t.Fatalf("replay: %v %+v", err, t2)
	}
	if w, _ := l.GetWallet(ctx, a.ID, ""); w.BalanceMinor != 600 {
		t.Errorf("balance after replay = %d, want 600", w.BalanceMinor)
	}
	cmd.AmountMinor = 1 // same key, different payload
	if _, err := l.Transfer(ctx, cmd); !errors.Is(err, ledger.ErrIdempotencyConflict) {
		t.Errorf("want conflict, got %v", err)
	}
	assertTransferErr(t, l, ledger.TransferCmd{Key: "big-" + a.ID, ActorID: "alice", From: a.ID, To: b.ID, Currency: "USD", AmountMinor: 601}, ledger.ErrInsufficientFunds)
	assertTransferErr(t, l, ledger.TransferCmd{Key: "own-" + a.ID, ActorID: "bob", From: a.ID, To: b.ID, Currency: "USD", AmountMinor: 1}, ledger.ErrForbidden)
	assertTransferErr(t, l, ledger.TransferCmd{Key: "cur-" + a.ID, ActorID: "alice", From: a.ID, To: bdt.ID, Currency: "USD", AmountMinor: 1}, ledger.ErrCurrencyMismatch)
	es, err := l.ListEntries(ctx, a.ID, "alice", 10)
	if err != nil || len(es) != 2 || es[0].AmountMinor != -400 {
		t.Errorf("entries: %v %+v", err, es)
	}
	if _, err := l.ListEntries(ctx, a.ID, "bob", 10); !errors.Is(err, ledger.ErrForbidden) {
		t.Errorf("entries ownership: %v", err)
	}
}

func assertTransferErr(t *testing.T, l *ledger.Ledger, c ledger.TransferCmd, want error) {
	t.Helper()
	if _, err := l.Transfer(context.Background(), c); !errors.Is(err, want) {
		t.Errorf("want %v, got %v", want, err)
	}
}

func TestOpposingTransfersDoNotDeadlock(t *testing.T) {
	l, ctx := newLedger(t), context.Background()
	a, b := mustWallet(t, l, "carol", "USD"), mustWallet(t, l, "dave", "USD")
	for _, w := range []ledger.Wallet{a, b} {
		if _, _, err := l.Deposit(ctx, ledger.DepositCmd{Key: "seed-" + w.ID, ActorID: w.OwnerID, WalletID: w.ID, AmountMinor: 10000}); err != nil {
			t.Fatal(err)
		}
	}
	var wg sync.WaitGroup
	for i := 0; i < 40; i++ {
		from, to := a, b
		if i%2 == 1 {
			from, to = b, a
		}
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			_, err := l.Transfer(ctx, ledger.TransferCmd{Key: fmt.Sprintf("conc-%s-%03d", from.ID[:8], i),
				ActorID: from.OwnerID, From: from.ID, To: to.ID, Currency: "USD", AmountMinor: 5})
			if err != nil {
				t.Errorf("transfer %d: %v", i, err)
			}
		}(i)
	}
	wg.Wait()
	wa, _ := l.GetWallet(ctx, a.ID, "")
	wb, _ := l.GetWallet(ctx, b.ID, "")
	if wa.BalanceMinor+wb.BalanceMinor != 20000 {
		t.Errorf("money not conserved: %d + %d", wa.BalanceMinor, wb.BalanceMinor)
	}
}
