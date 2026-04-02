package ua.lab.benchmark;

import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartUtils;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.chart.renderer.category.LineAndShapeRenderer;
import org.jfree.data.category.DefaultCategoryDataset;
import ua.lab.db.AccountDao;
import ua.lab.db.DatabaseSetup;
import ua.lab.htm.HtmBenchmark;
import ua.lab.stm.StmBenchmark;

import javax.sql.DataSource;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class BenchmarkRunner {

    private static final int ACCOUNT_COUNT       = 100;
    private static final int OPS_PER_THREAD      = 500;
    private static final int[] THREAD_COUNTS     = {1, 2, 4, 8, 16};
    private static final int WARMUP_OPS          = 100;

    public static void main(String[] args) throws Exception {
        System.out.println("=== TSX Lab: HTM vs STM Benchmark ===");
        System.out.printf("Accounts: %d | Ops/thread: %d%n%n", ACCOUNT_COUNT, OPS_PER_THREAD);

        DataSource ds = DatabaseSetup.getDataSource();
        AccountDao dao = new AccountDao(ds);

        List<BenchmarkResult> htmResults = new ArrayList<>();
        List<BenchmarkResult> stmResults = new ArrayList<>();

        System.out.println(">>> Warmup...");
        DatabaseSetup.seedAccounts(ACCOUNT_COUNT);
        new HtmBenchmark(ds, ACCOUNT_COUNT, 2, WARMUP_OPS).run();

        for (int threads : THREAD_COUNTS) {
            System.out.printf("%n--- %d thread(s) ---%n", threads);

            DatabaseSetup.seedAccounts(ACCOUNT_COUNT);
            BigDecimal totalBefore = dao.getTotalBalance();

            HtmBenchmark htm = new HtmBenchmark(ds, ACCOUNT_COUNT, threads, OPS_PER_THREAD);
            BenchmarkResult htmResult = htm.run();
            htmResults.add(htmResult);

            BigDecimal totalAfter = dao.getTotalBalance();
            boolean htmCorrect = totalBefore.compareTo(totalAfter) == 0;
            System.out.println(htmResult);
            System.out.printf("  Integrity check: %s (before=%s after=%s)%n",
                htmCorrect ? "PASS ✓" : "FAIL ✗", totalBefore, totalAfter);

            DatabaseSetup.seedAccounts(ACCOUNT_COUNT);
            totalBefore = dao.getTotalBalance();

            StmBenchmark stm = new StmBenchmark(ds, ACCOUNT_COUNT, threads, OPS_PER_THREAD);
            stm.initStmFromDb();
            BenchmarkResult stmResult = stm.run();
            stmResults.add(stmResult);

            totalAfter = dao.getTotalBalance();
            boolean stmCorrect = totalBefore.compareTo(totalAfter) == 0;
            System.out.println(stmResult);
            System.out.printf("  Integrity check: %s (before=%s after=%s)%n",
                stmCorrect ? "PASS ✓" : "FAIL ✗", totalBefore, totalAfter);
        }

        generateCharts(htmResults, stmResults);

        DatabaseSetup.close();
        System.out.println("\n=== Done. Charts saved to ./results/ ===");
    }

    private static void generateCharts(
            List<BenchmarkResult> htmResults,
            List<BenchmarkResult> stmResults) throws IOException {

        File dir = new File("results");
        dir.mkdirs();

        DefaultCategoryDataset throughputDs = new DefaultCategoryDataset();
        for (BenchmarkResult r : htmResults) {
            throughputDs.addValue(r.throughputOpsPerSec(), "HTM (simulated)", r.threadCount() + " threads");
        }
        for (BenchmarkResult r : stmResults) {
            throughputDs.addValue(r.throughputOpsPerSec(), "STM (Multiverse)", r.threadCount() + " threads");
        }

        JFreeChart throughputChart = ChartFactory.createLineChart(
            "Throughput: HTM vs STM",
            "Кількість потоків",
            "Операцій за секунду (ops/s)",
            throughputDs,
            PlotOrientation.VERTICAL,
            true, true, false
        );
        styleChart(throughputChart);
        ChartUtils.saveChartAsPNG(new File("results/throughput.png"), throughputChart, 800, 500);
        System.out.println("[Chart] Saved: results/throughput.png");

        DefaultCategoryDataset abortsDs = new DefaultCategoryDataset();
        for (BenchmarkResult r : htmResults) {
            abortsDs.addValue(r.abortCount(), "HTM aborts", r.threadCount() + " threads");
        }
        for (BenchmarkResult r : stmResults) {
            abortsDs.addValue(r.abortCount(), "STM conflicts", r.threadCount() + " threads");
        }

        JFreeChart abortsChart = ChartFactory.createBarChart(
            "Конфлікти транзакцій: HTM vs STM",
            "Кількість потоків",
            "Кількість abort/conflict",
            abortsDs,
            PlotOrientation.VERTICAL,
            true, true, false
        );
        styleChart(abortsChart);
        ChartUtils.saveChartAsPNG(new File("results/aborts.png"), abortsChart, 800, 500);
        System.out.println("[Chart] Saved: results/aborts.png");

        DefaultCategoryDataset timeDs = new DefaultCategoryDataset();
        for (BenchmarkResult r : htmResults) {
            timeDs.addValue(r.elapsedMs(), "HTM (simulated)", r.threadCount() + " threads");
        }
        for (BenchmarkResult r : stmResults) {
            timeDs.addValue(r.elapsedMs(), "STM (Multiverse)", r.threadCount() + " threads");
        }

        JFreeChart timeChart = ChartFactory.createLineChart(
            "Час виконання: HTM vs STM",
            "Кількість потоків",
            "Час (мс)",
            timeDs,
            PlotOrientation.VERTICAL,
            true, true, false
        );
        styleChart(timeChart);
        ChartUtils.saveChartAsPNG(new File("results/elapsed_time.png"), timeChart, 800, 500);
        System.out.println("[Chart] Saved: results/elapsed_time.png");
    }

    private static void styleChart(JFreeChart chart) {
        chart.setBackgroundPaint(Color.WHITE);
        chart.getTitle().setFont(new Font("SansSerif", Font.BOLD, 16));

        var plot = chart.getPlot();
        plot.setBackgroundPaint(new Color(248, 248, 248));

        if (plot instanceof CategoryPlot cp) {
            cp.setDomainGridlinePaint(Color.LIGHT_GRAY);
            cp.setRangeGridlinePaint(Color.LIGHT_GRAY);

            if (cp.getRenderer() instanceof LineAndShapeRenderer r) {
                r.setDefaultShapesVisible(true);
                r.setSeriesPaint(0, new Color(0x1D9E75));
                r.setSeriesPaint(1, new Color(0xD85A30));
                r.setDefaultStroke(new BasicStroke(2.5f));
            } else if (cp.getRenderer() instanceof BarRenderer r) {
                r.setSeriesPaint(0, new Color(0x1D9E75));
                r.setSeriesPaint(1, new Color(0xD85A30));
            }
        }
    }
}
