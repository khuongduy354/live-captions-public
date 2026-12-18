package local.fedora.captions;
import java.nio.file.Files;
import java.nio.file.Paths;

public class ServerTest {
    public static void main(String[] args) throws Exception {
        String pem = new String(Files.readAllBytes(Paths.get(args[0])), "UTF-8");
        Server.verify(args[1], pem);
        if (args.length > 2) {
            String saved = Server.connect(args[1], "");
            if (!Server.verify(args[1], pem).equals(Server.verify(args[1], saved))) throw new AssertionError();
            Server.connect(args[1], saved);
            if (args.length > 3) {
                String other = new String(Files.readAllBytes(Paths.get(args[3])), "UTF-8");
                Server.verify(args[1], other);
                try { Server.connect(args[1], other); throw new AssertionError("Changed certificate accepted"); }
                catch (javax.net.ssl.SSLException expected) { System.out.println("Changed certificate rejected"); }
            }
            System.out.println("First connection and pinned reconnect passed");
        }
        for (String bad : new String[] {"127.0.0.1", "100.128.0.1", args[1]+"/path",
                "100.64.1.256", args[1].equals("100.64.0.1") ? "100.64.0.2" : "100.64.0.1"}) {
            try {
                Server.verify(bad, pem);
                throw new AssertionError("Accepted " + bad);
            } catch (IllegalArgumentException expected) {}
        }
        System.out.println("Server settings validation passed");
    }
}
