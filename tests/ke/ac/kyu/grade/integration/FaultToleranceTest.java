package ke.ac.kyu.grade.integration;

import ke.ac.kyu.grade.api.GradeException;
import ke.ac.kyu.grade.client.LecturerClient;
import ke.ac.kyu.grade.client.RetryingProxy;
import ke.ac.kyu.grade.client.StudentClient;
import ke.ac.kyu.grade.server.RegistryMain;
import ke.ac.kyu.grade.server.ServerMain;
import ke.ac.kyu.grade.testutil.Harness;
import ke.ac.kyu.grade.testutil.Harness.Proc;
import ke.ac.kyu.grade.testutil.TestServer;
import ke.ac.kyu.grade.util.FailureLogger;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.RemoteException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Task 7.3: server stopped mid-call, subscriber offline, network delay. Observed semantics are printed. */
class FaultToleranceTest {

    /** Reply delayed longer than the client timeout: client retries with the SAME id; server applies once. */
    @Test void delayedReplyCausesRetryButMarkIsAppliedOnce() throws Exception {
        try (TestServer ts = new TestServer("sim.submit.delay.ms", "1500", "sim.submit.delay.count", "1");
             RetryingProxy p = new RetryingProxy(ts.clientConfig("client.timeout.ms", "500",
                     "client.retries", "3", "client.backoff.ms", "100"),
                     new FailureLogger("evidence/fault-delay.log"))) {
            p.submitMark("KYU001", "SPC2401", 70);
            assertEquals(70, p.getMark("KYU001", "SPC2401"));
            assertEquals(1, ts.impl.submittedCount(), "retry must not apply the mark twice");
            assertTrue(ts.impl.duplicateCount() >= 1, "server should have seen the retry");
            System.out.println("OBSERVED submitMark with lost/late reply: executed once, duplicates ignored="
                    + ts.impl.duplicateCount() + " => at-most-once (matches 1.2)");
        }
    }

    /** Delay longer than every attempt: client gives up with RemoteException (it cannot know the outcome). */
    @Test void delayLongerThanTimeoutFailsAfterRetries() throws Exception {
        try (TestServer ts = new TestServer("sim.io.ms", "2000");
             RetryingProxy p = new RetryingProxy(ts.clientConfig("client.timeout.ms", "300",
                     "client.retries", "1", "client.backoff.ms", "50"), new FailureLogger(""))) {
            ts.impl.submitMark("KYU001", "SPC2401", 70);
            assertThrows(RemoteException.class, () -> p.getMark("KYU001", "SPC2401"));
        }
    }

    @Test void applicationErrorIsNotRetried() throws Exception {
        try (TestServer ts = new TestServer();
             RetryingProxy p = new RetryingProxy(ts.clientConfig("client.retries", "5"), new FailureLogger(""))) {
            long t0 = System.nanoTime();
            assertThrows(GradeException.class, () -> p.submitMark("KYU001", "SPC2401", 150));
            assertTrue((System.nanoTime() - t0) / 1_000_000 < 1500, "invalid input must fail fast, not retry");
        }
    }

    /** Server process killed while a getMark call is in progress. */
    @Test void serverKilledMidCallClientFailsCleanlyAndLogs() throws Exception {
        Path log = Path.of("evidence/fault-server-killed.log");
        Files.createDirectories(log.getParent());
        Files.deleteIfExists(log);
        try (Harness h = new Harness(TestServer.freePort(), log.toString())) {
            assertTrue(h.start("registry", RegistryMain.class).waitFor("registry ready", 10_000));
            Proc server = h.start("server", ServerMain.class);   // default: no simulated delay
            assertTrue(server.waitFor("GradeService bound", 10_000));
            assertEquals(0, h.start("seed", LecturerClient.class, "submit", "KYU001", "SPC2401", "78").waitExit(10_000));
            server.kill();                                        // server dies; stale stub stays in the registry
            Proc get = h.start("student", List.of("-Dclient.timeout.ms=1500", "-Dclient.retries=2",
                    "-Dclient.backoff.ms=200"), StudentClient.class, "get", "KYU001", "SPC2401");
            assertEquals(3, get.waitExit(30_000));
            assertTrue(get.outputContains("FAILED"));
            assertTrue(Files.readString(log).contains("[WARN ] [client]"), "failure must be logged with a timestamp");
            System.out.println("OBSERVED server down: RemoteException after 3 attempts, logged (at-most-once client gives up)");
        }
    }

    /** A subscribed student process dies; publish must skip it and still notify the other student. */
    @Test void offlineSubscriberIsSkippedAndRemovedOthersNotified() throws Exception {
        Path log = Path.of("evidence/fault-offline-subscriber.log");
        Files.createDirectories(log.getParent());
        Files.deleteIfExists(log);
        try (Harness h = new Harness(TestServer.freePort(), log.toString())) {
            assertTrue(h.start("registry", RegistryMain.class).waitFor("registry ready", 10_000));
            Proc server = h.start("server", ServerMain.class);
            assertTrue(server.waitFor("GradeService bound", 10_000));
            Proc dead = h.start("student-DEAD", StudentClient.class, "listen", "DEAD", "60000");
            Proc live = h.start("student-LIVE", StudentClient.class, "listen", "LIVE", "60000");
            assertTrue(dead.waitFor("SUBSCRIBED", 10_000));
            assertTrue(live.waitFor("SUBSCRIBED", 10_000));
            assertEquals(0, h.start("l1", LecturerClient.class, "submit", "DEAD", "SPC2401", "50").waitExit(10_000));
            assertEquals(0, h.start("l2", LecturerClient.class, "submit", "LIVE", "SPC2401", "60").waitExit(10_000));
            dead.kill();                                          // laptop goes offline without unsubscribing
            dead.process.waitFor();
            assertEquals(0, h.start("l3", LecturerClient.class, "publish", "SPC2401").waitExit(10_000));
            assertTrue(live.waitFor("NOTIFICATION student=LIVE", 8_000));
            assertTrue(server.waitFor("listener of DEAD unreachable; skipped and removed", 8_000));
        }
    }
}
