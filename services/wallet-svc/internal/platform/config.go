// Package platform holds cross-cutting service plumbing: config, logging,
// the gRPC interceptor and the HTTP ops server.
package platform

import (
	"fmt"
	"os"
)

// Getenv returns the env var or the fallback when unset/empty.
func Getenv(name, fallback string) string {
	if v := os.Getenv(name); v != "" {
		return v
	}
	return fallback
}

// Require returns the env var or an error naming the missing variable.
func Require(name string) (string, error) {
	v := os.Getenv(name)
	if v == "" {
		return "", fmt.Errorf("required env var %s is not set", name)
	}
	return v, nil
}
