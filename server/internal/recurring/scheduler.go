package recurring

import (
	"context"
	"log/slog"
	"sync"
	"time"
)

// RunOnceGenerator is the subset of Generator used by the scheduler.
type RunOnceGenerator interface {
	RunOnce(ctx context.Context, today time.Time) (generated, skipped int, err error)
}

// Scheduler periodically runs recurring transaction generation.
type Scheduler struct {
	generator RunOnceGenerator
	interval  time.Duration
	logger    *slog.Logger
	wg        sync.WaitGroup
}

func NewScheduler(generator RunOnceGenerator, interval time.Duration, logger *slog.Logger) *Scheduler {
	if logger == nil {
		logger = slog.Default()
	}
	if interval <= 0 {
		interval = 5 * time.Minute
	}
	return &Scheduler{
		generator: generator,
		interval:  interval,
		logger:    logger,
	}
}

// Run blocks until the context is cancelled. It runs one tick immediately and
// then every configured interval.
func (s *Scheduler) Run(ctx context.Context) {
	s.wg.Add(1)
	defer s.wg.Done()

	s.tick(ctx)

	ticker := time.NewTicker(s.interval)
	defer ticker.Stop()

	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			s.tick(ctx)
		}
	}
}

// Wait blocks until the current tick (if any) and the Run loop finish.
func (s *Scheduler) Wait() {
	s.wg.Wait()
}

func (s *Scheduler) tick(ctx context.Context) {
	generated, skipped, err := s.generator.RunOnce(ctx, time.Now().UTC())
	if err != nil {
		s.logger.Error("recurring scheduler tick failed", "event", "recurring_scheduler_error", "error", err)
		return
	}
	if generated > 0 || skipped > 0 {
		s.logger.Info("recurring scheduler tick",
			"event", "recurring_scheduler_tick",
			"generated", generated,
			"skipped", skipped,
		)
	}
}
