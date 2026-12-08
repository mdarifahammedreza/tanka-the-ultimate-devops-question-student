package ledger

import (
	"strings"
	"testing"
)

func TestValidateCurrency(t *testing.T) {
	for _, c := range []string{"USD", "BDT"} {
		if ValidateCurrency(c) != nil {
			t.Errorf("%s should pass", c)
		}
	}
	for _, c := range []string{"", "usd", "EUR", "USDD"} {
		if ValidateCurrency(c) == nil {
			t.Errorf("%q should fail", c)
		}
	}
}

func TestValidateAmount(t *testing.T) {
	ok := []int64{1, 100, MaxAmountMinor}
	bad := []int64{0, -1, MaxAmountMinor + 1}
	for _, a := range ok {
		if ValidateAmount(a) != nil {
			t.Errorf("%d should pass", a)
		}
	}
	for _, a := range bad {
		if ValidateAmount(a) == nil {
			t.Errorf("%d should fail", a)
		}
	}
}

func TestValidateKey(t *testing.T) {
	if ValidateKey("abcdefgh") != nil || ValidateKey(strings.Repeat("a", 64)) != nil {
		t.Error("valid keys rejected")
	}
	for _, k := range []string{"short", strings.Repeat("a", 65), "has space 123", "semi;colon1", "ünicode123"} {
		if ValidateKey(k) == nil {
			t.Errorf("%q should fail", k)
		}
	}
}

func TestValidateWalletID(t *testing.T) {
	if ValidateWalletID("3f2b8c1e-9a4d-4e0b-8c55-1f0a2b3c4d5e") != nil {
		t.Error("valid uuid rejected")
	}
	for _, id := range []string{"", "x", "3F2B8C1E-9A4D-4E0B-8C55-1F0A2B3C4D5E", "{3f2b8c1e-9a4d-4e0b-8c55-1f0a2b3c4d5e}"} {
		if ValidateWalletID(id) == nil {
			t.Errorf("%q should fail", id)
		}
	}
}

func TestValidateOwnerRejectsSystem(t *testing.T) {
	if ValidateOwner("SYSTEM") == nil || ValidateOwner("") == nil || ValidateOwner("a b") == nil {
		t.Error("bad owners accepted")
	}
	if ValidateOwner("user-123_x") != nil {
		t.Error("good owner rejected")
	}
}

func TestValidateReferenceAndLimit(t *testing.T) {
	if ValidateReference(strings.Repeat("x", 141)) == nil || ValidateReference("a\nb") == nil {
		t.Error("bad reference accepted")
	}
	if ValidateReference(strings.Repeat("x", 140)) != nil {
		t.Error("140 chars should pass")
	}
	if n, err := NormalizeLimit(0); err != nil || n != 20 {
		t.Errorf("default limit: %d %v", n, err)
	}
	if _, err := NormalizeLimit(101); err == nil {
		t.Error("101 should fail")
	}
	if _, err := NormalizeLimit(-1); err == nil {
		t.Error("-1 should fail")
	}
}
