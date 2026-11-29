package recurring

import (
	"context"
	"io"
	"log/slog"
	"sync/atomic"
	"testing"
	"time"
)

type fakeRunOnce struct {
	calls int32
	ch    chan struct{}
	block chan struct{}
}

func (f *fakeRunOnce) RunOnce(context.Context, time.Time) (int, int, error) {
	atomic.AddInt32(&f.calls, 1)
	if f.ch != nil {
		select {
		case f.ch <- struct{}{}:
		default:
		}
	}
	if f.block != nil {
		<-f.block
	}
	return 0, 0, nil
}

func discardLogger() *slog.Logger {
	return slog.New(slog.NewTextHandler(io.Discard, nil))
}

func TestSchedulerRunsImmediatelyAndPeriodically(t *testing.T) {
	generator := &fakeRunOnce{ch: make(chan struct{}, 10)}
	scheduler := NewScheduler(generator, 10*time.Millisecond, discardLogger())

	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	go func() {
		scheduler.Run(ctx)
		close(done)
	}()

	for i := 0; i < 3; i++ {
		select {
		case <-generator.ch:
		case <-time.After(2 * time.Second):
			cancel()
			t.Fatal("scheduler did not tick in time")
		}
	}

	cancel()
	select {
	case <-done:
	case <-time.After(2 * time.Second):
		t.Fatal("scheduler did not stop after cancellation")
	}
	scheduler.Wait()

	if calls := atomic.LoadInt32(&generator.calls); calls < 3 {
		t.Fatalf("calls = %d, want at least 3", calls)
	}
}

func TestSchedulerWaitBlocksForRunningTick(t *testing.T) {
	generator := &fakeRunOnce{block: make(chan struct{})}
	scheduler := NewScheduler(generator, time.Hour, discardLogger())

	ctx, cancel := context.WithCancel(context.Background())
	runDone := make(chan struct{})
	go func() {
		scheduler.Run(ctx)
		close(runDone)
	}()

	deadline := time.After(2 * time.Second)
	for atomic.LoadInt32(&generator.calls) == 0 {
		select {
		case <-deadline:
			cancel()
			t.Fatal("scheduler did not start its tick")
		case <-time.After(time.Millisecond):
		}
	}

	cancel()

	waitDone := make(chan struct{})
	go func() {
		scheduler.Wait()
		close(waitDone)
	}()

	select {
	case <-waitDone:
		t.Fatal("Wait returned before the running tick finished")
	case <-time.After(50 * time.Millisecond):
	}

	close(generator.block)

	select {
	case <-waitDone:
	case <-time.After(2 * time.Second):
		t.Fatal("Wait did not return after the tick finished")
	}
	select {
	case <-runDone:
	case <-time.After(2 * time.Second):
		t.Fatal("Run did not return after the tick finished")
	}
}
