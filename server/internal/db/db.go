package db

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"
)

// DB wraps a pgx pool and applies per-query timeouts.
type DB struct {
	pool         *pgxpool.Pool
	queryTimeout time.Duration
}

// Open creates a pgx pool and verifies connectivity with a ping.
func Open(ctx context.Context, databaseURL string, connectTimeout, queryTimeout time.Duration) (*DB, error) {
	poolConfig, err := pgxpool.ParseConfig(databaseURL)
	if err != nil {
		// Do not include the URL or raw parser error: it may contain credentials.
		return nil, errors.New("invalid database configuration")
	}
	poolConfig.ConnConfig.ConnectTimeout = connectTimeout

	pool, err := pgxpool.NewWithConfig(ctx, poolConfig)
	if err != nil {
		return nil, fmt.Errorf("create database pool: %w", err)
	}

	pingCtx, cancel := context.WithTimeout(ctx, connectTimeout)
	defer cancel()

	if err := pool.Ping(pingCtx); err != nil {
		pool.Close()
		return nil, fmt.Errorf("ping database: %w", err)
	}

	return &DB{pool: pool, queryTimeout: queryTimeout}, nil
}

// Ping checks database availability with a bounded timeout.
func (d *DB) Ping(ctx context.Context) error {
	if d == nil || d.pool == nil {
		return errors.New("database is not initialized")
	}

	pingCtx, cancel := context.WithTimeout(ctx, d.queryTimeout)
	defer cancel()

	var one int
	if err := d.pool.QueryRow(pingCtx, "SELECT 1").Scan(&one); err != nil {
		return err
	}
	if one != 1 {
		return errors.New("unexpected database readiness response")
	}
	return nil
}

// Pool exposes the underlying pool for feature packages (auth, domain, sync).
func (d *DB) Pool() *pgxpool.Pool {
	if d == nil {
		return nil
	}
	return d.pool
}

// Close releases all database connections.
func (d *DB) Close() {
	if d != nil && d.pool != nil {
		d.pool.Close()
	}
}
