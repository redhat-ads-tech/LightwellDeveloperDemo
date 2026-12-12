package com.example.lightwell;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * For each curated library: which jar the class was loaded from, its version,
 * the repository Maven resolved it from (Maven's _remote.repositories marker
 * next to the jar), and the jar's SHA-256.
 */
final class ProvenanceReport {

    private static final Map<String, String> LIBRARIES = new LinkedHashMap<>();

    static {
        LIBRARIES.put("woodstox-core", "com.ctc.wstx.stax.WstxInputFactory");
        LIBRARIES.put("json-path", "com.jayway.jsonpath.JsonPath");
        LIBRARIES.put("org.json", "org.json.JSONObject");
        LIBRARIES.put("spring-core", "org.springframework.core.SpringVersion");
        LIBRARIES.put("spring-expression", "org.springframework.expression.spel.standard.SpelExpressionParser");
        LIBRARIES.put("spring-jcl", "org.apache.commons.logging.LogFactory");
    }

    private ProvenanceReport() {
    }

    static void print() throws Exception {
        System.out.println();
        System.out.println("--- Provenance: where did each library come from? ---");
        System.out.printf("%-18s %-28s %-22s %-10s %s%n", "library", "version", "resolved from", "build", "sha256 (first 16)");
        for (Map.Entry<String, String> e : LIBRARIES.entrySet()) {
            Path jar = jarOf(Class.forName(e.getValue()));
            String file = jar.getFileName().toString();
            String version = jar.getParent().getFileName().toString();
            String repo = resolvedFrom(jar);
            String build = version.contains(".rhlw-") ? "REMEDIATED"
                    : repo.startsWith("lightwell") ? "VALIDATED" : "upstream";
            System.out.printf("%-18s %-28s %-22s %-10s %s%n", e.getKey(), version, repo, build,
                    sha256(jar).substring(0, 16));
            if (!file.endsWith(".jar")) {
                System.out.println("   (loaded from " + jar + ")");
            }
        }
        System.out.println();
        System.out.println("REMEDIATED = Red Hat backported CVE fixes into the same upstream line (.rhlw-NNNNN suffix).");
        System.out.println("VALIDATED  = same version as upstream, rebuilt by Red Hat from source and signed, with SBOM + provenance.");
    }

    private static Path jarOf(Class<?> type) throws URISyntaxException {
        CodeSource cs = type.getProtectionDomain().getCodeSource();
        return Path.of(cs.getLocation().toURI());
    }

    /** Maven writes "&lt;file&gt;&gt;&lt;repositoryId&gt;=" lines into _remote.repositories. */
    private static String resolvedFrom(Path jar) throws IOException {
        Path marker = jar.resolveSibling("_remote.repositories");
        if (!Files.exists(marker)) {
            return "?";
        }
        String prefix = jar.getFileName() + ">";
        List<String> lines = Files.readAllLines(marker);
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                String id = line.substring(prefix.length()).replace("=", "");
                return id.isEmpty() ? "?" : id;
            }
        }
        return "?";
    }

    private static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
