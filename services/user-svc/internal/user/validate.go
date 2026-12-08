package user

import (
	"fmt"
	"net/mail"
	"strings"
	"unicode"
	"unicode/utf8"

	"github.com/google/uuid"
)

const (
	maxEmailLen    = 254
	minPasswordLen = 10
	maxPasswordLen = 128
	maxNameLen     = 100
)

// NormalizeEmail validates and returns the lowercased email.
func NormalizeEmail(raw string) (string, error) {
	email := raw
	if email == "" || len(email) > maxEmailLen {
		return "", fmt.Errorf("email must be 1..%d chars", maxEmailLen)
	}
	addr, err := mail.ParseAddress(email)
	if err != nil || addr.Address != email || addr.Name != "" {
		return "", fmt.Errorf("email is not a valid address")
	}
	if strings.ContainsAny(email, "<>\"'`;\\ ") || hasControl(email) {
		return "", fmt.Errorf("email contains forbidden characters")
	}
	if !strings.Contains(email[strings.LastIndex(email, "@"):], ".") {
		return "", fmt.Errorf("email domain is not valid")
	}
	return strings.ToLower(email), nil
}

// ValidatePassword checks length (in characters) only; content is never altered.
func ValidatePassword(p string) error {
	n := utf8.RuneCountInString(p)
	if !utf8.ValidString(p) || n < minPasswordLen || n > maxPasswordLen {
		return fmt.Errorf("password must be %d..%d characters", minPasswordLen, maxPasswordLen)
	}
	return nil
}

// NormalizeName validates the display name and returns it trimmed.
func NormalizeName(raw string) (string, error) {
	name := strings.TrimSpace(raw)
	n := utf8.RuneCountInString(name)
	if !utf8.ValidString(name) || n < 1 || n > maxNameLen {
		return "", fmt.Errorf("full_name must be 1..%d characters", maxNameLen)
	}
	if hasControl(name) || strings.ContainsAny(name, "<>") {
		return "", fmt.Errorf("full_name contains forbidden characters")
	}
	return name, nil
}

// ValidateID checks the id is a UUID.
func ValidateID(id string) error {
	if _, err := uuid.Parse(id); err != nil {
		return fmt.Errorf("id must be a UUID")
	}
	return nil
}

func hasControl(s string) bool {
	return strings.IndexFunc(s, unicode.IsControl) >= 0
}
