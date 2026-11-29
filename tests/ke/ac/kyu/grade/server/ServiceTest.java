package ke.ac.kyu.grade.server;

import ke.ac.kyu.grade.api.*;
import ke.ac.kyu.grade.util.Config;
import ke.ac.kyu.grade.util.FailureLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.rmi.RemoteException;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Service logic called directly (no network): validation, request ids, leases, notification rules. */
class ServiceTest {
    private GradeServiceImpl svc;

    @BeforeEach void setUp() { svc = new GradeServiceImpl(Config.of("log.file", ""), new FailureLogger("")); }
    @AfterEach void tearDown() { svc.close(); }

    private static void await(List<Future<?>> fs) throws Exception {
        for (Future<?> f : fs) f.get(5, TimeUnit.SECONDS);
    }

    @Test void duplicateRequestIdIsAppliedOnce() throws Exception {
        svc.submitMark("req-1", "KYU001", "SPC2401", 70);
        svc.submitMark("req-1", "KYU001", "SPC2401", 99);   // a retry carrying the same id
        assertEquals(70, svc.getMark("KYU001", "SPC2401"));
        assertEquals(1, svc.submittedCount());
        assertEquals(1, svc.duplicateCount());
    }

    @Test void differentRequestIdsAreBothApplied() throws Exception {
        svc.submitMark("r1", "KYU001", "SPC2401", 70);
        svc.submitMark("r2", "KYU001", "SPC2401", 80);
        assertEquals(80, svc.getMark("KYU001", "SPC2401"));
        assertEquals(2, svc.submittedCount());
    }

    @Test void invalidMarkIsNotRememberedSoCorrectedRetryWorks() throws Exception {
        assertThrows(InvalidMarkException.class, () -> svc.submitMark("r1", "KYU001", "SPC2401", 150));
        svc.submitMark("r1", "KYU001", "SPC2401", 50);
        assertEquals(50, svc.getMark("KYU001", "SPC2401"));
    }

    @Test void unknownStudentAndMissingUnit() throws Exception {
        assertThrows(UnknownStudentException.class, () -> svc.getMark("GHOST", "SPC2401"));
        svc.submitMark("KYU001", "SPC2401", 70);
        assertThrows(MarkNotFoundException.class, () -> svc.getMark("KYU001", "OTHER"));
    }

    @Test void subscribedStudentWithMarkIsNotified() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        svc.submitMark("S1", "SPC2401", 70);
        svc.subscribe("S1", unit -> { assertEquals("SPC2401", unit); calls.incrementAndGet(); });
        await(svc.publish("SPC2401"));
        assertEquals(1, calls.get());
    }

    @Test void studentWithoutMarkInUnitIsNotNotified() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        svc.submitMark("S1", "OTHER", 70);
        svc.subscribe("S1", unit -> calls.incrementAndGet());
        await(svc.publish("SPC2401"));
        assertEquals(0, calls.get());
    }

    @Test void unreachableListenerIsSkippedAndRemovedOthersStillNotified() throws Exception {
        AtomicInteger good = new AtomicInteger();
        svc.submitMark("DEAD", "SPC2401", 50);
        svc.submitMark("LIVE", "SPC2401", 60);
        svc.subscribe("DEAD", unit -> { throw new RemoteException("connection refused"); });
        svc.subscribe("LIVE", unit -> good.incrementAndGet());
        assertEquals(2, svc.subscriptionCount());
        await(svc.publish("SPC2401"));
        assertEquals(1, good.get());
        assertEquals(1, svc.subscriptionCount());           // DEAD removed, LIVE kept
    }

    @Test void expiredLeaseGetsNoNotification() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        svc.submitMark("S1", "SPC2401", 70);
        svc.subscribe("S1", unit -> calls.incrementAndGet(), 50);   // 50 ms lease
        Thread.sleep(120);                                          // the student's laptop "sleeps"
        await(svc.publish("SPC2401"));
        assertEquals(0, calls.get());
        assertEquals(0, svc.subscriptionCount());
    }

    @Test void renewingExtendsTheLease() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        svc.submitMark("S1", "SPC2401", 70);
        StudentListener l = unit -> calls.incrementAndGet();
        svc.subscribe("S1", l, 200);
        Thread.sleep(120);
        svc.subscribe("S1", l, 200);                                // renewal
        Thread.sleep(120);                                          // 240 ms after first, 120 after renewal
        await(svc.publish("SPC2401"));
        assertEquals(1, calls.get());
    }

    @Test void unsubscribeStopsNotifications() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        svc.submitMark("S1", "SPC2401", 70);
        svc.subscribe("S1", unit -> calls.incrementAndGet());
        svc.unsubscribe("S1");
        await(svc.publish("SPC2401"));
        assertEquals(0, calls.get());
    }

    @Test void publishBlankUnitRejected() {
        assertThrows(InvalidMarkException.class, () -> svc.publishMarks(""));
    }
}
