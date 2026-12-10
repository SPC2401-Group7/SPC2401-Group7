package ke.ac.kyu.grade.client;

import ke.ac.kyu.grade.api.GradeException;
import ke.ac.kyu.grade.api.StudentListener;
import ke.ac.kyu.grade.util.Config;
import ke.ac.kyu.grade.util.FailureLogger;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.OffsetDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Student command-line client.
 *   get <studentId> <unitCode>
 *   listen <studentId> [leaseMs]     subscribe, renew the lease at half-life, print notifications until Ctrl-C
 *   unsubscribe <studentId>
 *   demo <studentId> <unitCode>      calls subscribe, getMark and unsubscribe
 * The listener is exported as a remote object, so the server receives a STUB (remote reference), not a copy.
 */
public final class StudentClient {

    private static final class Listener implements StudentListener {
        private final String studentId;
        Listener(String studentId) { this.studentId = studentId; }
        @Override public void markPublished(String unitCode) {
            System.out.println(OffsetDateTime.now() + " NOTIFICATION student=" + studentId
                    + " marks published for " + unitCode);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) { usage(); System.exit(1); }
        Config cfg = Config.load();
        String hostname = cfg.get("server.hostname");
        if (!hostname.isBlank()) System.setProperty("java.rmi.server.hostname", hostname); // for the callback export
        FailureLogger log = new FailureLogger(cfg.get("log.file"));
        try (RetryingProxy proxy = new RetryingProxy(cfg, log)) {
            switch (args[0]) {
                case "get" -> {
                    need(args, 3);
                    System.out.println("MARK " + args[1] + " " + args[2] + " = " + proxy.getMark(args[1], args[2]));
                }
                case "unsubscribe" -> {
                    need(args, 2);
                    proxy.unsubscribe(args[1]);
                    System.out.println("OK unsubscribed " + args[1]);
                }
                case "listen" -> {
                    need(args, 2);
                    listen(proxy, cfg, args[1], args.length > 2 ? Long.parseLong(args[2]) : 60_000L, log);
                }
                case "demo" -> {
                    need(args, 3);
                    demo(proxy, args[1], args[2]);
                }
                default -> { usage(); System.exit(1); }
            }
        } catch (GradeException e) {
            System.out.println("REJECTED " + e.getMessage());
            System.exit(2);
        } catch (RemoteException e) {
            System.out.println("FAILED " + e.getMessage());
            System.exit(3);
        }
    }

    private static void listen(RetryingProxy proxy, Config cfg, String sid, long leaseMs, FailureLogger log)
            throws Exception {
        Listener impl = new Listener(sid);
        StudentListener stub = (StudentListener) UnicastRemoteObject.exportObject(impl, 0);
        long granted = proxy.subscribe(sid, stub, leaseMs);
        System.out.println("SUBSCRIBED student=" + sid + " lease=" + granted + "ms");
        ScheduledExecutorService renew = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lease-renew"); t.setDaemon(true); return t; });
        long period = Math.max(1, granted / 2);
        renew.scheduleAtFixedRate(() -> {
            try { proxy.subscribe(sid, stub, leaseMs); }
            catch (RemoteException e) { log.warn("student", "lease renewal failed", e); }
        }, period, period, TimeUnit.MILLISECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { proxy.unsubscribe(sid); } catch (Exception ignored) { }
        }));
        Thread.currentThread().join();
    }

    private static void demo(RetryingProxy proxy, String sid, String unit) throws Exception {
        Listener impl = new Listener(sid);
        StudentListener stub = (StudentListener) UnicastRemoteObject.exportObject(impl, 0);
        System.out.println("subscribe lease=" + proxy.subscribe(sid, stub, 30_000));
        System.out.println("getMark " + sid + " " + unit + " -> " + proxy.getMark(sid, unit));
        proxy.unsubscribe(sid);
        System.out.println("unsubscribe done");
        UnicastRemoteObject.unexportObject(impl, true);
    }

    private static void need(String[] a, int n) { if (a.length < n) { usage(); System.exit(1); } }

    private static void usage() {
        System.out.println("usage: StudentClient get <studentId> <unit> | listen <studentId> [leaseMs] | unsubscribe <studentId> | demo <studentId> <unit>");
    }
}
