package com.example.lightwell.probes;

/**
 * A safe, in-process trigger for a known upstream weakness. {@link #attack()}
 * feeds a crafted input to the library:
 * <ul>
 *   <li>if it returns normally, crashes the thread (StackOverflowError / OOM)
 *       or does not finish in time, the library accepted the input:
 *       VULNERABLE;</li>
 *   <li>if the library rejects the input with its own exception, it enforced
 *       a limit: PROTECTED.</li>
 * </ul>
 */
public interface Probe {

    String library();

    String cve();

    String description();

    void attack() throws Exception;

    /**
     * Whether an exception thrown by {@link #attack()} comes from the fix.
     * Most fixes add a limit, so any controlled rejection counts. A probe can
     * narrow this when even the vulnerable version throws.
     */
    default boolean rejectedByFix(Throwable t) {
        return true;
    }
}
