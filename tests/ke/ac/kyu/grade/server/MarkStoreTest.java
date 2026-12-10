package ke.ac.kyu.grade.server;

import ke.ac.kyu.grade.api.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MarkStoreTest {
    private final MarkStore store = new MarkStore(0, 100);

    @Test void storesAndReturnsMark() throws Exception {
        store.put("KYU001", "SPC2401", 78);
        assertEquals(78, store.get("KYU001", "SPC2401"));
        assertEquals(1, store.submittedCount());
    }

    @Test void overwriteKeepsLatestMark() throws Exception {
        store.put("KYU001", "SPC2401", 50);
        store.put("KYU001", "SPC2401", 60);
        assertEquals(60, store.get("KYU001", "SPC2401"));
    }

    @Test void rejectsMarkAboveRange() {
        assertThrows(InvalidMarkException.class, () -> store.put("KYU001", "SPC2401", 150));
        assertEquals(0, store.submittedCount());
    }

    @Test void rejectsNegativeMark() {
        assertThrows(InvalidMarkException.class, () -> store.put("KYU001", "SPC2401", -1));
    }

    @Test void acceptsBoundaryMarks() throws Exception {
        store.put("A", "U", 0);
        store.put("B", "U", 100);
        assertEquals(0, store.get("A", "U"));
        assertEquals(100, store.get("B", "U"));
    }

    @Test void rejectsBlankIds() {
        assertThrows(InvalidMarkException.class, () -> store.put(" ", "SPC2401", 50));
        assertThrows(InvalidMarkException.class, () -> store.put("KYU001", null, 50));
    }

    @Test void unknownStudentThrows() {
        assertThrows(UnknownStudentException.class, () -> store.get("NOBODY", "SPC2401"));
    }

    @Test void knownStudentWithoutUnitThrowsMarkNotFound() throws Exception {
        store.put("KYU001", "SPC2401", 78);
        assertThrows(MarkNotFoundException.class, () -> store.get("KYU001", "SPC9999"));
    }

    @Test void keysDoNotCollide() throws Exception {      // the original sid+unit key would collide here
        store.put("AB", "C1", 10);
        store.put("ABC", "1", 20);
        assertEquals(10, store.get("AB", "C1"));
        assertEquals(20, store.get("ABC", "1"));
    }

    @Test void listsStudentsPerUnit() throws Exception {
        store.put("S1", "U1", 1);
        store.put("S2", "U1", 2);
        store.put("S3", "U2", 3);
        assertEquals(2, store.studentsWithMarks("U1").size());
        assertTrue(store.studentsWithMarks("NONE").isEmpty());
    }
}
