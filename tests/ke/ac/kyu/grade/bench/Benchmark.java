package ke.ac.kyu.grade.bench;

import ke.ac.kyu.grade.api.GradeService;
import ke.ac.kyu.grade.testutil.TestServer;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Task 7.4. Part A: mean latency of a local call vs a remote (RMI loopback) call.
 * Part B: throughput and mean latency for 1,2,4,8,16 concurrent workers when each request costs
 * 4 ms CPU + 6 ms disk wait (the 4.3 model). Run pinned to one core:  taskset -c 0 ...
 * Usage: Benchmark [secondsPerRun]    Output: evidence/benchmark-latency.csv, evidence/benchmark-throughput.csv
 */
public final class Benchmark {
    public static void main(String[] args) throws Exception {
        int seconds = args.length > 0 ? Integer.parseInt(args[0]) : 4;
        Files.createDirectories(Path.of("evidence"));
        partA();
        partB(seconds);
    }

    private static void partA() throws Exception {
        try (TestServer ts = new TestServer(); PrintWriter out = new PrintWriter("evidence/benchmark-latency.csv")) {
            ts.impl.submitMark("S1", "U1", 70);
            GradeService local = ts.impl, remote = ts.stub;
            for (int i = 0; i < 20_000; i++) { local.getMark("S1", "U1"); remote.getMark("S1", "U1"); }  // warm-up
            int nl = 2_000_000, nr = 30_000;
            long t0 = System.nanoTime();
            for (int i = 0; i < nl; i++) local.getMark("S1", "U1");
            double localUs = (System.nanoTime() - t0) / 1e3 / nl;
            t0 = System.nanoTime();
            for (int i = 0; i < nr; i++) remote.getMark("S1", "U1");
            double remoteUs = (System.nanoTime() - t0) / 1e3 / nr;
            out.println("call,mean_latency_us");
            out.printf("local,%.3f%n", localUs);
            out.printf("remote,%.3f%n", remoteUs);
            System.out.printf("LATENCY local=%.3f us  remote=%.1f us  ratio=%.0fx%n", localUs, remoteUs, remoteUs / localUs);
        }
    }

    private static void partB(int seconds) throws Exception {
        try (TestServer ts = new TestServer("sim.cpu.ms", "4", "sim.io.ms", "6");
             PrintWriter out = new PrintWriter("evidence/benchmark-throughput.csv")) {
            ts.impl.submitMark("S1", "U1", 70);
            out.println("workers,remote_throughput_rps,remote_mean_ms,local_throughput_rps,local_mean_ms");
            run(ts.stub, 2, 1);  // warm-up
            for (int w : new int[]{1, 2, 4, 8, 16}) {
                double[] r = run(ts.stub, w, seconds), l = run(ts.impl, w, seconds);
                out.printf("%d,%.1f,%.2f,%.1f,%.2f%n", w, r[0], r[1], l[0], l[1]);
                System.out.printf("THROUGHPUT workers=%2d remote=%.1f rps (%.2f ms)  local=%.1f rps (%.2f ms)%n",
                        w, r[0], r[1], l[0], l[1]);
            }
        }
    }

    /** returns {requests per second, mean latency ms} for 'workers' closed-loop threads. */
    private static double[] run(GradeService svc, int workers, int seconds) throws Exception {
        AtomicLong count = new AtomicLong(), nanos = new AtomicLong();
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        Thread[] ts = new Thread[workers];
        long start = System.nanoTime();
        for (int i = 0; i < workers; i++) {
            ts[i] = new Thread(() -> {
                long c = 0, n = 0;
                try {
                    while (System.nanoTime() < end) {
                        long t = System.nanoTime();
                        svc.getMark("S1", "U1");
                        n += System.nanoTime() - t; c++;
                    }
                } catch (Exception e) { throw new RuntimeException(e); }
                count.addAndGet(c); nanos.addAndGet(n);
            });
            ts[i].start();
        }
        for (Thread t : ts) t.join();
        double elapsed = (System.nanoTime() - start) / 1e9;
        return new double[]{count.get() / elapsed, nanos.get() / 1e6 / Math.max(1, count.get())};
    }
}
