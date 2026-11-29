package ke.ac.kyu.grade.server;

import ke.ac.kyu.grade.api.GradeService;
import ke.ac.kyu.grade.api.StudentListener;
import ke.ac.kyu.grade.client.RetryingProxy;
import ke.ac.kyu.grade.testutil.TestServer;
import ke.ac.kyu.grade.util.FailureLogger;
import org.junit.jupiter.api.Test;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Task 7.3: 20 simultaneous RMI clients, no lost update, no deadlock. */
class ConcurrencyTest {
    private static final int CLIENTS = 20, CALLS = 50;

    @Test void twentyClientsSubmitAtOnceWithNoLostUpdate() throws Exception {
        try (TestServer ts = new TestServer()) {
            ExecutorService pool = Executors.newFixedThreadPool(CLIENTS);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> fs = new ArrayList<>();
            for (int c = 0; c < CLIENTS; c++) {
                final int client = c;
                fs.add(pool.submit(() -> {
                    try (RetryingProxy p = new RetryingProxy(ts.clientConfig(), new FailureLogger(""))) {
                        start.await();
                        for (int i = 0; i < CALLS; i++) {
                            p.submitMark("S" + client, "U" + i, (client + i) % 101);   // own keys
                            p.submitMark("SHARED", "U", (client * 5 + i) % 101);       // contended key
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
            pool.shutdown();

            assertEquals(CLIENTS * CALLS * 2, ts.impl.submittedCount(), "lost update on the counter");
            for (int c = 0; c < CLIENTS; c++)
                for (int i = 0; i < CALLS; i++)
                    assertEquals((c + i) % 101, ts.impl.getMark("S" + c, "U" + i));
            int shared = ts.impl.getMark("SHARED", "U");
            assertTrue(shared >= 0 && shared <= 100);
            System.out.println("CONCURRENCY submitted=" + ts.impl.submittedCount()
                    + " expected=" + (CLIENTS * CALLS * 2) + " shared=" + shared);
        }
    }

    /** The Section 4.2 scenario: the listener calls getMark on the server inside markPublished. */
    @Test void callbackThatCallsBackIntoServerDoesNotDeadlock() throws Exception {
        try (TestServer ts = new TestServer()) {
            ts.impl.submitMark("S1", "SPC2401", 77);
            GradeService svc = ts.stub;
            AtomicInteger seen = new AtomicInteger(-1);
            CountDownLatch done = new CountDownLatch(1);
            StudentListener l = unit -> {
                try { seen.set(svc.getMark("S1", unit)); } catch (Exception e) { throw new RemoteException("x", e); }
                done.countDown();
            };
            StudentListener stub = (StudentListener) UnicastRemoteObject.exportObject(l, 0);
            try {
                svc.subscribe("S1", stub);
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    svc.publishMarks("SPC2401");
                    assertTrue(done.await(8, TimeUnit.SECONDS), "callback never completed: deadlock");
                });
                assertEquals(77, seen.get());
            } finally {
                UnicastRemoteObject.unexportObject(l, true);
            }
        }
    }
}
