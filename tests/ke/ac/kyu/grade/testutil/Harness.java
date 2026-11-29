package ke.ac.kyu.grade.testutil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/** Starts registry/server/clients as SEPARATE JVM processes and captures their output. */
public final class Harness implements AutoCloseable {
    public static final class Proc {
        public final String name;
        public final Process process;
        public final List<String> lines = new CopyOnWriteArrayList<>();

        Proc(String name, Process p) {
            this.name = name; this.process = p;
            Thread t = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) { lines.add(line); System.out.println("[" + name + "] " + line); }
                } catch (IOException ignored) { }
            }, "out-" + name);
            t.setDaemon(true); t.start();
        }

        public boolean waitFor(String text, long ms) throws InterruptedException {
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                for (String l : lines) if (l.contains(text)) return true;
                Thread.sleep(25);
            }
            return false;
        }

        public boolean outputContains(String text) { return lines.stream().anyMatch(l -> l.contains(text)); }
        public int waitExit(long ms) throws InterruptedException {
            if (!process.waitFor(ms, TimeUnit.MILLISECONDS)) throw new IllegalStateException(name + " did not exit");
            Thread.yield();
            try { Thread.sleep(100); } catch (InterruptedException ignored) { }
            return process.exitValue();
        }
        public void kill() { process.destroyForcibly(); }
    }

    public final int port;
    private final String logFile;
    private final List<Proc> procs = new ArrayList<>();

    public Harness(int port, String logFile) { this.port = port; this.logFile = logFile; }

    public Proc start(String name, List<String> jvmProps, Class<?> main, String... args) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(System.getProperty("java.home") + "/bin/java");
        cmd.add("-cp"); cmd.add(System.getProperty("java.class.path"));
        cmd.add("-Dregistry.port=" + port);
        cmd.add("-Dserver.hostname=127.0.0.1");
        cmd.add("-Dlog.file=" + logFile);
        cmd.addAll(jvmProps);
        cmd.add(main.getName());
        for (String a : args) cmd.add(a);
        Proc p = new Proc(name, new ProcessBuilder(cmd).redirectErrorStream(true).start());
        procs.add(p);
        return p;
    }

    public Proc start(String name, Class<?> main, String... args) throws IOException {
        return start(name, List.of(), main, args);
    }

    @Override public void close() { for (Proc p : procs) p.kill(); }
}
