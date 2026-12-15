package fixtures;

import android.content.Intent;
import android.hardware.Camera;
import android.os.MessageQueue;
import android.webkit.WebView;

/** Every pattern the scanner must report. */
public class Bad {
    private Integer count = 0;

    void camera() { Camera.open(); Camera.getNumberOfCameras(); }
    Object queue(Object q) throws Exception { return MessageQueue.class.getDeclaredField("mMessages").get(q); }
    Object queueNext() throws Exception { return MessageQueue.class.getDeclaredMethod("next"); }
    void lockField() { synchronized (count) { count++; } }
    void lockLocal() { Boolean b = Boolean.TRUE; synchronized (b) { b.hashCode(); } }
    Intent share(Object uri) { return new Intent("android.intent.action.SEND").putExtra("android.intent.extra.STREAM", uri); }
    Intent capture(Object uri) { return new Intent("android.media.action.IMAGE_CAPTURE").putExtra("output", uri); }
    void web(WebView v) { v.loadUrl("content://app/page.html"); }
}
