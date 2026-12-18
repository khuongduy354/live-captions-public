package local.fedora.captions;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Base64;
import java.net.InetSocketAddress;
import java.security.cert.CertificateException;
import javax.net.ssl.*;

final class Server {
    static void validateHost(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4 || !"100".equals(parts[0]))
            throw new IllegalArgumentException("Expected Tailscale IPv4");
        for (String part : parts) {
            if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255)
                throw new IllegalArgumentException("Invalid IPv4");
        }
        int second = Integer.parseInt(parts[1]);
        if (second < 64 || second > 127)
            throw new IllegalArgumentException("Outside Tailscale range");
    }

    static X509Certificate verify(String host, String pem) throws Exception {
        validateHost(host);
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
            .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)));
        cert.checkValidity();
        cert.verify(cert.getPublicKey());
        for (List<?> name : cert.getSubjectAlternativeNames()) {
            if (Integer.valueOf(7).equals(name.get(0)) && host.equals(name.get(1))) return cert;
        }
        throw new IllegalArgumentException("Certificate does not match address");
    }

    // First use trusts the selected Tailscale peer. Later connections require the saved certificate.
    static String connect(String host, String saved) throws Exception {
        validateHost(host);
        X509Certificate pinned = saved.isEmpty() ? null : verify(host, saved);
        X509TrustManager trust = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                throw new CertificateException("Client certificates unsupported");
            }
            public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                if (chain == null || chain.length != 1) throw new CertificateException("Expected one certificate");
                if (pinned != null && !pinned.equals(chain[0])) throw new CertificateException("Server changed");
                try {
                    verify(host, encode(chain[0]));
                } catch (Exception e) { throw new CertificateException(e); }
            }
        };
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[]{trust}, null);
        try (SSLSocket socket = (SSLSocket) tls.getSocketFactory().createSocket()) {
            socket.connect(new InetSocketAddress(host, 8765), 4500);
            socket.setSoTimeout(4500);
            socket.startHandshake();
            return encode((X509Certificate) socket.getSession().getPeerCertificates()[0]);
        }
    }

    private static String encode(X509Certificate cert) throws CertificateException {
        return "-----BEGIN CERTIFICATE-----\n" +
            Base64.getMimeEncoder().encodeToString(cert.getEncoded()) +
            "\n-----END CERTIFICATE-----\n";
    }
}
