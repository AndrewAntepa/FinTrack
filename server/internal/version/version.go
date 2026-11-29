package version

var (
	// Version is set at build time with -ldflags.
	Version = "dev"
	// Commit is set at build time with -ldflags.
	Commit = "unknown"
	// BuildTime is optional; can be set at build time.
	BuildTime = "unknown"
)
