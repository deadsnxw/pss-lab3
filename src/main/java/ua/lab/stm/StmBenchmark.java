package ua.lab.stm;

import org.multiverse.api.StmUtils;
import org.multiverse.api.Txn;
import org.multiverse.api.callables.TxnVoidCallable;
import org.multiverse.api.references.TxnLong;
import ua.lab.benchmark.BenchmarkResult;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

public class StmBenchmark {

    private final DataSource dataSource;
    private final int accountCount;
    private final int threadCount;
    private final int operationsPerThread;

    private final AtomicLong successCount = new AtomicLong(0);
    private final AtomicLong conflictCount = new AtomicLong(0);

    private TxnLong[] stmBalances;

    public StmBenchmark(DataSource dataSource, int accountCount,
                         int threadCount, int operationsPerThread) {
        this.dataSource          = dataSource;
        this.accountCount        = accountCount;
        this.threadCount         = threadCount;
        this.operationsPerThread = operationsPerThread;
    }

    public void initStmFromDb() {
        stmBalances = new TxnLong[accountCount + 1];

        String sql = "SELECT id, balance FROM accounts ORDER BY id";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                int id = rs.getInt("id");
                long balanceCents = rs.getBigDecimal("balance")
                    .multiply(BigDecimal.valueOf(100))
                    .longValue();
                if (id <= accountCount) {
                    stmBalances[id] = StmUtils.newTxnLong(balanceCents);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to init STM from DB", e);
        }

        System.out.printf("[STM] Initialized %d transactional references.%n", accountCount);
    }

    public BenchmarkResult run() throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        List<Future<Void>> futures = new ArrayList<>();

        long startMs = System.currentTimeMillis();

        for (int t = 0; t < threadCount; t++) {
            futures.add(executor.submit(() -> {
                Random rng = new Random();
                for (int op = 0; op < operationsPerThread; op++) {
                    int fromId = rng.nextInt(accountCount) + 1;
                    int toId;
                    do { toId = rng.nextInt(accountCount) + 1; } while (toId == fromId);
                    long amountCents = (rng.nextInt(100) + 1) * 100L;

                    executeStmTransfer(fromId, toId, amountCents);
                }
                return null;
            }));
        }

        for (Future<Void> f : futures) {
            try { f.get(); } catch (ExecutionException ignored) {}
        }

        long elapsedMs = System.currentTimeMillis() - startMs;
        executor.shutdown();

        flushStmToDb();

        double throughput = (double) successCount.get() / (elapsedMs / 1000.0);

        return new BenchmarkResult(
            "STM (Multiverse)",
            threadCount,
            successCount.get(),
            conflictCount.get(),
            0L,
            elapsedMs,
            throughput
        );
    }

    private void executeStmTransfer(int fromId, int toId, long amountCents) {
        final int fId = fromId;
        final int tId = toId;
        final boolean[] transferred = {false};

        try {
            StmUtils.atomic(new TxnVoidCallable() {
                @Override
                public void call(Txn txn) {
                    long fromBalance = stmBalances[fId].get(txn);
                    if (fromBalance < amountCents) {
                        transferred[0] = false;
                        return;
                    }
                    stmBalances[fId].set(txn, fromBalance - amountCents);
                    stmBalances[tId].increment(txn, amountCents);
                    transferred[0] = true;
                }
            });
            if (transferred[0]) successCount.incrementAndGet();
        } catch (Exception e) {
            conflictCount.incrementAndGet();
        }
    }

    private void flushStmToDb() {
        String sql = "UPDATE accounts SET balance = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (int id = 1; id <= accountCount; id++) {
                    if (stmBalances[id] != null) {
                        BigDecimal balance = BigDecimal.valueOf(stmBalances[id].atomicGet())
                            .divide(BigDecimal.valueOf(100));
                        ps.setBigDecimal(1, balance);
                        ps.setInt(2, id);
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
            }
            conn.commit();
            System.out.println("[STM] Flushed balances to H2.");
        } catch (SQLException e) {
            throw new RuntimeException("Failed to flush STM to DB", e);
        }
    }
}