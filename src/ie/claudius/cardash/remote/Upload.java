package ie.claudius.cardash.remote;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * One picture from the phone settings page (issue #1): the body of a
 * multipart/form-data POST, copied to a stream as it arrives.
 *
 * A phone photo is several megabytes and the head unit may have 1 GB of
 * RAM, so it never sits in memory whole. Android-free, tested by test.sh.
 */
final class Upload {

    /** Large enough for a 48 MP phone JPEG. */
    static final long MAX_BYTES = 25L * 1024 * 1024;
    /** One connection is served at a time, so a stalled phone can't hold it for long. */
    static final long MAX_MILLIS = 60_000;
    private static final int MAX_PART_HEADERS = 8 * 1024;

    private final InputStream in;
    private final long deadline = System.nanoTime() + MAX_MILLIS * 1_000_000L;
    private final byte[] buf = new byte[16 * 1024];
    private int pos, end;
    private long left; // body bytes not yet taken from the socket

    Upload(InputStream in, long length) {
        this.in = in;
        this.left = length;
    }

    /** The boundary from a Content-Type value, or null if it isn't a usable multipart form. */
    static String boundary(String contentType) {
        if (contentType == null) return null;
        String[] parts = contentType.split(";");
        if (!parts[0].trim().toLowerCase(Locale.ROOT).equals("multipart/form-data")) return null;
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].trim();
            if (!p.toLowerCase(Locale.ROOT).startsWith("boundary=")) continue;
            String b = p.substring("boundary=".length());
            if (b.length() >= 2 && b.startsWith("\"") && b.endsWith("\"")) b = b.substring(1, b.length() - 1);
            return b.isEmpty() || b.length() > 70 ? null : b;
        }
        return null;
    }

    /**
     * Copies the first part's content to {@code out}: the form has one
     * field. Returns its size (0 when no file was chosen), or -1 if the
     * body is malformed or ends early.
     */
    long copyFirstPart(String boundary, OutputStream out) throws IOException {
        if (!("--" + boundary).equals(line())) return -1;
        int headers = 0;
        while (true) {
            String h = line();
            if (h == null) return -1;
            if (h.isEmpty()) break;
            headers += h.length();
            if (headers > MAX_PART_HEADERS) return -1;
        }
        // Knuth-Morris-Pratt, so a delimiter split across reads, or
        // picture bytes that start like one, are both handled.
        byte[] d = ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        int[] fail = failure(d);
        byte[] pending = new byte[buf.length];
        int n = 0, k = 0;
        long total = 0;
        while (true) {
            int b = next();
            if (b < 0) return -1;
            while (k > 0 && d[k] != (byte) b) {
                // The first k - fail[k-1] matched bytes turned out to be picture.
                int release = k - fail[k - 1];
                for (int i = 0; i < release; i++) {
                    if (n == pending.length) {
                        out.write(pending, 0, n);
                        n = 0;
                    }
                    pending[n++] = d[i];
                }
                total += release;
                k = fail[k - 1];
            }
            if (d[k] == (byte) b) {
                if (++k == d.length) break;
            } else {
                if (n == pending.length) {
                    out.write(pending, 0, n);
                    n = 0;
                }
                pending[n++] = (byte) b;
                total++;
            }
        }
        out.write(pending, 0, n);
        return total;
    }

    /**
     * Reads and drops what is left of the body. Closing a socket with
     * unread data resets it, and the phone would show a connection error
     * instead of our answer.
     */
    void drain() throws IOException {
        pos = end = 0;
        while (fill()) pos = end = 0;
    }

    private static int[] failure(byte[] d) {
        int[] f = new int[d.length];
        for (int i = 1, k = 0; i < d.length; i++) {
            while (k > 0 && d[k] != d[i]) k = f[k - 1];
            if (d[k] == d[i]) k++;
            f[i] = k;
        }
        return f;
    }

    /** One CRLF-terminated header line without its ending; null at the end or if too long. */
    private String line() throws IOException {
        StringBuilder sb = new StringBuilder();
        while (true) {
            int b = next();
            if (b < 0 || sb.length() > MAX_PART_HEADERS) return null;
            if (b == '\n') {
                int n = sb.length();
                if (n > 0 && sb.charAt(n - 1) == '\r') sb.setLength(n - 1);
                return sb.toString();
            }
            sb.append((char) b);
        }
    }

    private int next() throws IOException {
        if (pos == end && !fill()) return -1;
        return buf[pos++] & 0xFF;
    }

    private boolean fill() throws IOException {
        if (left <= 0) return false;
        if (System.nanoTime() - deadline > 0) throw new IOException("upload took too long");
        int n = in.read(buf, 0, (int) Math.min(buf.length, left));
        if (n <= 0) return false;
        left -= n;
        pos = 0;
        end = n;
        return true;
    }
}
