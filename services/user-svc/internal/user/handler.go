package user

import (
	"context"
	"errors"
	"time"

	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"

	userv1 "finlab/user-svc/gen/fintech/user/v1"
	"finlab/user-svc/internal/platform"
)

// Handler adapts Service to the gRPC UserService contract.
type Handler struct {
	userv1.UnimplementedUserServiceServer
	svc *Service
}

// NewHandler wraps a Service.
func NewHandler(svc *Service) *Handler { return &Handler{svc: svc} }

// Register implements UserService.
func (h *Handler) Register(ctx context.Context, r *userv1.RegisterRequest) (*userv1.RegisterResponse, error) {
	u, err := h.svc.Register(ctx, r.GetEmail(), r.GetPassword(), r.GetFullName())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &userv1.RegisterResponse{User: toProto(u)}, nil
}

// Login implements UserService.
func (h *Handler) Login(ctx context.Context, r *userv1.LoginRequest) (*userv1.LoginResponse, error) {
	u, err := h.svc.Login(ctx, r.GetEmail(), r.GetPassword())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &userv1.LoginResponse{User: toProto(u)}, nil
}

// GetUser implements UserService.
func (h *Handler) GetUser(ctx context.Context, r *userv1.GetUserRequest) (*userv1.GetUserResponse, error) {
	u, err := h.svc.Get(ctx, r.GetId())
	if err != nil {
		return nil, toStatus(ctx, err)
	}
	return &userv1.GetUserResponse{User: toProto(u)}, nil
}

func toProto(u User) *userv1.User {
	return &userv1.User{Id: u.ID, Email: u.Email, FullName: u.FullName, KycTier: u.KYCTier,
		CreatedAt: u.CreatedAt.UTC().Format(time.RFC3339)}
}

func toStatus(ctx context.Context, err error) error {
	var invalid *InvalidInputError
	switch {
	case errors.As(err, &invalid):
		platform.LoggerFrom(ctx).Warn("invalid input rejected", "reason", invalid.Msg)
		return status.Error(codes.InvalidArgument, invalid.Msg)
	case errors.Is(err, ErrEmailTaken):
		return status.Error(codes.AlreadyExists, "email already registered")
	case errors.Is(err, ErrInvalidCredentials):
		return status.Error(codes.Unauthenticated, "invalid credentials")
	case errors.Is(err, ErrNotFound):
		return status.Error(codes.NotFound, "user not found")
	default:
		platform.LoggerFrom(ctx).Error("internal error", "error", err.Error())
		return status.Error(codes.Internal, "internal error")
	}
}
