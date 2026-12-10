package ke.ac.kyu.grade.client;

import ke.ac.kyu.grade.api.GradeException;
import ke.ac.kyu.grade.api.GradeService;
import ke.ac.kyu.grade.api.StudentListener;
import ke.ac.kyu.grade.util.Config;
import ke.ac.kyu.grade.util.FailureLogger;

import java.rmi.RemoteException;
import java.rmi.ServerException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * Client-side wrapper adding timeout, retry with back-off and registry re-lookup (task 6.4).
 *
 * Network failures (RemoteException) and timeouts are retried. Application errors (GradeException) are
 * rethrown at once. submitMark creates ONE request id and reuses it on every retry, so the server applies
 * the mark at most once even if the first reply was lost.
 */
public final class RetryingProxy implements AutoCloseable {
    @FunctionalInterface
    private interface Call<T> { T run(GradeService service) throws Exception; }

    private final Config cfg;
    private final FailureLogger log;
    private final long timeoutMs, backoffMs;
    private final int retries;
    private final ExecutorService callers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "rmi-call"); t.setDaemon(true); return t; });
    private volatile GradeService service;

    public RetryingProxy(Config cfg, FailureLogger log) {
        this.cfg = cfg;
        this.log = log;
        this.timeoutMs = cfg.getLong("client.timeout.ms");
        this.retries = cfg.getInt("client.retries");
        this.backoffMs = cfg.getLong("client.backoff.ms");
    }

    private GradeService service() throws Exception {
        GradeService s = service;
        if (s == null) {
            Registry reg = LocateRegistry.getRegistry(cfg.get("registry.host"), cfg.getInt("registry.port"));
            s = (GradeService) reg.lookup(cfg.get("service.name"));   // re-done after every network failure
            service = s;
        }
        return s;
    }

    private <T> T call(String what, Call<T> body) throws RemoteException, GradeException {
        RemoteException last = null;
        for (int attempt = 1; attempt <= retries + 1; attempt++) {
            Future<T> f = null;
            try {
                GradeService s = service();
                f = callers.submit(() -> body.run(s));
                return f.get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                f.cancel(true);
                last = new RemoteException("timeout after " + timeoutMs + " ms", e);
                log.warn("client", what + " attempt " + attempt + "/" + (retries + 1) + " timed out", e);
            } catch (ExecutionException e) {
                Throwable c = e.getCause();
                if (c instanceof GradeException ge) throw ge;                 // application error: do not retry
                if (c instanceof ServerException se) {                        // server-side bug: retry is useless
                    log.warn("client", what + " failed on the server", se);
                    throw se;
                }
                last = (c instanceof RemoteException re) ? re : new RemoteException(String.valueOf(c), c);
                log.warn("client", what + " attempt " + attempt + "/" + (retries + 1) + " failed", c);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RemoteException("interrupted", e);
            } catch (Exception e) {                                           // registry lookup failed
                last = (e instanceof RemoteException re) ? re : new RemoteException(e.toString(), e);
                log.warn("client", what + " attempt " + attempt + "/" + (retries + 1) + " lookup failed", e);
            }
            service = null;                                                   // force a fresh lookup
            if (attempt <= retries) sleep(backoffMs * attempt);
        }
        throw new RemoteException(what + " gave up after " + (retries + 1) + " attempts", last);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public void submitMark(String studentId, String unitCode, int mark) throws RemoteException, GradeException {
        String requestId = UUID.randomUUID().toString();                      // fixed for all retries
        call("submitMark(" + requestId + ")", s -> { s.submitMark(requestId, studentId, unitCode, mark); return null; });
    }

    public int getMark(String studentId, String unitCode) throws RemoteException, GradeException {
        return call("getMark", s -> s.getMark(studentId, unitCode));
    }

    public void publishMarks(String unitCode) throws RemoteException, GradeException {
        call("publishMarks", s -> { s.publishMarks(unitCode); return null; });
    }

    public long subscribe(String studentId, StudentListener l, long leaseMs) throws RemoteException {
        try { return call("subscribe", s -> s.subscribe(studentId, l, leaseMs)); }
        catch (GradeException impossible) { throw new IllegalStateException(impossible); }
    }

    public void unsubscribe(String studentId) throws RemoteException {
        try { call("unsubscribe", s -> { s.unsubscribe(studentId); return null; }); }
        catch (GradeException impossible) { throw new IllegalStateException(impossible); }
    }

    @Override public void close() { callers.shutdownNow(); }
}
