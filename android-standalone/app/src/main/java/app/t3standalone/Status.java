package app.t3standalone;

final class Status {
    static volatile boolean ready = false;
    static volatile boolean failed = false;
    static volatile boolean exit = false;
    static volatile String pairUrl = null;
    private static final StringBuilder LOG = new StringBuilder();

    static synchronized void reset() {
        LOG.setLength(0);
        ready = false;
        failed = false;
        exit = false;
        pairUrl = null;
    }

    static synchronized void add(String s) {
        LOG.append(s).append('\n');
        if (LOG.length() > 6000) LOG.delete(0, LOG.length() - 5000);
    }

    static synchronized String tail() {
        return LOG.toString();
    }
}
