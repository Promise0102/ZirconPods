// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Notification and Live Update share one bounded cache. Resolve entries on the main thread. */
final class NotificationProductImage {
    private static final int SIDE = 128;
    private static final Bitmap BRAND = thumbnail(null);
    private static final LruCache<String, Bitmap> icons = new LruCache<>(18);
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Executor decoder = Executors.newSingleThreadExecutor(r -> new Thread(r, "RosePods-art"));
    private static final Map<String, Runnable> loading = new HashMap<>();
    final Bitmap bitmap;
    final String signature;
    final String description;

    private NotificationProductImage(Bitmap image, String model, int color, String path) {
        boolean ready = image != null && image != BRAND;
        bitmap = ready ? image : BRAND;
        signature = model + "|" + color + "|" + path + "|" + ready;
        description = ready ? ProductImages.description(model, color) : "RosePods";
    }

    /** The active profile also identifies audio-only devices, for which the
     * hardware model field is intentionally "unknown". No old bitmap is reused
     * while switching; the completed read asks the service to render current state. */
    static NotificationProductImage current(Context context, Runnable refresh) {
        DeviceStore.Entry active = DeviceStore.active(context);
        String model = active == null ? ModelCatalog.UNKNOWN : active.modelId;
        int color = active == null ? 0 : active.color;
        String path = ProductCatalog.asset(model, color);
        Bitmap image = path.isEmpty() ? BRAND : icons.get(path);
        if (image == null && refresh != null && loading.put(path, refresh) == null) {
            Context app = context.getApplicationContext();
            decoder.execute(() -> {
                Bitmap photo = ProductImages.load(app, path, true);
                Bitmap result = photo == null ? BRAND : thumbnail(photo);
                main.post(() -> {
                    icons.put(path, result);
                    Runnable done = loading.remove(path);
                    if (done != null && result != BRAND) done.run();
                });
            });
        }
        return new NotificationProductImage(image, model, color, path);
    }

    private static Bitmap thumbnail(Bitmap photo) {
        Bitmap icon = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(icon);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColor(photo == null ? 0xffeeeeeC : 0xffffffff);
        canvas.drawRoundRect(new RectF(0,0,SIDE,SIDE), 19, 19, paint);
        if (photo == null) {
            paint.setColor(0xff363634);
            paint.setTextSize(51);
            paint.setFakeBoldText(true);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("RP", SIDE/2f, (SIDE-paint.ascent()-paint.descent())/2f, paint);
        } else {
            float scale = (SIDE-12f) / Math.max(photo.getWidth(),photo.getHeight());
            float dx = (SIDE-photo.getWidth()*scale)/2f;
            float dy = (SIDE-photo.getHeight()*scale)/2f;
            canvas.drawBitmap(photo, null, new RectF(dx,dy,SIDE-dx,SIDE-dy), paint);
        }
        return icon;
    }
}
