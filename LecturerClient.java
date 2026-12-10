package ke.ac.kyu.grade.client;

import ke.ac.kyu.grade.api.GradeException;
import ke.ac.kyu.grade.util.Config;
import ke.ac.kyu.grade.util.FailureLogger;

import java.rmi.RemoteException;

/**
 * Lecturer command-line client.
 *   submit <studentId> <unitCode> <mark>
 *   get <studentId> <unitCode>
 *   publish <unitCode>
 *   demo                       (calls submitMark, getMark and publishMarks)
 * Exit codes: 0 ok, 1 usage, 2 application error, 3 network failure after retries.
 */
public final class LecturerClient {
    public static void main(String[] args) {
        if (args.length == 0) { usage(); System.exit(1); }
        Config cfg = Config.load();
        FailureLogger log = new FailureLogger(cfg.get("log.file"));
        try (RetryingProxy proxy = new RetryingProxy(cfg, log)) {
            switch (args[0]) {
                case "submit" -> {
                    need(args, 4);
                    proxy.submitMark(args[1], args[2], Integer.parseInt(args[3]));
                    System.out.println("OK submitted " + args[1] + " " + args[2] + " " + args[3]);
                }
                case "get" -> {
                    need(args, 3);
                    System.out.println("MARK " + args[1] + " " + args[2] + " = " + proxy.getMark(args[1], args[2]));
                }
                case "publish" -> {
                    need(args, 2);
                    proxy.publishMarks(args[1]);
                    System.out.println("OK published " + args[1]);
                }
                case "demo" -> demo(proxy);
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

    private static void demo(RetryingProxy proxy) throws RemoteException, GradeException {
        String unit = "SPC2401";
        String[] ids = {"KYU001", "KYU002", "KYU003"};
        int[] marks = {78, 64, 91};
        for (int i = 0; i < ids.length; i++) {
            proxy.submitMark(ids[i], unit, marks[i]);
            System.out.println("submitMark " + ids[i] + " " + unit + " " + marks[i]);
        }
        for (String id : ids) System.out.println("getMark " + id + " -> " + proxy.getMark(id, unit));
        proxy.publishMarks(unit);
        System.out.println("publishMarks " + unit);
    }

    private static void need(String[] a, int n) { if (a.length < n) { usage(); System.exit(1); } }

    private static void usage() {
        System.out.println("usage: LecturerClient submit <studentId> <unit> <mark> | get <studentId> <unit> | publish <unit> | demo");
    }
}
