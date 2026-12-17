import org.telegram.operagram.PhotoCacheKey;

public final class PhotoCacheKeyTest {
    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    public static void main(String[] args) {
        // These filenames are written by ImageLoader.scaleAndSaveImage before upload.
        equal("-2147483648_-1", PhotoCacheKey.forLocation(Integer.MIN_VALUE, -1, "abc"));
        equal("-2147483648_-1", PhotoCacheKey.forLocation(Integer.MIN_VALUE, -1, "another-server"));
        equal("-2147483648_-2", PhotoCacheKey.forLocation(Integer.MIN_VALUE, -2, "abc"));

        // Existing Telegram/unknown-account caches keep their established names.
        equal("42_7", PhotoCacheKey.forLocation(42, 7, ""));
        equal("42_7", PhotoCacheKey.forLocation(42, 7, null));

        // Retain the already shipped remote-server cache namespace and full 64-bit ids.
        equal("42_7_s17862", PhotoCacheKey.forLocation(42, 7, "abc"));
        equal("8589934592_7_s17862", PhotoCacheKey.forLocation(8589934592L, 7, "abc"));
        if (PhotoCacheKey.forLocation(42, 7, "abc").equals(PhotoCacheKey.forLocation(42, 7, "def"))) {
            throw new AssertionError("Different servers must not share remote photo files");
        }
        System.out.println("Photo cache regression checks passed");
    }
}
