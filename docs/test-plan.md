# Test plan (task 7.1)

Results come from `evidence/test-output.txt` (29 tests, 0 failed). Section 6 functions: **F1** submitMark,
**F2** getMark, **F3** publishMarks, **F4** subscribe/unsubscribe + lease, **F5** concurrency, **F6** fault handling.

| ID | Function | Input | Expected | Actual | Pass/Fail | Automated test |
|----|----------|-------|----------|--------|-----------|----------------|
| T01 | F1 | submitMark(KYU001, SPC2401, 78) then getMark | returns 78 | 78 | Pass | MarkStoreTest.storesAndReturnsMark |
| T02 | F1 | mark = 150 | InvalidMarkException, nothing stored | rejected, count 0 | Pass | MarkStoreTest.rejectsMarkAboveRange |
| T03 | F1 | mark = -1 | InvalidMarkException | rejected | Pass | MarkStoreTest.rejectsNegativeMark |
| T04 | F1 | marks 0 and 100 (boundaries) | accepted | accepted | Pass | MarkStoreTest.acceptsBoundaryMarks |
| T05 | F1 | blank student id / null unit | InvalidMarkException | rejected | Pass | MarkStoreTest.rejectsBlankIds |
| T06 | F2 | getMark("NOBODY", SPC2401) | UnknownStudentException | thrown | Pass | MarkStoreTest.unknownStudentThrows |
| T07 | F2 | known student, unit never marked | MarkNotFoundException | thrown | Pass | ServiceTest.unknownStudentAndMissingUnit |
| T08 | F1 | same requestId sent twice (retry), 70 then 99 | applied once, mark stays 70 | 70, duplicates=1 | Pass | ServiceTest.duplicateRequestIdIsAppliedOnce |
| T09 | F3/F4 | subscribed student with a mark, publishMarks | one callback for SPC2401 | 1 callback | Pass | ServiceTest.subscribedStudentWithMarkIsNotified |
| T10 | F4 | lease 50 ms, wait 120 ms, publish | no callback, subscription gone | 0 callbacks | Pass | ServiceTest.expiredLeaseGetsNoNotification |
| T11 | F4 | renew lease before expiry, publish | callback delivered | 1 callback | Pass | ServiceTest.renewingExtendsTheLease |
| T12 | F4 | unsubscribe then publish | no callback | 0 callbacks | Pass | ServiceTest.unsubscribeStopsNotifications |
| T13 | F3 | one listener throws RemoteException, one healthy | dead one removed, healthy notified | 1 notified, 1 left | Pass | ServiceTest.unreachableListenerIsSkippedAndRemovedOthersStillNotified |
| T14 | F5 | 20 RMI clients x 50 x 2 submits at once | 2000 stored, none lost | submitted=2000 | Pass | ConcurrencyTest.twentyClientsSubmitAtOnceWithNoLostUpdate |
| T15 | F5 | listener calls getMark inside markPublished | completes, no deadlock | completed < 10 s | Pass | ConcurrencyTest.callbackThatCallsBackIntoServerDoesNotDeadlock |
| T16 | F6 | reply delayed 1.5 s, client timeout 0.5 s | retry, applied once | submitted=1, duplicate>=1 | Pass | FaultToleranceTest.delayedReplyCausesRetryButMarkIsAppliedOnce |
| T17 | F6 | server delay 2 s, timeout 0.3 s, 1 retry | RemoteException after retries | thrown | Pass | FaultToleranceTest.delayLongerThanTimeoutFailsAfterRetries |
| T18 | F6 | submit 150 with retries=5 | fails fast, not retried | < 1.5 s | Pass | FaultToleranceTest.applicationErrorIsNotRetried |
| T19 | F6 | server process killed, then getMark | exit 3, FAILED, timestamped WARN in log | as expected | Pass | FaultToleranceTest.serverKilledMidCallClientFailsCleanlyAndLogs |
| T20 | F3/F6 | subscribed student process killed, publish | dead skipped+removed, live notified | as expected | Pass | FaultToleranceTest.offlineSubscriberIsSkippedAndRemovedOthersNotified |
| T21 | all | registry, server, 2 students, 3 lecturer commands in separate JVMs | both students print NOTIFICATION | both printed | Pass | IntegrationTest.notificationReachesTwoStudentProcesses |

## 7.4 Performance summary (1 core: `taskset -c 0`; request = 4 ms CPU + 6 ms I/O)

| Workers | Remote req/s | Model 4.3 req/s | Remote mean ms |
|--------:|-------------:|----------------:|---------------:|
| 1 | 94.3 | 100 | 10.6 |
| 2 | 137.0 | 200 | 14.6 |
| 4 | 240.4 | 250 | 16.6 |
| 8 | 240.2 | 250 | 33.2 |
| 16 | 242.4 | 250 | 65.7 |

Local call 0.029 us vs remote (loopback RMI) 18.2 us per call (about 600x). Graph: `evidence/benchmark.png`.
Differences from the model: 2 workers is below 200 because the two threads' CPU bursts sometimes collide on the
single core; the plateau is about 3% below 250 because of RMI marshalling, scheduling and JVM overhead.
Latency grows linearly after 4 workers (Little's law): extra threads only queue for the CPU.

## 7.5 Defects found and fixed
Only #2 was found by running the code; #1 and #3 are design hazards found by review and then locked in with tests.
Your group should add any defects it genuinely hits while testing.
1. `sid + unit` key could collide ("AB"+"C1" = "ABC"+"1"): fixed with a `(student, unit)` record key (`keysDoNotCollide`).
2. `StudentClient demo` unexported the stub instead of the listener object ("object not exported"): found in the demo run, fixed.
3. An invalid first attempt would have burned the request id: validation now runs before the id is recorded (`invalidMarkIsNotRememberedSoCorrectedRetryWorks`).

## Limitations of the testing
1. All processes run on one machine over loopback, so real network latency, loss and NAT/firewall behaviour for callbacks are only simulated by artificial server delays (`tc netem` is not used by the automated tests).
2. The request-id cache and the marks are in memory only: a server restart loses both, so a retry across a server restart can apply twice and this is not tested for persistence.
