package ledger

import (
	"fmt"
	"regexp"
	"strings"
	"unicode"

	"github.com/google/uuid"
)

const (
	// MaxAmountMinor is the largest single movement (DESIGN rule 8).
	MaxAmountMinor = 100_000_000
	maxReference   = 140
	defaultLimit   = 20
	maxLimit       = 100
)

var (
	keyPattern   = regexp.MustCompile(`^[A-Za-z0-9_-]{8,64}$`)
	ownerPattern = regexp.MustCompile(`^[A-Za-z0-9_-]{1,64}$`)
)

// ValidateCurrency accepts only USD and BDT.
func ValidateCurrency(c string) error {
	if c != "USD" && c != "BDT" {
		return invalid("currency must be USD or BDT")
	}
	return nil
}

// ValidateAmount enforces 0 < amount <= MaxAmountMinor.
func ValidateAmount(a int64) error {
	if a <= 0 || a > MaxAmountMinor {
		return invalid(fmt.Sprintf("amount_minor must be 1..%d", MaxAmountMinor))
	}
	return nil
}

// ValidateKey enforces the idempotency key format.
func ValidateKey(k string) error {
	if !keyPattern.MatchString(k) {
		return invalid("idempotency_key must be 8-64 chars of [A-Za-z0-9_-]")
	}
	return nil
}

// ValidateWalletID requires a canonical lowercase UUID.
func ValidateWalletID(id string) error {
	u, err := uuid.Parse(id)
	if err != nil || u.String() != id {
		return invalid("wallet id must be a canonical UUID")
	}
	return nil
}

// ValidateOwner checks an owner/actor id; the reserved SYSTEM owner is refused.
func ValidateOwner(id string) error {
	if !ownerPattern.MatchString(id) || id == SystemOwner {
		return invalid("owner id must be 1-64 chars of [A-Za-z0-9_-] and not reserved")
	}
	return nil
}

// ValidateReference bounds length and rejects control characters.
func ValidateReference(r string) error {
	if len([]rune(r)) > maxReference {
		return invalid("reference must be <= 140 chars")
	}
	if strings.IndexFunc(r, unicode.IsControl) >= 0 {
		return invalid("reference contains control characters")
	}
	return nil
}

// NormalizeLimit maps 0 to the default and rejects out-of-range values.
func NormalizeLimit(l int32) (int, error) {
	if l == 0 {
		return defaultLimit, nil
	}
	if l < 1 || l > maxLimit {
		return 0, invalid("limit must be 1..100")
	}
	return int(l), nil
}

func firstErr(errs ...error) error {
	for _, e := range errs {
		if e != nil {
			return e
		}
	}
	return nil
}
