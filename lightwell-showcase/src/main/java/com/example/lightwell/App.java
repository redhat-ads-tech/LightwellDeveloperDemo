package com.example.lightwell;

import com.example.lightwell.probes.ProbeSuite;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Lightwell showcase. The same code is built against three dependency sources
 * (see pom.xml profiles) to show what changes and what stays the same.
 *
 * <pre>
 *   provenance  where each library jar came from, its version and checksum
 *   demo        a small business pipeline using all the libraries
 *   probe       known upstream CVE triggers, run safely in-process
 *   all         every one of the above (default)
 * </pre>
 */
public final class App {

    private App() {
    }

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "all";
        Properties build = buildInfo();
        String flavor = build.getProperty("flavor", "unknown");
        String via = "artifactory".equals(build.getProperty("via")) ? " (via Artifactory)" : "";

        System.out.println();
        System.out.println("=== Lightwell showcase - build flavor: " + flavor + via + " ===");

        switch (command) {
            case "provenance" -> ProvenanceReport.print();
            case "demo" -> OrderPipeline.run();
            case "probe" -> ProbeSuite.run();
            case "all" -> {
                ProvenanceReport.print();
                OrderPipeline.run();
                ProbeSuite.run();
            }
            default -> {
                System.err.println("Unknown command: " + command + " (use provenance|demo|probe|all)");
                System.exit(2);
            }
        }
    }

    static Properties buildInfo() {
        Properties p = new Properties();
        try (InputStream in = App.class.getResourceAsStream("/showcase.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (IOException ignored) {
            // the flavor label is informational only
        }
        return p;
    }
}
