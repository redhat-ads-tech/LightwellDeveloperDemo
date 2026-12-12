package com.example.lightwell.probes;

import java.util.concurrent.atomic.AtomicReference;

/** Runs each probe on its own small-stack worker thread, with a timeout. */
public final class ProbeSuite {

    private static final long STACK_BYTES = 512 * 1024;
    private static final long TIMEOUT_MS = 10_000;

    private ProbeSuite() {
    }

    public static void run() throws InterruptedException {
        System.out.println();
        System.out.println("--- Probes: known upstream CVE triggers (local, in-process) ---");
        System.out.printf("%-18s %-15s %-11s %s%n", "library", "CVE", "result", "detail");
        int vulnerable = 0;
        for (Probe p : Probes.all()) {
            Result r = execute(p);
            if (r.vulnerable) {
                vulnerable++;
            }
            System.out.printf("%-18s %-15s %-11s %s%n", p.library(), p.cve(),
                    r.vulnerable ? "VULNERABLE" : "PROTECTED", r.detail);
            System.out.printf("%-18s %-15s %-11s   (%s)%n", "", "", "", p.description());
        }
        System.out.println();
        System.out.println(vulnerable + " of " + Probes.all().size() + " probes found a vulnerable library.");
    }

    private static Result execute(Probe probe) throws InterruptedException {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(null, () -> {
            try {
                probe.attack();
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "probe-" + probe.cve(), STACK_BYTES);
        worker.setDaemon(true);
        long start = System.nanoTime();
        worker.start();
        worker.join(TIMEOUT_MS);
        long ms = (System.nanoTime() - start) / 1_000_000;

        if (worker.isAlive()) {
            return new Result(true, "no answer after " + TIMEOUT_MS + " ms (hang)");
        }
        Throwable t = failure.get();
        if (t == null) {
            return new Result(true, "input accepted, no limit enforced (" + ms + " ms)");
        }
        if (t instanceof StackOverflowError) {
            return new Result(true, "StackOverflowError, thread crashed");
        }
        if (t instanceof OutOfMemoryError) {
            return new Result(true, "OutOfMemoryError");
        }
        Throwable root = rootCause(t);
        if (root instanceof StackOverflowError) {
            return new Result(true, "StackOverflowError (wrapped in " + t.getClass().getSimpleName() + ")");
        }
        if (!probe.rejectedByFix(t)) {
            return new Result(true, "fix not present: " + t.getClass().getSimpleName() + ": " + shorten(t.getMessage()));
        }
        return new Result(false, "rejected: " + t.getClass().getSimpleName() + ": " + shorten(t.getMessage()));
    }

    private static Throwable rootCause(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c) {
            c = c.getCause();
        }
        return c;
    }

    private static String shorten(String s) {
        if (s == null) {
            return "";
        }
        String one = s.replaceAll("\\s+", " ");
        return one.length() > 90 ? one.substring(0, 90) + "..." : one;
    }

    private record Result(boolean vulnerable, String detail) {
    }
}
