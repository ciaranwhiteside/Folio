import java.io.OutputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

/** JDK 21 source launcher. Verify the actual uploaded bytes against an independent pin. */
class VerifyBundle {
    public static void main(String[] args) throws Exception {
        var expected = HexFormat.of().parseHex(args[1].replace(":", ""));
        if (expected.length != 32) throw new IllegalArgumentException("Expected SHA-256");
        var seen = new HashSet<String>();
        var digest = MessageDigest.getInstance("SHA-256");
        try (var jar = new JarFile(Path.of(args[0]).toFile(), true, ZipFile.OPEN_READ)) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var name = entry.getName();
                if (!seen.add(name)) throw new SecurityException("Duplicate entry " + name);
                if (entry.isDirectory() || name.matches("(?i)META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC))")) continue;
                try (var stream = jar.getInputStream(entry)) {
                    stream.transferTo(OutputStream.nullOutputStream());
                }
                var signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1)
                    throw new SecurityException("Missing or ambiguous signature on " + name);
                var cert = signers[0].getSignerCertPath().getCertificates().get(0);
                if (!MessageDigest.isEqual(expected, digest.digest(cert.getEncoded())))
                    throw new SecurityException("Unexpected upload certificate");
            }
        }
        if (!seen.contains("base/manifest/AndroidManifest.xml") || !seen.contains("BundleConfig.pb"))
            throw new SecurityException("Missing bundle metadata");
        System.out.println("Verified upload certificate and signed payloads");
    }
}
