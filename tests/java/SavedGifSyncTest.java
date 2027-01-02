package org.telegram.messenger;

public class SavedGifSyncTest {
    public static void main(String[] args) {
        SavedGifSync sync = new SavedGifSync();
        // Three saves during a cold SQLite read. Neither an old snapshot nor
        // the first two acknowledgements can publish a partial list.
        assert sync.beginRead(false);
        for (int i = 0; i < 3; i++) {
            sync.beginWrite();
            sync.edited();
        }
        assert !sync.finishRead();
        assert !sync.beginRead(true);
        assert !sync.finishWrite();
        assert !sync.finishWrite();
        assert sync.finishWrite();
        assert sync.beginRead(true);
        assert sync.finishRead();

        // A saved-GIF nudge from a different device races a network read.
        assert sync.beginRead(false);
        assert !sync.beginRead(true);
        assert !sync.beginRead(true);
        assert !sync.finishRead();
        assert sync.beginRead(true);
        assert !sync.beginRead(false);
        assert sync.finishRead();

        // Sending a GIF can change the order without a separate save RPC.
        assert sync.beginRead(true);
        sync.edited();
        assert !sync.finishRead();
        assert sync.beginRead(true);
        assert sync.finishRead();
    }
}
