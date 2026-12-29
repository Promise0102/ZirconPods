// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.IOException;
import java.io.InputStream;

/** Asset paths always come from the bundled catalogue, never from a Bluetooth name. */
final class ProductImages {
    private ProductImages() {}
    private static final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };

    static String description(String model, int color) {
        String shade = ProductCatalog.colorName(model, color);
        return ModelCatalog.label(model) + (shade.isEmpty() ? "" : " · " + shade) + " 产品图";
    }

    static Bitmap cached(String path, boolean small) {
        return images.get((small ? "small:" : "large:") + path);
    }

    /** Called from a worker. Subsampling bounds peak allocation even for large original photos.
     * Cache keys contain the whole asset path, including the SKU-specific filename. */
    static Bitmap load(Context context, String path, boolean small) {
        if (path.isEmpty()) return null;
        Bitmap hit = cached(path, small);
        if (hit != null) return hit;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        options.inJustDecodeBounds = true;
        try {
            try (InputStream input = context.getAssets().open(path)) {
                BitmapFactory.decodeStream(input, null, options);
            }
            int edge = Math.max(options.outWidth, options.outHeight);
            if (edge <= 0 || edge > 32768) return null;
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            int limit = small ? 256 : 1280;
            while (edge / options.inSampleSize > limit) options.inSampleSize *= 2;
            try (InputStream input = context.getAssets().open(path)) {
                Bitmap photo = BitmapFactory.decodeStream(input, null, options);
                if (photo != null) images.put((small ? "small:" : "large:") + path, photo);
                return photo;
            }
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }
}
