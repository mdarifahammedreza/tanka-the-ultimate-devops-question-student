package user

import (
	"context"
	"errors"
	"testing"

	"golang.org/x/crypto/bcrypt"
)

type memStore struct{ byEmail map[string]User }

func (m *memStore) Create(_ context.Context, u User) error {
	if _, ok := m.byEmail[u.Email]; ok {
		return ErrEmailTaken
	}
	m.byEmail[u.Email] = u
	return nil
}
func (m *memStore) ByEmail(_ context.Context, e string) (User, error) {
	if u, ok := m.byEmail[e]; ok {
		return u, nil
	}
	return User{}, ErrNotFound
}
func (m *memStore) ByID(_ context.Context, id string) (User, error) {
	for _, u := range m.byEmail {
		if u.ID == id {
			return u, nil
		}
	}
	return User{}, ErrNotFound
}

func newSvc(t *testing.T) *Service {
	t.Helper()
	s, err := NewService(&memStore{byEmail: map[string]User{}}, bcrypt.MinCost)
	if err != nil {
		t.Fatal(err)
	}
	return s
}

func TestRegisterLoginFlow(t *testing.T) {
	s, ctx := newSvc(t), context.Background()
	u, err := s.Register(ctx, "A@B.io", "correct horse battery", "Ann")
	if err != nil || u.KYCTier != 1 || u.Email != "a@b.io" {
		t.Fatalf("register: %+v %v", u, err)
	}
	if _, err := s.Register(ctx, "a@b.io", "correct horse battery", "Ann"); !errors.Is(err, ErrEmailTaken) {
		t.Errorf("want ErrEmailTaken, got %v", err)
	}
	if _, err := s.Login(ctx, "A@b.io", "correct horse battery"); err != nil {
		t.Errorf("login: %v", err)
	}
}

func TestLoginSameErrorForUnknownAndWrong(t *testing.T) {
	s, ctx := newSvc(t), context.Background()
	if _, err := s.Register(ctx, "a@b.io", "correct horse battery", "Ann"); err != nil {
		t.Fatal(err)
	}
	_, e1 := s.Login(ctx, "a@b.io", "wrong password!!")
	_, e2 := s.Login(ctx, "nobody@b.io", "wrong password!!")
	if !errors.Is(e1, ErrInvalidCredentials) || !errors.Is(e2, ErrInvalidCredentials) {
		t.Fatalf("got %v / %v", e1, e2)
	}
}

func TestLongPasswordAccepted(t *testing.T) {
	s, ctx := newSvc(t), context.Background()
	pw := string(make([]byte, 0)) + "ééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééééé"
	if _, err := s.Register(ctx, "l@b.io", pw, "Long"); err != nil {
		t.Fatalf("register: %v", err)
	}
	if _, err := s.Login(ctx, "l@b.io", pw); err != nil {
		t.Fatalf("login: %v", err)
	}
}
