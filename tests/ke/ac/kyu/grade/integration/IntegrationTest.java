package ke.ac.kyu.grade.integration;

import ke.ac.kyu.grade.client.LecturerClient;
import ke.ac.kyu.grade.client.StudentClient;
import ke.ac.kyu.grade.server.RegistryMain;
import ke.ac.kyu.grade.server.ServerMain;
import ke.ac.kyu.grade.testutil.Harness;
import ke.ac.kyu.grade.testutil.Harness.Proc;
import ke.ac.kyu.grade.testutil.TestServer;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Task 7.2: registry, server and three clients, each in its own JVM process. */
class IntegrationTest {

    @Test void notificationReachesTwoStudentProcesses() throws Exception {
        Path log = Path.of("evidence/integration-test.log");
        Files.createDirectories(log.getParent());
        Files.deleteIfExists(log);
        try (Harness h = new Harness(TestServer.freePort(), log.toString())) {
            Proc registry = h.start("registry", RegistryMain.class);
            assertTrue(registry.waitFor("registry ready", 10_000));
            Proc server = h.start("server", ServerMain.class);
            assertTrue(server.waitFor("GradeService bound", 10_000));

            Proc s1 = h.start("student-KYU001", StudentClient.class, "listen", "KYU001", "60000");
            Proc s2 = h.start("student-KYU002", StudentClient.class, "listen", "KYU002", "60000");
            assertTrue(s1.waitFor("SUBSCRIBED", 10_000));
            assertTrue(s2.waitFor("SUBSCRIBED", 10_000));

            Proc lec1 = h.start("lecturer-1", LecturerClient.class, "submit", "KYU001", "SPC2401", "78");
            assertEquals(0, lec1.waitExit(10_000));
            Proc lec2 = h.start("lecturer-2", LecturerClient.class, "submit", "KYU002", "SPC2401", "64");
            assertEquals(0, lec2.waitExit(10_000));
            Proc lec3 = h.start("lecturer-3", LecturerClient.class, "publish", "SPC2401");
            assertEquals(0, lec3.waitExit(10_000));

            assertTrue(s1.waitFor("NOTIFICATION student=KYU001 marks published for SPC2401", 8_000));
            assertTrue(s2.waitFor("NOTIFICATION student=KYU002 marks published for SPC2401", 8_000));

            Proc get = h.start("student-get", StudentClient.class, "get", "KYU001", "SPC2401");
            assertEquals(0, get.waitExit(10_000));
            assertTrue(get.outputContains("= 78"));

            Proc bad = h.start("lecturer-bad", LecturerClient.class, "submit", "KYU001", "SPC2401", "150");
            assertEquals(2, bad.waitExit(10_000));              // application error, exit code 2
            assertTrue(bad.outputContains("REJECTED"));
        }
    }
}
