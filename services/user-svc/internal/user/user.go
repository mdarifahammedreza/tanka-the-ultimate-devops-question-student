// Package user implements registration, login and lookup of users.
package user

import (
	"context"
	"errors"
	"time"
)

// User is the account record. PasswordHash never leaves this package's store/service.
type User struct {
	ID           string
	Email        string
	PasswordHash string
	FullName     string
	KYCTier      int32
	CreatedAt    time.Time
}

var (
	// ErrEmailTaken is returned when the email is already registered.
	ErrEmailTaken = errors.New("email already registered")
	// ErrNotFound is returned when no user matches.
	ErrNotFound = errors.New("user not found")
)

// Store persists users.
type Store interface {
	Create(ctx context.Context, u User) error
	ByEmail(ctx context.Context, email string) (User, error)
	ByID(ctx context.Context, id string) (User, error)
}
