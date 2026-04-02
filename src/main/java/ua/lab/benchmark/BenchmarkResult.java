package ua.lab.benchmark;

public record BenchmarkResult(
    String mode,
    int threadCount,
    long successOps,
    long abortCount,
    long retryCount,
    long elapsedMs,
    double throughputOpsPerSec
) {
    @Override
    public String toString() {
        return String.format(
            "[%s | threads=%d] success=%d aborts=%d retries=%d time=%dms throughput=%.1f ops/s",
            mode, threadCount, successOps, abortCount, retryCount, elapsedMs, throughputOpsPerSec
        );
    }
}
