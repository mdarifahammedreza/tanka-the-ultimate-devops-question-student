package user

import (
	"strings"
	"testing"
)

func TestNormalizeEmail(t *testing.T) {
	good, err := NormalizeEmail("Bob@Example.COM")
	if err != nil || good != "bob@example.com" {
		t.Fatalf("got %q, %v", good, err)
	}
	bad := []string{"", "nope", "a@b", "Bob <bob@example.com>", "a b@example.com",
		"<script>@example.com", strings.Repeat("a", 250) + "@example.com", "a@example.com\n", " bob@example.com"}
	for _, e := range bad {
		if _, err := NormalizeEmail(e); err == nil {
			t.Errorf("expected rejection of %q", e)
		}
	}
}

func TestValidatePassword(t *testing.T) {
	if ValidatePassword("123456789") == nil {
		t.Error("9 chars should fail")
	}
	if ValidatePassword("1234567890") != nil {
		t.Error("10 chars should pass")
	}
	if ValidatePassword(strings.Repeat("a", 128)) != nil {
		t.Error("128 chars should pass")
	}
	if ValidatePassword(strings.Repeat("a", 129)) == nil {
		t.Error("129 chars should fail")
	}
}

func TestNormalizeName(t *testing.T) {
	if n, err := NormalizeName("  Ada Lovelace "); err != nil || n != "Ada Lovelace" {
		t.Fatalf("got %q, %v", n, err)
	}
	for _, bad := range []string{"", "   ", strings.Repeat("x", 101), "<b>x</b>", "a\x00b"} {
		if _, err := NormalizeName(bad); err == nil {
			t.Errorf("expected rejection of %q", bad)
		}
	}
}

func TestValidateID(t *testing.T) {
	if ValidateID("not-a-uuid") == nil {
		t.Error("expected error")
	}
	if ValidateID("3f2b8c1e-9a4d-4e0b-8c55-1f0a2b3c4d5e") != nil {
		t.Error("expected valid")
	}
}
