package serverclient;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Utility helper methods shared by the server and client:
 * time formatting and the professional console log formatter.
 */
public class Utils {

    private static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat("HH:mm:ss");
    private static final SimpleDateFormat DATE_TIME_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    /** Returns the current time as HH:mm:ss (thread-safe via synchronization). */
    public static synchronized String currentTime() {
        return TIME_FORMAT.format(new Date());
    }

    /** Returns the current date-time as yyyy-MM-dd HH:mm:ss. */
    public static synchronized String currentDateTime() {
        return DATE_TIME_FORMAT.format(new Date());
    }

    /** A standard 60-character separator line used for console banners. */
    public static String separator() {
        return "============================================================";
    }

    /**
     * Prints a professional, timestamped log entry to the server console.
     * Example output:
     * <pre>
     * [10:31:02] PRIVATE MESSAGE
     *    From          : Alice
     *    To            : Bob
     *    Message       : Hello
     * </pre>
     *
     * @param eventTitle    the title of the event, e.g. "CLIENT CONNECTED"
     * @param keyValuePairs alternating key,value pairs to print underneath
     */
    public static synchronized void logEvent(String eventTitle, String... keyValuePairs) {
        StringBuilder sb = new StringBuilder();
        sb.append("[").append(currentTime()).append("] ").append(eventTitle).append(System.lineSeparator());
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            sb.append(String.format("   %-14s: %s%n", keyValuePairs[i], keyValuePairs[i + 1]));
        }
        System.out.print(sb);
    }
}
