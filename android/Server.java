package local.fedora.captions;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.List;

final class Server {
    static X509Certificate verify(String host, String pem) throws Exception {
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
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
            .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)));
        cert.checkValidity();
        cert.verify(cert.getPublicKey());
        for (List<?> name : cert.getSubjectAlternativeNames()) {
            if (Integer.valueOf(7).equals(name.get(0)) && host.equals(name.get(1))) return cert;
        }
        throw new IllegalArgumentException("Certificate does not match address");
    }
}
