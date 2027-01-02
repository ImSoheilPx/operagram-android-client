package org.telegram.messenger;

// One per account, used on the UI thread. A read that overlaps an edit must
// never replace the new list in memory or in SQLite.
final class SavedGifSync {
    private int writes;
    private boolean reading;
    private boolean refreshRequested;
    private boolean changed;

    boolean beginRead(boolean force) {
        if (reading || writes != 0) {
            refreshRequested |= force;
            return false;
        }
        reading = true;
        changed = false;
        refreshRequested = false;
        return true;
    }

    void edited() {
        if (reading) {
            changed = true;
        }
    }

    void beginWrite() {
        writes++;
        edited();
    }

    boolean finishWrite() {
        return --writes == 0;
    }

    boolean finishRead() {
        reading = false;
        return !changed && !refreshRequested;
    }
}
