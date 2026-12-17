package org.telegram.operagram;

/** Names shared remote photos per server while preserving device-local upload files. */
public final class PhotoCacheKey {
    private PhotoCacheKey() {
    }

    public static String forLocation(long volumeId, int localId, String serverScope) {
        String key = volumeId + "_" + localId;
        // ImageLoader.scaleAndSaveImage writes these device-local files without a server suffix.
        // Their ids come from the device-wide local-id counter, not a remote backend.
        if (volumeId != Integer.MIN_VALUE && serverScope != null && !serverScope.isEmpty()) {
            key += "_s" + Integer.toHexString(serverScope.hashCode());
        }
        return key;
    }
}
