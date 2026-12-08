package user

import (
	"context"
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"fmt"
	"time"

	"github.com/google/uuid"
	"golang.org/x/crypto/bcrypt"
)

// ErrInvalidCredentials is the single error for unknown email or wrong password.
var ErrInvalidCredentials = errors.New("invalid credentials")

// InvalidInputError marks a validation failure.
type InvalidInputError struct{ Msg string }

func (e *InvalidInputError) Error() string { return e.Msg }

const newUserKYCTier = 1

// Service owns the user business rules.
type Service struct {
	store     Store
	cost      int
	dummyHash string // compared against on unknown email to equalize timing
}

// NewService builds a Service; cost is the bcrypt cost.
func NewService(store Store, cost int) (*Service, error) {
	dummy, err := hashPassword("timing-equalizer-password", cost)
	if err != nil {
		return nil, err
	}
	return &Service{store: store, cost: cost, dummyHash: dummy}, nil
}

// Register validates input and creates the user.
func (s *Service) Register(ctx context.Context, email, password, fullName string) (User, error) {
	e, err := NormalizeEmail(email)
	if err != nil {
		return User{}, &InvalidInputError{err.Error()}
	}
	if err := ValidatePassword(password); err != nil {
		return User{}, &InvalidInputError{err.Error()}
	}
	name, err := NormalizeName(fullName)
	if err != nil {
		return User{}, &InvalidInputError{err.Error()}
	}
	hash, err := hashPassword(password, s.cost)
	if err != nil {
		return User{}, err
	}
	u := User{ID: uuid.NewString(), Email: e, PasswordHash: hash, FullName: name,
		KYCTier: newUserKYCTier, CreatedAt: time.Now().UTC()}
	if err := s.store.Create(ctx, u); err != nil {
		return User{}, err
	}
	return u, nil
}

// Login verifies credentials; unknown email and wrong password are indistinguishable.
func (s *Service) Login(ctx context.Context, email, password string) (User, error) {
	e, err := NormalizeEmail(email)
	if err != nil || ValidatePassword(password) != nil {
		_ = checkPassword(s.dummyHash, "x")
		return User{}, ErrInvalidCredentials
	}
	u, err := s.store.ByEmail(ctx, e)
	if errors.Is(err, ErrNotFound) {
		_ = checkPassword(s.dummyHash, password)
		return User{}, ErrInvalidCredentials
	}
	if err != nil {
		return User{}, err
	}
	if checkPassword(u.PasswordHash, password) != nil {
		return User{}, ErrInvalidCredentials
	}
	return u, nil
}

// Get returns a user by id.
func (s *Service) Get(ctx context.Context, id string) (User, error) {
	if err := ValidateID(id); err != nil {
		return User{}, &InvalidInputError{err.Error()}
	}
	return s.store.ByID(ctx, id)
}

// bcrypt rejects inputs over 72 bytes, so pre-hash to a fixed 44-char string.
func prehash(password string) []byte {
	sum := sha256.Sum256([]byte(password))
	return []byte(base64.StdEncoding.EncodeToString(sum[:]))
}

func hashPassword(password string, cost int) (string, error) {
	h, err := bcrypt.GenerateFromPassword(prehash(password), cost)
	if err != nil {
		return "", fmt.Errorf("hash password: %w", err)
	}
	return string(h), nil
}

func checkPassword(hash, password string) error {
	return bcrypt.CompareHashAndPassword([]byte(hash), prehash(password))
}
