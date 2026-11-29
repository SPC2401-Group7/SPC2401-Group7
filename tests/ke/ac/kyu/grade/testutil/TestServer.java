package ke.ac.kyu.grade.testutil;

import ke.ac.kyu.grade.api.GradeService;
import ke.ac.kyu.grade.server.GradeServiceImpl;
import ke.ac.kyu.grade.util.Config;
import ke.ac.kyu.grade.util.FailureLogger;

import java.io.IOException;
import java.net.ServerSocket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;

/** In-process registry + exported GradeServiceImpl on a free port (real RMI over loopback). */
public final class TestServer implements AutoCloseable {
    static { System.setProperty("java.rmi.server.hostname", "127.0.0.1"); }

    public final int port;
    public final GradeServiceImpl impl;
    public final GradeService stub;
    private final Registry registry;

    /** extra = key,value,... overrides for the server config (e.g. "sim.io.ms","300"). */
    public TestServer(String... extra) throws Exception {
        this.port = freePort();
        String[] kv = new String[extra.length + 4];
        kv[0] = "registry.port"; kv[1] = String.valueOf(port); kv[2] = "log.file"; kv[3] = "";
        System.arraycopy(extra, 0, kv, 4, extra.length);
        Config cfg = Config.of(kv);
        impl = new GradeServiceImpl(cfg, new FailureLogger(cfg.get("log.file")));
        stub = (GradeService) UnicastRemoteObject.exportObject(impl, 0);
        registry = LocateRegistry.createRegistry(port);
        registry.rebind("GradeService", stub);
    }

    /** Client-side config pointing at this server. */
    public Config clientConfig(String... extra) {
        String[] kv = new String[extra.length + 4];
        kv[0] = "registry.port"; kv[1] = String.valueOf(port); kv[2] = "log.file"; kv[3] = "";
        System.arraycopy(extra, 0, kv, 4, extra.length);
        return Config.of(kv);
    }

    public static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) { return s.getLocalPort(); }
    }

    @Override public void close() throws Exception {
        try { UnicastRemoteObject.unexportObject(impl, true); } catch (Exception ignored) { }
        try { UnicastRemoteObject.unexportObject(registry, true); } catch (Exception ignored) { }
        impl.close();
    }
}
