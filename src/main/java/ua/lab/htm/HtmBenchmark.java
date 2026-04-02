package ua.lab.htm;

import ua.lab.db.AccountDao;
import ua.lab.benchmark.BenchmarkResult;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.StampedLock;

public class HtmBenchmark {

    private static final int MAX_RETRIES = 10;

    private final DataSource dataSource;
    private final int accountCount;
    private final int threadCount;
    private final int operationsPerThread;

    private final AtomicLong successCount = new AtomicLong(0);
    private final AtomicLong abortCount   = new AtomicLong(0);
    private final AtomicLong retryCount   = new AtomicLong(0);

    private final StampedLock globalLock = new StampedLock();

    public HtmBenchmark(DataSource dataSource, int accountCount,
                         int threadCount, int operationsPerThread) {
        this.dataSource         = dataSource;
        this.accountCount       = accountCount;
        this.threadCount        = threadCount;
        this.operationsPerThread = operationsPerThread;
    }

    public BenchmarkResult run() throws InterruptedException {
        AccountDao dao = new AccountDao(dataSource);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        List<Future<Void>> futures = new ArrayList<>();

        long startMs = System.currentTimeMillis();

        for (int t = 0; t < threadCount; t++) {
            futures.add(executor.submit(() -> {
                Random rng = new Random();
                for (int op = 0; op < operationsPerThread; op++) {
                    long fromId = rng.nextInt(accountCount) + 1;
                    long toId;
                    do { toId = rng.nextInt(accountCount) + 1; } while (toId == fromId);
                    BigDecimal amount = BigDecimal.valueOf(rng.nextInt(100) + 1);

                    executeWithHtmSimulation(dao, fromId, toId, amount);
                }
                return null;
            }));
        }

        for (Future<Void> f : futures) {
            try { f.get(); } catch (ExecutionException e) {}
        }

        long elapsedMs = System.currentTimeMillis() - startMs;
        executor.shutdown();

        long totalOps = (long) threadCount * operationsPerThread;
        double throughput = (double) successCount.get() / (elapsedMs / 1000.0);

        return new BenchmarkResult(
            "HTM (simulated)",
            threadCount,
            successCount.get(),
            abortCount.get(),
            retryCount.get(),
            elapsedMs,
            throughput
        );
    }

    private void executeWithHtmSimulation(AccountDao dao, long fromId, long toId, BigDecimal amount) {
        int attempt = 0;
        while (attempt < MAX_RETRIES) {
            long stamp = globalLock.tryOptimisticRead();

            try {
    boolean success = dao.transferFunds(fromId, toId, amount);

        if (!globalLock.validate(stamp)) {
            abortCount.incrementAndGet();
            retryCount.incrementAndGet();
            attempt++;
            Thread.yield();
            continue;
        }

        if (success) successCount.incrementAndGet();
        else abortCount.incrementAndGet();
        return;

    } catch (AccountDao.OptimisticLockException e) {
        abortCount.incrementAndGet();
        retryCount.incrementAndGet();
        attempt++;
        Thread.yield();
    } catch (Exception e) {
        String cause = e.getCause() != null ? e.getCause().getMessage() : "";
        if (cause.contains("Deadlock") || cause.contains("40001")) {
            abortCount.incrementAndGet();
            retryCount.incrementAndGet();
            attempt++;
            Thread.yield();
        } else {
            abortCount.incrementAndGet();
            return;
        }
    }
            }
        abortCount.incrementAndGet();
        executeFallback(dao, fromId, toId, amount);
    }

    private void executeFallback(AccountDao dao, long fromId, long toId, BigDecimal amount) {
        long stamp = globalLock.writeLock();
        try {
            boolean success = dao.transferFunds(fromId, toId, amount);
            if (success) successCount.incrementAndGet();
        } catch (AccountDao.OptimisticLockException | RuntimeException ignored) {
        } finally {
            globalLock.unlockWrite(stamp);
        }
    }
}